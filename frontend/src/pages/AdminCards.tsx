import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { useStation } from '../lib/StationPicker';

type PendingCard = { code: string; fullName: string; birthDate: string };
type PatientRow = {
  code: string;
  fullName: string;
  birthDate: string;
  phone: string;
  cardCode: string | null;
  cardStatus: string | null;
};
type CardHistoryRow = {
  code: string;
  status: string;
  movedBy: string | null;
  createdAt: string;
};

type CardTab = 'pending' | 'issued';

const CARD_STATUS: Record<string, { label: string; cls: string }> = {
  ACTIVE: { label: 'Đang hoạt động', cls: 'pill' },
  LOCKED: { label: 'Đang khóa', cls: 'pill danger' },
  ISSUING: { label: 'Đang cấp', cls: 'pill warn' },
  REPLACED: { label: 'Đã thay thế', cls: 'pill warn' },
  VOID: { label: 'Đã hủy', cls: 'pill danger' },
};

const REISSUE_REASONS = ['Mất thẻ', 'Hỏng thẻ', 'Khác'];

function fmtDate(iso: string | null | undefined) {
  if (!iso) return '—';
  const [y, m, d] = iso.split('-');
  return y && m && d ? `${d}/${m}/${y}` : iso;
}

export function AdminCards() {
  const { stationId, stationName } = useStation();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const [tab, setTab] = useState<CardTab>(() => (searchParams.get('tab') === 'issued' ? 'issued' : 'pending'));
  const [query, setQuery] = useState('');
  const [pending, setPending] = useState<PendingCard[]>([]);
  const [patients, setPatients] = useState<PatientRow[]>([]);
  const [selected, setSelected] = useState<PatientRow | null>(null);
  const [history, setHistory] = useState<CardHistoryRow[]>([]);

  // Thao tác ngay trên thẻ đã chọn
  const [activeAction, setActiveAction] = useState<'none' | 'reissue' | 'reset-pin'>('none');
  const [reissuePreset, setReissuePreset] = useState('Mất thẻ');
  const [customReason, setCustomReason] = useState('');
  const [resetReason, setResetReason] = useState('');

  const [commandId, setCommandId] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const loadPending = useCallback(async () => {
    try {
      setPending(await api.get<PendingCard[]>('/admin/pending-cards'));
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  const loadPatients = useCallback(async () => {
    try {
      const list = await api.get<PatientRow[]>('/desk/patients?q=' + encodeURIComponent(query.trim()));
      setPatients(list);
      setSelected((prev) => (prev ? (list.find((x) => x.code === prev.code) ?? prev) : null));
    } catch (e) {
      setError((e as Error).message);
    }
  }, [query]);

  const loadHistory = useCallback(async (patientCode: string) => {
    try {
      setHistory(await api.get<CardHistoryRow[]>(`/admin/cards/${patientCode}/history`));
    } catch {
      setHistory([]);
    }
  }, []);

  useEffect(() => {
    loadPending();
  }, [loadPending]);

  useEffect(() => {
    const t = setTimeout(loadPatients, 200);
    return () => clearTimeout(t);
  }, [loadPatients]);

  // Hỗ trợ mở từ Tổng quan (?tab=pending hoặc ?tab=issued&patient=BN...)
  useEffect(() => {
    const t = searchParams.get('tab');
    const pCode = searchParams.get('patient');
    if (t === 'pending' || t === 'issued') setTab(t);
    if (pCode) {
      setTab('issued');
      setQuery(pCode);
      api
        .get<PatientRow[]>('/desk/patients?q=' + encodeURIComponent(pCode))
        .then((list) => {
          const found = list.find((x) => x.code === pCode);
          if (found) {
            setSelected(found);
            loadHistory(found.code);
          }
        })
        .catch(() => {});
      setSearchParams({}, { replace: true });
    }
  }, [searchParams, setSearchParams, loadHistory]);

  const selectPatient = (row: PatientRow) => {
    setSelected(row);
    setActiveAction('none');
    setCustomReason('');
    setResetReason('');
    setError('');
    setMessage('');
    loadHistory(row.code);
  };

  const reloadAll = useCallback(() => {
    loadPending();
    loadPatients();
    if (selected) loadHistory(selected.code);
  }, [loadPending, loadPatients, loadHistory, selected]);

  async function issueFirstCard(p: PendingCard) {
    if (!stationId) {
      setError('Chưa chọn quầy thực hiện.');
      return;
    }
    const ok = window.confirm(`Cấp thẻ lần đầu?\n\nNgười nhận: ${p.fullName} (${p.code})\nQuầy thực hiện: ${stationName}`);
    if (!ok) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      const r = await api.post<{ commandId: number }>('/admin/cards/issue', {
        patientCode: p.code,
        stationId,
        reason: null,
      });
      setCommandId(r.commandId);
      setMessage(`Đã gửi lệnh cấp thẻ lần đầu cho ${p.fullName} (${p.code}) tới ${stationName}.`);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function toggleLock(lock: boolean) {
    if (!selected) return;
    const ok = window.confirm(
      `${lock ? 'Khóa thẻ' : 'Mở khóa thẻ'}?\n\nNgười nhận: ${selected.fullName} (${selected.code})\nMã thẻ: ${selected.cardCode ?? '—'}`,
    );
    if (!ok) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      if (lock) {
        await api.post(`/desk/cards/${selected.code}/lock`);
        setMessage(`Đã khóa thẻ ${selected.cardCode ?? ''} của ${selected.fullName}.`);
      } else {
        await api.post(`/admin/cards/${selected.code}/unlock`);
        setMessage(`Đã mở khóa thẻ ${selected.cardCode ?? ''} của ${selected.fullName}.`);
      }
      reloadAll();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function confirmReissueOrReset() {
    if (!selected || !stationId) return;
    const isReissue = activeAction === 'reissue';
    const finalReason = isReissue
      ? reissuePreset === 'Khác'
        ? customReason.trim()
        : `${reissuePreset}${customReason.trim() ? ': ' + customReason.trim() : ''}`
      : resetReason.trim();

    if (finalReason.length < 5) {
      setError('Vui lòng ghi rõ lý do ít nhất 5 ký tự.');
      return;
    }

    const ok = window.confirm(
      `${isReissue ? 'Xác nhận cấp lại thẻ' : 'Xác nhận đặt lại PIN'}?\n\nNgười nhận: ${selected.fullName} (${selected.code})\nLý do: ${finalReason}\nQuầy thực hiện: ${stationName}`,
    );
    if (!ok) return;

    setBusy(true);
    setError('');
    setMessage('');
    try {
      const endpoint = isReissue ? '/admin/cards/issue' : '/admin/cards/reset-pin';
      const r = await api.post<{ commandId: number }>(endpoint, {
        patientCode: selected.code,
        stationId,
        reason: finalReason,
      });
      setCommandId(r.commandId);
      setMessage(
        isReissue
          ? `Đã tạo lệnh cấp lại thẻ cho ${selected.fullName} tại ${stationName}. Thẻ cũ đã được khóa.`
          : `Đã tạo lệnh đặt lại PIN cho ${selected.fullName} tại ${stationName}.`,
      );
      setActiveAction('none');
      reloadAll();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const filteredPending = pending.filter((p) => {
    const k = query.trim().toLowerCase();
    return !k || p.code.toLowerCase().includes(k) || p.fullName.toLowerCase().includes(k);
  });

  const issuedPatients = patients.filter((p) => p.cardCode !== null);

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">QUẢN TRỊ THẺ · {stationName.toUpperCase()}</p>
          <h1>Quản lý thẻ</h1>
          <p>Tra cứu, cấp mới, khóa/mở khóa, cấp lại thẻ, đặt lại PIN và xem lịch sử từng thẻ.</p>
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
          <button type="button" className="secondary" onClick={reloadAll}>
            Thử lại
          </button>
        </div>
      )}

      <CommandBox id={commandId} onDone={reloadAll} />

      {selected && (
        <section className="card">
          <div className="summary-strip" style={{ marginTop: 0 }}>
            <div>
              <b>{selected.fullName}</b> · {selected.code} · Sinh {fmtDate(selected.birthDate)}
            </div>
            <div className="inline">
              <span>
                Thẻ: <b>{selected.cardCode ?? 'Chưa cấp'}</b>
              </span>
              {selected.cardStatus && (
                <span className={CARD_STATUS[selected.cardStatus]?.cls ?? 'pill'}>
                  {CARD_STATUS[selected.cardStatus]?.label ?? selected.cardStatus}
                </span>
              )}
              <button
                type="button"
                className="secondary"
                onClick={() => navigate(`/audit?target=${encodeURIComponent(selected.cardCode ?? selected.code)}`)}
              >
                Xem lịch sử
              </button>
              <button type="button" className="secondary" onClick={() => setSelected(null)}>
                Đóng
              </button>
            </div>
          </div>

          <div className="actions">
            {selected.cardStatus === 'ACTIVE' && (
              <button type="button" className="danger" disabled={busy} onClick={() => toggleLock(true)}>
                Khóa thẻ
              </button>
            )}
            {selected.cardStatus === 'LOCKED' && (
              <button type="button" disabled={busy} onClick={() => toggleLock(false)}>
                Mở khóa thẻ
              </button>
            )}
            <button
              type="button"
              className="secondary"
              disabled={!stationId || busy}
              onClick={() => setActiveAction(activeAction === 'reissue' ? 'none' : 'reissue')}
            >
              Cấp lại thẻ
            </button>
            {selected.cardStatus === 'ACTIVE' && (
              <button
                type="button"
                className="secondary"
                disabled={!stationId || busy}
                onClick={() => setActiveAction(activeAction === 'reset-pin' ? 'none' : 'reset-pin')}
              >
                Đặt lại PIN
              </button>
            )}
          </div>

          {activeAction === 'reissue' && (
            <div className="filter-panel">
              <h3>Cấp lại thẻ cho {selected.fullName}</h3>
              <p className="context">
                Người nhận: <b>{selected.fullName} ({selected.code})</b> · Quầy thực hiện: <b>{stationName}</b>
              </p>
              <div className="chips">
                {REISSUE_REASONS.map((r) => (
                  <button
                    key={r}
                    type="button"
                    className={reissuePreset === r ? 'chip-btn active' : 'chip-btn'}
                    onClick={() => setReissuePreset(r)}
                  >
                    {r}
                  </button>
                ))}
              </div>
              <label>
                {reissuePreset === 'Khác' ? 'Nhập lý do cấp lại (bắt buộc)' : 'Ghi chú thêm (không bắt buộc)'}
                <input
                  value={customReason}
                  onChange={(e) => setCustomReason(e.target.value)}
                  placeholder="vd: Đã đối chiếu CCCD tại quầy"
                />
              </label>
              <div className="actions">
                <button type="button" disabled={busy} onClick={confirmReissueOrReset}>
                  Xác nhận gửi lệnh cấp lại thẻ
                </button>
                <button type="button" className="secondary" onClick={() => setActiveAction('none')}>
                  Hủy
                </button>
              </div>
            </div>
          )}

          {activeAction === 'reset-pin' && (
            <div className="filter-panel">
              <h3>Đặt lại PIN cho {selected.fullName}</h3>
              <p className="context">
                Người nhận: <b>{selected.fullName} ({selected.code})</b> · Quầy thực hiện: <b>{stationName}</b>
              </p>
              <label>
                Lý do đặt lại PIN<span className="req">*</span>
                <input
                  value={resetReason}
                  onChange={(e) => setResetReason(e.target.value)}
                  placeholder="vd: Quên PIN, đã kiểm tra CCCD"
                />
              </label>
              <div className="actions">
                <button type="button" disabled={busy} onClick={confirmReissueOrReset}>
                  Xác nhận gửi lệnh đặt lại PIN
                </button>
                <button type="button" className="secondary" onClick={() => setActiveAction('none')}>
                  Hủy
                </button>
              </div>
            </div>
          )}

          <h3>Lịch sử các thẻ của bệnh nhân ({history.length})</h3>
          {history.length === 0 ? (
            <p className="context">Chưa có lịch sử phát hành thẻ.</p>
          ) : (
            <div className="scroll">
              <table>
                <thead>
                  <tr>
                    <th>Mã thẻ</th>
                    <th>Trạng thái</th>
                    <th>Ngày cấp</th>
                    <th>Chuyển số dư</th>
                  </tr>
                </thead>
                <tbody>
                  {history.map((h) => (
                    <tr key={h.code}>
                      <td>
                        <b>{h.code}</b>
                      </td>
                      <td>
                        <span className={CARD_STATUS[h.status]?.cls ?? 'pill'}>
                          {CARD_STATUS[h.status]?.label ?? h.status}
                        </span>
                      </td>
                      <td>{h.createdAt}</td>
                      <td>{h.movedBy ?? '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </section>
      )}

      <section className="card">
        <label>
          Tra cứu theo mã bệnh nhân, họ tên hoặc số điện thoại
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Nhập mã BN, họ tên hoặc SĐT..."
          />
        </label>

        <div className="tabs" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'pending'}
            className={tab === 'pending' ? 'tab-btn active' : 'tab-btn'}
            onClick={() => setTab('pending')}
          >
            Chờ cấp lần đầu ({filteredPending.length})
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'issued'}
            className={tab === 'issued' ? 'tab-btn active' : 'tab-btn'}
            onClick={() => setTab('issued')}
          >
            Thẻ đã cấp ({issuedPatients.length})
          </button>
        </div>

        {tab === 'pending' ? (
          filteredPending.length === 0 ? (
            <p className="context">Không có hồ sơ nào đang chờ cấp thẻ lần đầu.</p>
          ) : (
            <div className="scroll">
              <table>
                <thead>
                  <tr>
                    <th>Họ tên &amp; Mã BN</th>
                    <th>Ngày sinh</th>
                    <th>Thao tác</th>
                  </tr>
                </thead>
                <tbody>
                  {filteredPending.map((p) => (
                    <tr key={p.code}>
                      <td>
                        <b>{p.fullName}</b>
                        <small>{p.code}</small>
                      </td>
                      <td>{fmtDate(p.birthDate)}</td>
                      <td>
                        <button type="button" disabled={!stationId || busy} onClick={() => issueFirstCard(p)}>
                          Cấp thẻ
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )
        ) : issuedPatients.length === 0 ? (
          <p className="context">Chưa có thẻ đã cấp khớp từ khóa tìm kiếm.</p>
        ) : (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Họ tên &amp; Mã BN</th>
                  <th>Ngày sinh</th>
                  <th>Mã thẻ</th>
                  <th>Trạng thái</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {issuedPatients.map((p) => (
                  <tr key={p.code} className="row-selectable" onClick={() => selectPatient(p)}>
                    <td>
                      <b>{p.fullName}</b>
                      <small>
                        {p.code} · {p.phone}
                      </small>
                    </td>
                    <td>{fmtDate(p.birthDate)}</td>
                    <td>
                      <b>{p.cardCode}</b>
                    </td>
                    <td>
                      <span className={CARD_STATUS[p.cardStatus ?? '']?.cls ?? 'pill'}>
                        {CARD_STATUS[p.cardStatus ?? '']?.label ?? p.cardStatus}
                      </span>
                    </td>
                    <td>
                      <button
                        type="button"
                        className="secondary"
                        onClick={(e) => {
                          e.stopPropagation();
                          selectPatient(p);
                        }}
                      >
                        Xem chi tiết
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  );
}
