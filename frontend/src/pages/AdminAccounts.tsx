import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, getSession } from '../lib/api';
import { CopyButton } from '../lib/fields';

type Account = { username: string; fullName: string; role: string; active: boolean };

const ROLE_NAME: Record<string, string> = {
  ADMIN: 'Quản trị viên',
  STAFF: 'Nhân viên y tế',
  DOCTOR: 'Bác sĩ',
};

export function AdminAccounts() {
  const navigate = useNavigate();
  const currentUsername = getSession()?.username ?? '';

  const [accounts, setAccounts] = useState<Account[]>([]);
  const [query, setQuery] = useState('');
  const [roleFilter, setRoleFilter] = useState('');
  const [statusFilter, setStatusFilter] = useState('');

  const [showCreate, setShowCreate] = useState(false);
  const [selected, setSelected] = useState<Account | null>(null);
  const [message, setMessage] = useState('');
  const [tempSecret, setTempSecret] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      const list = await api.get<Account[]>('/admin/accounts');
      setAccounts(list);
      setSelected((prev) => (prev ? (list.find((a) => a.username === prev.username) ?? prev) : null));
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
      setMessage(`Đã tạo tài khoản "${username}". Mật khẩu tạm: ${r.tempPassword} (chỉ hiện một lần).`);
      setTempSecret(r.tempPassword);
      form.reset();
      setShowCreate(false);
      await load();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function resetPassword(acc: Account) {
    const ok = window.confirm(`Cấp lại mật khẩu tạm cho ${acc.fullName} (${acc.username})?`);
    if (!ok) return;
    setError('');
    setMessage('');
    setTempSecret(null);
    setBusy(true);
    try {
      const r = await api.post<{ tempPassword: string }>(`/admin/accounts/${acc.username}/password`);
      setMessage(`Mật khẩu tạm mới của "${acc.username}": ${r.tempPassword} (chỉ hiện một lần).`);
      setTempSecret(r.tempPassword);
      await load();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function toggleStatus(acc: Account) {
    const nextActive = !acc.active;
    const ok = window.confirm(
      nextActive
        ? `Kích hoạt lại tài khoản ${acc.fullName} (${acc.username})?`
        : `Ngừng hoạt động tài khoản ${acc.fullName} (${acc.username})?\nTên nhân sự vẫn được giữ nguyên trên các bản ghi lịch sử cũ.`,
    );
    if (!ok) return;
    setError('');
    setMessage('');
    setTempSecret(null);
    setBusy(true);
    try {
      await api.post(`/admin/accounts/${acc.username}/status`, { active: nextActive });
      setMessage(
        nextActive
          ? `Đã kích hoạt lại tài khoản "${acc.username}".`
          : `Đã ngừng hoạt động tài khoản "${acc.username}".`,
      );
      await load();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const filtered = accounts.filter((a) => {
    const k = query.trim().toLowerCase();
    if (k && !a.username.toLowerCase().includes(k) && !a.fullName.toLowerCase().includes(k)) return false;
    if (roleFilter && a.role !== roleFilter) return false;
    if (statusFilter === 'active' && !a.active) return false;
    if (statusFilter === 'inactive' && a.active) return false;
    return true;
  });

  return (
    <>
      <div className="heading">
        <div>
          <h1>Tài khoản nhân sự</h1>
          <p>Tìm nhanh nhân sự cần hỗ trợ, cấp lại mật khẩu, ngừng hoạt động hoặc xem lịch sử thao tác.</p>
        </div>
        <button type="button" onClick={() => setShowCreate((v) => !v)}>
          {showCreate ? 'Đóng biểu mẫu' : '+ Tạo tài khoản'}
        </button>
      </div>

      {message && (
        <div className="success inline" role="status">
          <span>{message}</span>
          {tempSecret && <CopyButton value={tempSecret} label="Sao chép mật khẩu tạm" />}
        </div>
      )}
      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          <button type="button" className="secondary" onClick={load}>
            Thử lại
          </button>
        </div>
      )}

      {showCreate && (
        <section className="card">
          <h2>Tạo tài khoản nhân sự mới</h2>
          <form className="form-grid" onSubmit={createAccount}>
            <label>
              Tên đăng nhập (4–31 ký tự, chữ thường, số hoặc dấu chấm)<span className="req">*</span>
              <input name="username" pattern="[a-z][a-z0-9.]{3,30}" placeholder="vd: bs.minh" required />
            </label>
            <label>
              Họ tên<span className="req">*</span>
              <input name="fullName" required />
            </label>
            <label>
              Vai trò<span className="req">*</span>
              <select name="role" defaultValue="STAFF">
                <option value="STAFF">Nhân viên y tế</option>
                <option value="DOCTOR">Bác sĩ</option>
                <option value="ADMIN">Quản trị viên</option>
              </select>
            </label>
            <div className="actions">
              <button type="submit" disabled={busy}>
                {busy ? 'Đang tạo…' : 'Tạo tài khoản'}
              </button>
              <button type="button" className="secondary" onClick={() => setShowCreate(false)}>
                Hủy
              </button>
            </div>
          </form>
        </section>
      )}

      {selected && (
        <section className="card">
          <div className="summary-strip" style={{ marginTop: 0 }}>
            <div>
              <b>{selected.fullName}</b> · {selected.username} · {ROLE_NAME[selected.role] ?? selected.role}
            </div>
            <div className="inline">
              <span className={selected.active ? 'pill' : 'pill danger'}>
                {selected.active ? 'Đang hoạt động' : 'Ngừng hoạt động'}
              </span>
              <button type="button" className="secondary" onClick={() => setSelected(null)}>
                Đóng
              </button>
            </div>
          </div>
          <div className="actions">
            <button type="button" disabled={busy} onClick={() => resetPassword(selected)}>
              Cấp lại mật khẩu
            </button>
            <button
              type="button"
              className="secondary"
              onClick={() => navigate(`/audit?actor=${encodeURIComponent(selected.username)}`)}
            >
              Xem lịch sử
            </button>
            {selected.username !== currentUsername && (
              <button
                type="button"
                className={selected.active ? 'danger' : 'secondary'}
                disabled={busy}
                onClick={() => toggleStatus(selected)}
              >
                {selected.active ? 'Ngừng hoạt động' : 'Kích hoạt lại'}
              </button>
            )}
          </div>
        </section>
      )}

      <section className="card">
        <div className="form-grid">
          <label>
            Tìm theo họ tên hoặc tên đăng nhập
            <input
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="vd: staff1, Nguyễn Minh..."
            />
          </label>
          <div className="form-grid">
            <label>
              Vai trò
              <select value={roleFilter} onChange={(e) => setRoleFilter(e.target.value)}>
                <option value="">Tất cả vai trò</option>
                <option value="STAFF">Nhân viên y tế</option>
                <option value="DOCTOR">Bác sĩ</option>
                <option value="ADMIN">Quản trị viên</option>
              </select>
            </label>
            <label>
              Trạng thái
              <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
                <option value="">Tất cả trạng thái</option>
                <option value="active">Đang hoạt động</option>
                <option value="inactive">Ngừng hoạt động</option>
              </select>
            </label>
          </div>
        </div>

        <div className="scroll">
          <table>
            <thead>
              <tr>
                <th>Họ tên &amp; Tên đăng nhập</th>
                <th>Vai trò</th>
                <th>Trạng thái</th>
                <th />
              </tr>
            </thead>
            <tbody>
              {filtered.map((a) => (
                <tr key={a.username} className="row-selectable" onClick={() => setSelected(a)}>
                  <td>
                    <b>{a.fullName}</b>
                    <small>{a.username}</small>
                  </td>
                  <td>{ROLE_NAME[a.role] ?? a.role}</td>
                  <td>
                    <span className={a.active ? 'pill' : 'pill danger'}>
                      {a.active ? 'Đang hoạt động' : 'Ngừng hoạt động'}
                    </span>
                  </td>
                  <td>
                    <button
                      type="button"
                      className="secondary"
                      onClick={(e) => {
                        e.stopPropagation();
                        setSelected(a);
                      }}
                    >
                      Chi tiết
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {filtered.length === 0 && <p className="context">Không có tài khoản nào khớp bộ lọc.</p>}
      </section>
    </>
  );
}
