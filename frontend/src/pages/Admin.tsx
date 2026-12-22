import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { CopyButton } from '../lib/fields';
import { useStation } from '../lib/StationPicker';

type PendingCard = { code: string; fullName: string; birthDate: string };
type Dashboard = {
  patients: number;
  activeCards: number;
  lockedCards: number;
  unpaidInvoices: number;
  pendingCards: number;
  activeStaff: number;
};
type PatientRow = {
  code: string;
  fullName: string;
  birthDate: string;
  phone: string;
  cardCode: string | null;
  cardStatus: string | null;
};
type Account = { username: string; fullName: string; role: string; active: boolean };
type AuditLog = {
  id: number;
  time: string;
  actor: string;
  action: string;
  target: string | null;
  detail: string | null;
};

const CARD_STATUS: Record<string, string> = {
  ACTIVE: 'Đang hoạt động',
  LOCKED: 'Đang khóa',
  ISSUING: 'Đang cấp',
  REPLACED: 'Đã thay thế',
};

const ROLE_NAME: Record<string, string> = {
  ADMIN: 'Quản trị viên',
  STAFF: 'Nhân viên y tế',
  DOCTOR: 'Bác sĩ',
};

export function AdminCards() {
  const { stationId, picker } = useStation();
  const [summary, setSummary] = useState<Dashboard | null>(null);
  const [pending, setPending] = useState<PendingCard[]>([]);
  const [query, setQuery] = useState('');
  const [patients, setPatients] = useState<PatientRow[]>([]);
  const [patientCode, setPatientCode] = useState('');
  const [reason, setReason] = useState('');
  const [commandId, setCommandId] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  const loadPending = useCallback(async () => {
    try {
      const [p, d] = await Promise.all([
        api.get<PendingCard[]>('/admin/pending-cards'),
        api.get<Dashboard>('/admin/dashboard').catch(() => null),
      ]);
      setPending(p);
      setSummary(d);
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  const loadPatients = useCallback(async () => {
    try {
      setPatients(await api.get<PatientRow[]>('/desk/patients?q=' + encodeURIComponent(query)));
    } catch (e) {
      setError((e as Error).message);
    }
  }, [query]);

  useEffect(() => {
    loadPending();
  }, [loadPending]);

  useEffect(() => {
    const t = setTimeout(loadPatients, 250);
    return () => clearTimeout(t);
  }, [loadPatients]);

  const reloadAll = useCallback(() => {
    loadPending();
    loadPatients();
  }, [loadPending, loadPatients]);

  async function issueFirstCard(code: string) {
    setError('');
    setMessage('');
    try {
      const r = await api.post<{ commandId: number }>('/admin/cards/issue', {
        patientCode: code,
        stationId,
        reason: null,
      });
      setCommandId(r.commandId);
      setMessage(`Đã gửi lệnh cấp thẻ cho ${code} tới quầy.`);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  async function runCardAction(action: 'reset-pin' | 'issue' | 'lock' | 'unlock') {
    const code = patientCode.trim().toUpperCase();
    if (!code) {
      setError('Hãy nhập hoặc chọn mã bệnh nhân.');
      return;
    }
    setError('');
    setMessage('');
    try {
      if (action === 'lock') {
        await api.post(`/desk/cards/${code}/lock`);
        setMessage(`Đã khóa thẻ của bệnh nhân ${code}.`);
        reloadAll();
      } else if (action === 'unlock') {
        await api.post(`/admin/cards/${code}/unlock`);
        setMessage(`Đã mở khóa thẻ của bệnh nhân ${code}.`);
        reloadAll();
      } else {
        const r = await api.post<{ commandId: number }>(`/admin/cards/${action}`, {
          patientCode: code,
          stationId,
          reason: reason.trim(),
        });
        setCommandId(r.commandId);
        setMessage(
          action === 'issue'
            ? `Đã tạo lệnh cấp lại thẻ cho ${code}. Thẻ cũ đã được khóa.`
            : `Đã tạo lệnh đặt lại PIN cho ${code}.`,
        );
      }
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">QUẢN TRỊ THẺ</p>
          <h1>Quản lý thẻ bệnh nhân</h1>
          <p>Cấp thẻ mới, cấp lại thẻ mất, đặt lại PIN và khóa/mở khóa thẻ.</p>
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
      <CommandBox id={commandId} onDone={reloadAll} />

      {summary && (
        <section className="grid four" aria-label="Tổng quan hệ thống">
          <div className="metric">
            <b>{summary.patients}</b>
            <span>Tổng bệnh nhân</span>
          </div>
          <div className="metric">
            <b>{summary.activeCards}</b>
            <span>Thẻ đang hoạt động</span>
          </div>
          <div className="metric">
            <b>{summary.lockedCards}</b>
            <span>Thẻ đang khóa</span>
          </div>
          <div className="metric">
            <b>{summary.unpaidInvoices}</b>
            <span>Hóa đơn chưa thu</span>
          </div>
        </section>
      )}

      <section className="card">
        <h2>Hồ sơ chờ cấp thẻ lần đầu ({pending.length})</h2>
        {pending.length > 0 ? (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Mã BN</th>
                  <th>Họ tên</th>
                  <th>Ngày sinh</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {pending.map((p) => (
                  <tr key={p.code}>
                    <td>{p.code}</td>
                    <td>{p.fullName}</td>
                    <td>{p.birthDate}</td>
                    <td>
                      <button type="button" disabled={!stationId} onClick={() => issueFirstCard(p.code)}>
                        Cấp thẻ
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <p>Không có hồ sơ nào đang chờ cấp thẻ.</p>
        )}
      </section>

      <section className="card">
        <h2>Xử lý thẻ đã cấp</h2>
        <div className="form-grid">
          <label>
            Mã bệnh nhân
            <input
              value={patientCode}
              onChange={(e) => setPatientCode(e.target.value)}
              placeholder="vd: BN00000001 (hoặc bấm Chọn ở bảng dưới)"
            />
          </label>
          <label>
            Lý do (bắt buộc ít nhất 5 ký tự khi cấp lại thẻ / đặt lại PIN)
            <input
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              placeholder="vd: Bệnh nhân báo mất thẻ / Quên PIN, đã đối chiếu CCCD"
            />
          </label>
        </div>
        <div className="actions">
          <button type="button" disabled={!stationId} onClick={() => runCardAction('reset-pin')}>
            Đặt lại PIN
          </button>
          <button type="button" disabled={!stationId} onClick={() => runCardAction('issue')}>
            Cấp lại thẻ
          </button>
          <button type="button" className="danger" onClick={() => runCardAction('lock')}>
            Khóa thẻ
          </button>
          <button type="button" className="secondary" onClick={() => runCardAction('unlock')}>
            Mở khóa thẻ
          </button>
        </div>

        <h3>Tra cứu bệnh nhân & trạng thái thẻ</h3>
        <input
          className="search"
          value={query}
          onChange={(e) => setQuery(e.target.value)}
          placeholder="Tìm theo mã BN, họ tên hoặc số điện thoại"
        />
        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>Mã BN</th>
                <th>Họ tên</th>
                <th>Ngày sinh</th>
                <th>Thẻ hiện tại</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {patients.map((p) => (
                <tr key={p.code}>
                  <td>{p.code}</td>
                  <td>
                    <b>{p.fullName}</b>
                    <small>{p.phone}</small>
                  </td>
                  <td>{p.birthDate}</td>
                  <td>
                    {p.cardCode
                      ? `${p.cardCode} (${CARD_STATUS[p.cardStatus ?? ''] ?? p.cardStatus})`
                      : 'Chưa cấp'}
                  </td>
                  <td>
                    <button type="button" className="secondary" onClick={() => setPatientCode(p.code)}>
                      Chọn
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>
    </>
  );
}

export function AdminSystem() {
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [logs, setLogs] = useState<AuditLog[]>([]);
  const [hasMoreLogs, setHasMoreLogs] = useState(false);
  const [message, setMessage] = useState('');
  const [tempSecret, setTempSecret] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      const [a, l] = await Promise.all([
        api.get<Account[]>('/admin/accounts'),
        api.get<AuditLog[]>('/admin/audit'),
      ]);
      setAccounts(a);
      setLogs(l);
      setHasMoreLogs(l.length === 100);
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  async function createAccount(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    const username = String(f.get('username') ?? '').trim();
    const fullName = String(f.get('fullName') ?? '').trim();
    const role = String(f.get('role') ?? 'STAFF');
    setError('');
    setMessage('');
    setTempSecret(null);
    setBusy(true);
    try {
      const r = await api.post<{ tempPassword: string }>('/admin/accounts', { username, fullName, role });
      setMessage(
        `Đã tạo tài khoản "${username}". Mật khẩu tạm: ${r.tempPassword} (chỉ hiện một lần, hãy giao cho nhân sự).`,
      );
      setTempSecret(r.tempPassword);
      form.reset();
      await load();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function resetAccountPassword(username: string) {
    setError('');
    setMessage('');
    setTempSecret(null);
    try {
      const r = await api.post<{ tempPassword: string }>(`/admin/accounts/${username}/password`);
      setMessage(`Mật khẩu tạm mới của "${username}": ${r.tempPassword} (chỉ hiện một lần).`);
      setTempSecret(r.tempPassword);
      await load();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  async function loadMoreAudit() {
    const lastId = logs[logs.length - 1]?.id;
    if (!lastId) return;
    try {
      const more = await api.get<AuditLog[]>(`/admin/audit?before=${lastId}`);
      setLogs((prev) => [...prev, ...more]);
      setHasMoreLogs(more.length === 100);
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">HỆ THỐNG &amp; GIÁM SÁT</p>
          <h1>Tài khoản & Nhật ký hệ thống</h1>
          <p>Quản lý tài khoản nhân viên, bác sĩ, quản trị và theo dõi nhật ký thao tác.</p>
        </div>
      </div>

      {message && (
        <div className="success inline" role="status">
          <span>{message}</span>
          {tempSecret && <CopyButton value={tempSecret} label="Sao chép mật khẩu tạm" />}
        </div>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}

      <section className="grid three">
        <div className="metric">
          <b>{accounts.length}</b>
          <span>Tài khoản nhân sự</span>
        </div>
        <div className="metric">
          <b>{accounts.filter((a) => a.active).length}</b>
          <span>Đang hoạt động</span>
        </div>
        <div className="metric">
          <b>{logs.length}</b>
          <span>Dòng nhật ký đang hiển thị</span>
        </div>
      </section>

      <section className="card">
        <h2>Tạo tài khoản nhân sự</h2>
        <form className="form-grid" onSubmit={createAccount}>
          <label>
            Tên đăng nhập (4–31 ký tự, chữ thường, số hoặc dấu chấm)
            <input name="username" pattern="[a-z][a-z0-9.]{3,30}" placeholder="vd: bs.minh" required />
          </label>
          <label>
            Họ tên
            <input name="fullName" required />
          </label>
          <label>
            Vai trò
            <select name="role" defaultValue="STAFF">
              <option value="STAFF">Nhân viên y tế</option>
              <option value="DOCTOR">Bác sĩ</option>
              <option value="ADMIN">Quản trị viên</option>
            </select>
          </label>
          <div className="actions">
            <button disabled={busy}>{busy ? 'Đang tạo…' : 'Tạo tài khoản'}</button>
          </div>
        </form>
      </section>

      <section className="card">
        <h2>Danh sách tài khoản</h2>
        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>Tên đăng nhập</th>
                <th>Họ tên</th>
                <th>Vai trò</th>
                <th>Trạng thái</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {accounts.map((a) => (
                <tr key={a.username}>
                  <td>{a.username}</td>
                  <td>{a.fullName}</td>
                  <td>{ROLE_NAME[a.role] ?? a.role}</td>
                  <td>{a.active ? 'Đang hoạt động' : 'Đã khóa'}</td>
                  <td>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => resetAccountPassword(a.username)}
                    >
                      Cấp lại mật khẩu
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      <section className="card">
        <h2>Nhật ký hoạt động</h2>
        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>Thời gian</th>
                <th>Người thực hiện</th>
                <th>Hành động</th>
                <th>Đối tượng</th>
                <th>Chi tiết</th>
              </tr>
            </thead>
            <tbody>
              {logs.map((l) => (
                <tr key={l.id}>
                  <td>{l.time}</td>
                  <td>{l.actor}</td>
                  <td>{l.action}</td>
                  <td>{l.target ?? '—'}</td>
                  <td>{l.detail ?? '—'}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {hasMoreLogs && (
          <div className="actions">
            <button type="button" className="secondary" onClick={loadMoreAudit}>
              Tải thêm nhật ký cũ hơn
            </button>
          </div>
        )}
      </section>
    </>
  );
}
