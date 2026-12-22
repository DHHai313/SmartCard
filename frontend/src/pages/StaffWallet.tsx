import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { useStation } from '../lib/StationPicker';
import { CommandStatus } from '../lib/useCommand';

type PatientRow = {
  code: string;
  fullName: string;
  birthDate: string;
  phone: string;
  cardCode: string | null;
  cardStatus: string | null;
};

type WalletOp = 'topup' | 'refund' | 'transfer';

function fmtDate(iso: string) {
  const [y, m, d] = iso.split('-');
  return y && m && d ? `${d}/${m}/${y}` : iso;
}

export function StaffWallet() {
  const { stationId, stationName } = useStation();

  const [query, setQuery] = useState('');
  const [results, setResults] = useState<PatientRow[]>([]);
  const [searching, setSearching] = useState(false);
  const [selected, setSelected] = useState<PatientRow | null>(null);

  const [op, setOp] = useState<WalletOp>('topup');
  const [amountInput, setAmountInput] = useState('');
  const [cashConfirmed, setCashConfirmed] = useState(false);
  const [commandId, setCommandId] = useState<number | null>(null);
  const [waitingCmd, setWaitingCmd] = useState(false);

  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const searchPatients = useCallback(async (q: string) => {
    if (!q.trim()) {
      setResults([]);
      return;
    }
    setSearching(true);
    setError('');
    try {
      const list = await api.get<PatientRow[]>('/desk/patients?q=' + encodeURIComponent(q.trim()));
      setResults(list);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSearching(false);
    }
  }, []);

  useEffect(() => {
    const t = setTimeout(() => searchPatients(query), 250);
    return () => clearTimeout(t);
  }, [query, searchPatients]);

  const numericAmount = Number(amountInput.replace(/\D/g, '')) || 0;
  const amountValid = numericAmount >= 1000 && numericAmount <= 30_000_000 && numericAmount % 1000 === 0;
  const formattedVnd = numericAmount > 0 ? numericAmount.toLocaleString('vi-VN') + ' đ' : '';

  const refreshSelected = useCallback(async () => {
    if (!selected) return;
    try {
      const list = await api.get<PatientRow[]>('/desk/patients?q=' + encodeURIComponent(selected.code));
      const found = list.find((x) => x.code === selected.code);
      if (found) setSelected(found);
    } catch {
      // bỏ qua
    }
  }, [selected]);

  const handleDone = useCallback(
    (c: CommandStatus) => {
      setWaitingCmd(false);
      if (c.kind === 'TOPUP') {
        setMessage('Đã nạp tiền vào thẻ thành công.');
      } else if (c.kind === 'REFUND') {
        setMessage('Thẻ đã trừ tiền thành công. Bây giờ mới bàn giao tiền mặt cho bệnh nhân.');
      } else if (c.kind === 'TRANSFER') {
        setMessage('Đã chuyển toàn bộ số dư từ thẻ cũ sang thẻ mới.');
      }
      setAmountInput('');
      setCashConfirmed(false);
      refreshSelected();
    },
    [refreshSelected],
  );

  async function submitWallet(e: FormEvent) {
    e.preventDefault();
    if (!selected) return;
    if (!stationId) {
      setError('Chưa chọn quầy làm việc.');
      return;
    }
    setError('');
    setMessage('');

    if (op !== 'transfer' && !amountValid) {
      setError('Số tiền phải là bội số của 1.000 đồng (từ 1.000 đ đến 30.000.000 đ).');
      return;
    }
    if (op === 'topup' && !cashConfirmed) {
      setError('Hãy xác nhận đã nhận đủ tiền mặt trước khi gửi lệnh nạp.');
      return;
    }

    setBusy(true);
    try {
      const payload =
        op === 'transfer'
          ? { code: selected.code, stationId }
          : { patientCode: selected.code, amount: Math.round(numericAmount / 1000), stationId };
      const r = await api.post<{ commandId: number }>('/staff/' + op, payload);
      setCommandId(r.commandId);
      setWaitingCmd(true);
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function lockLostCard() {
    if (!selected) return;
    const ok = window.confirm(
      `Xác nhận khóa thẻ bị mất?\n\nHọ tên: ${selected.fullName}\nMã bệnh nhân: ${selected.code}\nMã thẻ: ${selected.cardCode ?? '—'}`,
    );
    if (!ok) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await api.post(`/desk/cards/${selected.code}/lock`);
      setMessage(`Đã khóa thẻ ${selected.cardCode ?? ''} của bệnh nhân ${selected.fullName}.`);
      await refreshSelected();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const submitLabel =
    op === 'topup'
      ? amountValid
        ? `Xác nhận nạp ${formattedVnd}`
        : 'Xác nhận nạp tiền'
      : op === 'refund'
        ? amountValid
          ? `Gửi lệnh hoàn ${formattedVnd}`
          : 'Gửi lệnh hoàn tiền'
        : 'Gửi lệnh chuyển số dư thẻ cũ';

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">NHÂN VIÊN · {stationName.toUpperCase()}</p>
          <h1>Ví &amp; thẻ</h1>
          <p>Nạp tiền, hoàn tiền, chuyển số dư thẻ cũ và khóa thẻ khi bệnh nhân báo mất.</p>
        </div>
      </div>

      {message && (
        <p className="success" role="status">
          {message}
        </p>
      )}
      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          {query && (
            <button type="button" className="secondary" onClick={() => searchPatients(query)}>
              Thử lại
            </button>
          )}
        </div>
      )}

      <CommandBox
        id={commandId}
        canResend
        onDone={handleDone}
        onSettled={() => setWaitingCmd(false)}
        onResent={(newId) => {
          setCommandId(newId);
          setWaitingCmd(true);
        }}
      />

      <section className="card">
        <h2>1. Tìm bệnh nhân</h2>
        <label>
          Tìm theo họ tên, mã bệnh nhân hoặc số điện thoại
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="vd: BN00000001, Nguyễn Minh Anh, 0912345678..."
          />
        </label>

        {searching && <p className="context">Đang tìm kiếm…</p>}
        {!searching && query.trim() && results.length === 0 && (
          <p className="context">Không tìm thấy bệnh nhân phù hợp.</p>
        )}

        {results.length > 0 && (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Bệnh nhân</th>
                  <th>Ngày sinh</th>
                  <th>Mã thẻ &amp; Trạng thái</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {results.map((r) => (
                  <tr
                    key={r.code}
                    className="row-selectable"
                    onClick={() => {
                      setSelected(r);
                      setMessage('');
                      setError('');
                    }}
                  >
                    <td>
                      <b>{r.fullName}</b>
                      <small>{r.code}</small>
                    </td>
                    <td>{fmtDate(r.birthDate)}</td>
                    <td>
                      {r.cardCode ? (
                        <span className={r.cardStatus === 'ACTIVE' ? 'pill' : 'pill danger'}>
                          {r.cardCode} · {r.cardStatus === 'ACTIVE' ? 'Hoạt động' : 'Đang khóa'}
                        </span>
                      ) : (
                        <span className="pill warn">Chưa cấp thẻ</span>
                      )}
                    </td>
                    <td>
                      <button
                        type="button"
                        className="secondary"
                        onClick={(e) => {
                          e.stopPropagation();
                          setSelected(r);
                        }}
                      >
                        Chọn
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>

      {selected && (
        <>
          <section className="card">
            <div className="summary-strip" style={{ marginTop: 0 }}>
              <div>
                <b>{selected.fullName}</b> · {selected.code}
              </div>
              <div>
                Thẻ: <b>{selected.cardCode ?? 'Chưa cấp'}</b>{' '}
                {selected.cardCode && (
                  <span className={selected.cardStatus === 'ACTIVE' ? 'pill' : 'pill danger'}>
                    {selected.cardStatus === 'ACTIVE' ? 'Hoạt động' : 'Đang khóa'}
                  </span>
                )}
              </div>
            </div>

            <div className="tabs" role="tablist">
              <button
                type="button"
                role="tab"
                aria-selected={op === 'topup'}
                className={op === 'topup' ? 'tab-btn active' : 'tab-btn'}
                onClick={() => {
                  setOp('topup');
                  setError('');
                }}
              >
                Nạp tiền
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={op === 'refund'}
                className={op === 'refund' ? 'tab-btn active' : 'tab-btn'}
                onClick={() => {
                  setOp('refund');
                  setError('');
                }}
              >
                Hoàn tiền
              </button>
              <button
                type="button"
                role="tab"
                aria-selected={op === 'transfer'}
                className={op === 'transfer' ? 'tab-btn active' : 'tab-btn'}
                onClick={() => {
                  setOp('transfer');
                  setError('');
                }}
              >
                Chuyển số dư thẻ cũ
              </button>
            </div>

            <form onSubmit={submitWallet}>
              {op !== 'transfer' ? (
                <>
                  <label>
                    Số tiền (đồng, bội số 1.000 — tối đa {money(30000)})<span className="req">*</span>
                    <input
                      inputMode="numeric"
                      value={amountInput}
                      onChange={(e) => setAmountInput(e.target.value.replace(/\D/g, ''))}
                      placeholder="vd: 500000"
                      required
                    />
                  </label>
                  {formattedVnd && (
                    <p className="context">
                      Hiển thị số tiền: <b>{formattedVnd}</b>
                    </p>
                  )}
                </>
              ) : (
                <p className="notice">
                  Hệ thống tự tính tổng số dư còn lại trên các thẻ cũ đã thay thế và gửi lệnh nạp sang thẻ đang hoạt
                  động.
                </p>
              )}

              {op === 'topup' && (
                <label className="inline" style={{ fontWeight: 500 }}>
                  <input
                    type="checkbox"
                    style={{ width: 'auto' }}
                    checked={cashConfirmed}
                    onChange={(e) => setCashConfirmed(e.target.checked)}
                  />
                  <span>Tôi xác nhận đã nhận đủ tiền mặt từ bệnh nhân trước khi nạp vào thẻ.</span>
                </label>
              )}

              {op === 'refund' && (
                <p className="context">
                  Lưu ý: Chưa đưa tiền mặt lúc này. Chỉ giao tiền mặt sau khi trạm thẻ báo trừ tiền thành công.
                </p>
              )}

              <div className="actions">
                <button
                  type="submit"
                  disabled={!stationId || busy || waitingCmd || selected.cardStatus !== 'ACTIVE'}
                >
                  {waitingCmd ? 'Đang chờ thẻ xác nhận…' : busy ? 'Đang gửi…' : submitLabel}
                </button>
              </div>
            </form>
          </section>

          <section className="card danger-zone">
            <h2>Báo mất, khóa thẻ</h2>
            <p className="context">
              Khóa ngay thẻ <b>{selected.cardCode ?? 'chưa cấp'}</b> của bệnh nhân <b>{selected.fullName}</b> để ngăn
              sử dụng trái phép.
            </p>
            <button
              type="button"
              className="danger"
              disabled={busy || selected.cardStatus !== 'ACTIVE'}
              onClick={lockLostCard}
            >
              Báo mất, khóa thẻ
            </button>
          </section>
        </>
      )}
    </>
  );
}
