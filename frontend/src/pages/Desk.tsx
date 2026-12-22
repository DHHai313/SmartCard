import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, getSession, money } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { photoUrl } from '../lib/photo';
import { useStation } from '../lib/StationPicker';
import { CommandStatus } from '../lib/useCommand';

type Invoice = {
  code: string;
  patientCode: string;
  fullName: string;
  total: number;
  status: 'UNPAID' | 'PROCESSING' | 'PAID';
  commandId?: number | null;
};

type SeenPatient = {
  code: string;
  fullName: string;
  birthDate: string;
  phone: string;
  photo: string | null;
};

const INVOICE_LABELS: Record<string, string> = {
  UNPAID: 'Chưa thu',
  PROCESSING: 'Đang chờ thẻ xác nhận',
  PAID: 'Đã thu',
};

export function Desk() {
  const storageKey = 'desk-command:' + (getSession()?.username ?? '');
  const [commandId, setCommandId] = useState<number | null>(() => {
    const saved = Number(sessionStorage.getItem(storageKey));
    return saved > 0 ? saved : null;
  });
  const [waitingCmd, setWaitingCmd] = useState(false);
  const { stationId, picker } = useStation(waitingCmd);

  const [seen, setSeen] = useState<SeenPatient | null>(null);
  const [invoices, setInvoices] = useState<Invoice[]>([]);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const loadInvoices = useCallback(async () => {
    try {
      setInvoices(await api.get<Invoice[]>('/staff/invoices'));
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  useEffect(() => {
    loadInvoices();
  }, [loadInvoices]);

  function trackCommand(id: number) {
    sessionStorage.setItem(storageKey, String(id));
    setCommandId(id);
    setWaitingCmd(true);
  }

  const findPatient = useCallback(async (code: string) => {
    const normalized = code.trim().toUpperCase();
    if (!normalized) return;
    setError('');
    setMessage('');
    try {
      const p = await api.get<Omit<SeenPatient, 'code'>>('/desk/patients/' + normalized);
      setSeen({ ...p, code: normalized });
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  const handleCommandDone = useCallback(
    (c: CommandStatus) => {
      loadInvoices();
      if (c.kind === 'CHECK_IN' && c.patientCode) {
        findPatient(c.patientCode);
      } else if (c.kind === 'REFUND') {
        setMessage('Thẻ đã trừ tiền thành công. Bây giờ mới đưa tiền mặt cho bệnh nhân.');
      } else if (c.kind === 'TOPUP') {
        setMessage('Đã nạp tiền vào thẻ thành công.');
      } else if (c.kind === 'TRANSFER') {
        setMessage('Đã chuyển số dư từ thẻ cũ sang thẻ mới.');
      } else if (c.kind === 'PAY') {
        setMessage(`Đã thanh toán hóa đơn ${c.code ?? ''} bằng thẻ.`);
      }
    },
    [findPatient, loadInvoices],
  );

  const handleCommandSettled = useCallback(() => {
    sessionStorage.removeItem(storageKey);
    setWaitingCmd(false);
    loadInvoices();
  }, [loadInvoices, storageKey]);

  async function sendStaffCommand(path: string, body: object) {
    if (!stationId) {
      setError('Chưa chọn quầy làm việc.');
      return;
    }
    setBusy(true);
    setError('');
    setMessage('');
    try {
      const r = await api.post<{ commandId: number }>('/staff/' + path, { ...body, stationId });
      trackCommand(r.commandId);
      await loadInvoices();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function openVisit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    if (!seen) return;
    const form = e.currentTarget;
    const reason = String(new FormData(form).get('reason') ?? '').trim();
    if (!reason) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await api.post('/staff/visits', { patientCode: seen.code, reason });
      setMessage(`Đã đưa ${seen.fullName} (${seen.code}) vào danh sách chờ khám.`);
      setSeen(null);
      form.reset();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function handleWalletSubmit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    const submitter = (e.nativeEvent as SubmitEvent).submitter as HTMLButtonElement | null;
    const action = submitter?.value ?? 'topup';
    const patientCode = String(f.get('patient') ?? '').trim().toUpperCase();
    if (!patientCode) {
      setError('Hãy nhập mã bệnh nhân.');
      return;
    }

    if (action === 'lock') {
      if (!window.confirm(`Khóa thẻ của bệnh nhân ${patientCode}?`)) return;
      setBusy(true);
      setError('');
      setMessage('');
      try {
        await api.post(`/desk/cards/${patientCode}/lock`);
        setMessage(`Đã khóa thẻ của bệnh nhân ${patientCode}.`);
      } catch (err) {
        setError((err as Error).message);
      } finally {
        setBusy(false);
      }
      return;
    }

    if (action === 'transfer') {
      await sendStaffCommand('transfer', { code: patientCode });
      return;
    }

    const rawAmount = Number(f.get('amount'));
    if (!Number.isFinite(rawAmount) || rawAmount < 1000 || rawAmount % 1000 !== 0) {
      setError('Số tiền phải là bội số của 1.000 đồng (tối thiểu 1.000 đồng).');
      return;
    }
    const amountThousand = Math.round(rawAmount / 1000);
    await sendStaffCommand(action, { patientCode, amount: amountThousand });
  }

  async function payCash(invoice: Invoice) {
    if (!window.confirm(`Xác nhận đã nhận đủ ${money(invoice.total)} tiền mặt cho hóa đơn ${invoice.code}?`)) {
      return;
    }
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await api.post('/staff/pay-cash/' + invoice.code);
      setMessage(`Đã thu tiền mặt hóa đơn ${invoice.code}.`);
      await loadInvoices();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">VẬN HÀNH PHÒNG KHÁM</p>
          <h1>Quầy tiếp nhận & Thu ngân</h1>
          <p>Đọc thẻ để tìm hồ sơ, tiếp nhận lượt khám, quản lý ví và thu viện phí.</p>
        </div>
      </div>

      <div className="station-banner">
        <div className="station-banner-info">
          <div>
            <b>Trạm tiếp nhận &amp; thu ngân</b>
            <span>Chọn đúng quầy có đầu đọc thẻ đang hoạt động để gửi lệnh.</span>
          </div>
        </div>
        {picker}
      </div>

      {message && (
        <p className="success" role="status">
          {message}
        </p>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}

      <CommandBox
        id={commandId}
        canResend
        onDone={handleCommandDone}
        onSettled={handleCommandSettled}
        onResent={(newId) => trackCommand(newId)}
      />

      <section className="card">
        <h2>1. Tiếp nhận khám</h2>
        <div className="inline">
          <button
            type="button"
            disabled={!stationId || busy}
            onClick={() => sendStaffCommand('check-in', { code: '' })}
          >
            Đọc thẻ bệnh nhân
          </button>
          <form
            className="inline"
            onSubmit={(e) => {
              e.preventDefault();
              const code = String(new FormData(e.currentTarget).get('code') ?? '');
              findPatient(code);
            }}
          >
            <input name="code" placeholder="Quên thẻ: nhập mã BN (vd: BN00000001)" required />
            <button type="submit" className="secondary" disabled={busy}>
              Tìm hồ sơ
            </button>
          </form>
        </div>

        {seen && (
          <form className="person-box" onSubmit={openVisit}>
            {seen.photo && <img className="photo" src={photoUrl(seen.photo)} alt="Ảnh đối chiếu bệnh nhân" />}
            <div className="person-body">
              <p>
                <b>{seen.fullName}</b> · {seen.code} · Sinh {seen.birthDate} · SĐT {seen.phone}
              </p>
              <label>
                Lý do khám
                <input name="reason" placeholder="vd: Đau họng, sốt nhẹ" maxLength={200} required />
              </label>
              <div className="actions">
                <button type="submit" disabled={busy}>
                  Đúng người, đưa vào chờ khám
                </button>
                <button type="button" className="secondary" onClick={() => setSeen(null)}>
                  Bỏ qua
                </button>
              </div>
            </div>
          </form>
        )}
      </section>

      <section className="card">
        <h2>2. Ví trên thẻ & Khóa thẻ</h2>
        <form onSubmit={handleWalletSubmit}>
          <div className="form-grid">
            <label>
              Mã bệnh nhân
              <input name="patient" placeholder="vd: BN00000001" required />
            </label>
            <label>
              Số tiền (đồng, bội số 1.000 — không cần nhập khi chuyển số dư / khóa thẻ)
              <input name="amount" type="number" min={1000} max={30000000} step={1000} placeholder="vd: 500000" />
            </label>
          </div>
          <div className="actions">
            <button type="submit" value="topup" disabled={!stationId || busy}>
              Đã nhận tiền mặt, nạp
            </button>
            <button type="submit" value="refund" className="secondary" disabled={!stationId || busy}>
              Hoàn tiền
            </button>
            <button type="submit" value="transfer" className="secondary" disabled={!stationId || busy}>
              Chuyển số dư thẻ cũ
            </button>
            <button type="submit" value="lock" className="danger" disabled={busy}>
              Khóa thẻ báo mất
            </button>
          </div>
        </form>
      </section>

      <section className="card">
        <div className="heading">
          <h2>3. Hóa đơn chưa thu ({invoices.length})</h2>
          <button type="button" className="secondary" onClick={loadInvoices}>
            Làm mới
          </button>
        </div>
        {invoices.length > 0 ? (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Bệnh nhân</th>
                  <th>Hóa đơn</th>
                  <th>Số tiền</th>
                  <th>Trạng thái</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {invoices.map((inv) => (
                  <tr key={inv.code}>
                    <td>
                      <b>{inv.fullName}</b>
                      <small>{inv.patientCode}</small>
                    </td>
                    <td>{inv.code}</td>
                    <td>{money(inv.total)}</td>
                    <td>{INVOICE_LABELS[inv.status] ?? inv.status}</td>
                    <td>
                      <div className="actions">
                        {inv.commandId ? (
                          <button
                            type="button"
                            className="secondary"
                            onClick={() => trackCommand(Number(inv.commandId))}
                          >
                            Theo dõi lệnh #{inv.commandId}
                          </button>
                        ) : inv.status === 'PROCESSING' ? (
                          <span className="context">Đang chờ thẻ xác nhận (khóa thu tiền mặt)</span>
                        ) : (
                          <>
                            <button
                              type="button"
                              disabled={!stationId || busy}
                              onClick={() => sendStaffCommand('pay-card', { code: inv.code })}
                            >
                              Thu bằng thẻ
                            </button>
                            <button
                              type="button"
                              className="secondary"
                              disabled={busy}
                              onClick={() => payCash(inv)}
                            >
                              Tiền mặt
                            </button>
                          </>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <p>Hiện không có hóa đơn nào chưa thu.</p>
        )}
      </section>
    </>
  );
}
