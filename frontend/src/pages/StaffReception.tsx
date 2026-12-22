import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { photoUrl } from '../lib/photo';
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

type SelectedPatient = {
  code: string;
  fullName: string;
  birthDate: string;
  phone: string;
  photo: string | null;
};

type RecentVisit = {
  id: number;
  patientCode: string;
  fullName: string;
  birthDate: string;
  reason: string;
  status: string;
  time: string;
};

const VISIT_STATUS: Record<string, { label: string; cls: string }> = {
  WAITING: { label: 'Đang chờ khám', cls: 'pill warn' },
  WAIT_PAY: { label: 'Chờ thanh toán', cls: 'pill warn' },
  DONE: { label: 'Hoàn tất', cls: 'pill' },
  CANCELED: { label: 'Đã hủy', cls: 'pill danger' },
};

function fmtDate(iso: string | null | undefined) {
  if (!iso) return '—';
  const [y, m, d] = iso.split('-');
  return y && m && d ? `${d}/${m}/${y}` : iso;
}

export function StaffReception() {
  const { stationId, stationName } = useStation();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const [query, setQuery] = useState('');
  const [results, setResults] = useState<PatientRow[]>([]);
  const [searching, setSearching] = useState(false);
  const [selected, setSelected] = useState<SelectedPatient | null>(null);
  const [reason, setReason] = useState('');
  const [commandId, setCommandId] = useState<number | null>(null);
  const [recent, setRecent] = useState<RecentVisit[]>([]);
  const [loadingRecent, setLoadingRecent] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const loadRecent = useCallback(async () => {
    setLoadingRecent(true);
    try {
      setRecent(await api.get<RecentVisit[]>('/staff/visits/recent'));
    } catch {
      // backend cũ chưa có endpoint thì bỏ qua nhẹ nhàng
    } finally {
      setLoadingRecent(false);
    }
  }, []);

  useEffect(() => {
    loadRecent();
  }, [loadRecent]);

  const selectByCode = useCallback(async (code: string) => {
    const normalized = code.trim().toUpperCase();
    if (!normalized) return;
    setError('');
    setMessage('');
    try {
      const p = await api.get<Omit<SelectedPatient, 'code'>>('/desk/patients/' + normalized);
      setSelected({ ...p, code: normalized });
      setReason('');
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  // Tự chọn bệnh nhân khi quay lại từ "Tạo hồ sơ" hoặc bấm "Tiếp nhận người này"
  useEffect(() => {
    const pre = searchParams.get('patient');
    if (pre) {
      selectByCode(pre);
      setSearchParams({}, { replace: true });
    }
  }, [searchParams, selectByCode, setSearchParams]);

  const runSearch = useCallback(async (q: string) => {
    if (!q.trim()) {
      setResults([]);
      return;
    }
    setSearching(true);
    setError('');
    try {
      setResults(await api.get<PatientRow[]>('/desk/patients?q=' + encodeURIComponent(q.trim())));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSearching(false);
    }
  }, []);

  useEffect(() => {
    const t = setTimeout(() => runSearch(query), 250);
    return () => clearTimeout(t);
  }, [query, runSearch]);

  const handleCheckInDone = useCallback(
    (c: CommandStatus) => {
      if (c.kind === 'CHECK_IN' && c.patientCode) {
        selectByCode(c.patientCode);
      }
    },
    [selectByCode],
  );

  async function startCardCheckIn() {
    if (!stationId) {
      setError('Chưa chọn quầy làm việc.');
      return;
    }
    setBusy(true);
    setError('');
    setMessage('');
    try {
      const r = await api.post<{ commandId: number }>('/staff/check-in', { code: '', stationId });
      setCommandId(r.commandId);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function submitVisit(e: FormEvent) {
    e.preventDefault();
    if (!selected) return;
    const trimmed = reason.trim();
    if (!trimmed) {
      setError('Hãy nhập lý do khám.');
      return;
    }
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await api.post('/staff/visits', { patientCode: selected.code, reason: trimmed });
      const nowStr = new Date().toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit' });
      const dateStr = new Date().toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' });
      setMessage(`Đã đưa ${selected.fullName} (${selected.code}) vào hàng chờ lúc ${nowStr} ngày ${dateStr}.`);
      setSelected(null);
      setReason('');
      await loadRecent();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const existingOpenVisit = selected
    ? recent.find((v) => v.patientCode === selected.code && (v.status === 'WAITING' || v.status === 'WAIT_PAY'))
    : undefined;

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">NHÂN VIÊN · {stationName.toUpperCase()}</p>
          <h1>Tiếp nhận khám</h1>
          <p>Đọc thẻ bệnh nhân hoặc tìm hồ sơ để đưa người bệnh vào hàng chờ khám.</p>
        </div>
        <button
          type="button"
          className="secondary"
          onClick={() => navigate('/patients?create=1&returnTo=/reception')}
        >
          + Tạo hồ sơ
        </button>
      </div>

      {message && (
        <p className="success" role="status">
          {message}
        </p>
      )}
      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          <button type="button" className="secondary" onClick={() => (query ? runSearch(query) : loadRecent())}>
            Thử lại
          </button>
        </div>
      )}

      <CommandBox id={commandId} onDone={handleCheckInDone} />

      <section className="card">
        <h2>1. Chọn người bệnh</h2>
        <div className="station-banner">
          <div className="station-banner-info">
            <div>
              <b>Quầy đang chọn: {stationName}</b>
              <span>Đặt thẻ lên đầu đọc rồi bấm nút bên cạnh để nhận diện không cần PIN.</span>
            </div>
          </div>
          <button type="button" disabled={!stationId || busy} onClick={startCardCheckIn}>
            Đọc thẻ bệnh nhân
          </button>
        </div>

        <label>
          Tìm bằng tên, mã bệnh nhân hoặc số điện thoại
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Nhập họ tên, mã BN00000001 hoặc SĐT..."
          />
        </label>

        {searching && <p className="context">Đang tìm hồ sơ…</p>}

        {!searching && query.trim() && results.length === 0 && (
          <div className="empty-state">
            <p>Không tìm thấy hồ sơ khớp “{query.trim()}”.</p>
            <button
              type="button"
              onClick={() => navigate('/patients?create=1&returnTo=/reception')}
            >
              Tạo hồ sơ mới và quay lại tiếp nhận
            </button>
          </div>
        )}

        {results.length > 0 && (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Họ tên &amp; Mã BN</th>
                  <th>Ngày sinh</th>
                  <th>Số điện thoại</th>
                  <th>Trạng thái thẻ</th>
                  <th />
                </tr>
              </thead>
              <tbody>
                {results.map((r) => (
                  <tr key={r.code} className="row-selectable" onClick={() => selectByCode(r.code)}>
                    <td>
                      <b>{r.fullName}</b>
                      <small>{r.code}</small>
                    </td>
                    <td>{fmtDate(r.birthDate)}</td>
                    <td>{r.phone}</td>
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
                          selectByCode(r.code);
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
        <section className="card">
          <h2>2. Xác nhận thông tin &amp; lập lượt khám</h2>
          <div className="person-box" style={{ marginTop: 0, paddingTop: 0, borderTop: 0 }}>
            {selected.photo && (
              <img className="photo" src={photoUrl(selected.photo)} alt="Ảnh đối chiếu bệnh nhân" />
            )}
            <div className="person-body">
              <p>
                <b>{selected.fullName}</b>
              </p>
              <p className="context">
                Mã bệnh nhân: <b>{selected.code}</b> · Ngày sinh: <b>{fmtDate(selected.birthDate)}</b> · SĐT:{' '}
                {selected.phone}
              </p>
            </div>
          </div>

          {existingOpenVisit && (
            <div className="pin-request" role="status">
              <b>Bệnh nhân này đang có lượt chưa hoàn tất:</b>
              <p style={{ marginTop: 6 }}>
                {existingOpenVisit.time} · Lý do: <b>{existingOpenVisit.reason}</b> · Trạng thái:{' '}
                <span className={VISIT_STATUS[existingOpenVisit.status]?.cls ?? 'pill warn'}>
                  {VISIT_STATUS[existingOpenVisit.status]?.label ?? existingOpenVisit.status}
                </span>
              </p>
            </div>
          )}

          <form onSubmit={submitVisit}>
            <label>
              Lý do khám<span className="req">*</span>
              <input
                required
                maxLength={200}
                value={reason}
                onChange={(e) => setReason(e.target.value)}
                placeholder="vd: Đau họng, sốt nhẹ, tái khám định kỳ..."
              />
            </label>
            <div className="actions">
              <button type="submit" disabled={busy}>
                {busy ? 'Đang tạo lượt…' : 'Đưa vào hàng chờ'}
              </button>
              <button
                type="button"
                className="secondary"
                onClick={() => {
                  setSelected(null);
                  setReason('');
                }}
              >
                Chọn người khác
              </button>
            </div>
          </form>
        </section>
      )}

      <details className="collapsible">
        <summary>
          <span>Lượt vừa tiếp nhận tại quầy ({recent.length})</span>
          <span className="context">Bấm để mở / thu gọn</span>
        </summary>
        {loadingRecent ? (
          <p className="context">Đang tải danh sách…</p>
        ) : recent.length === 0 ? (
          <p className="context">Chưa có lượt tiếp nhận nào gần đây.</p>
        ) : (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Thời gian</th>
                  <th>Bệnh nhân</th>
                  <th>Lý do khám</th>
                  <th>Trạng thái</th>
                </tr>
              </thead>
              <tbody>
                {recent.map((v) => {
                  const st = VISIT_STATUS[v.status] ?? { label: v.status, cls: 'pill' };
                  return (
                    <tr key={v.id}>
                      <td>{v.time}</td>
                      <td>
                        <b>{v.fullName}</b>
                        <small>
                          {v.patientCode} · {fmtDate(v.birthDate)}
                        </small>
                      </td>
                      <td>{v.reason}</td>
                      <td>
                        <span className={st.cls}>{st.label}</span>
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </details>
    </>
  );
}
