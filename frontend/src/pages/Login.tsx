import { FormEvent, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, getSession, Session, setSession } from '../lib/api';
import { PasswordInput } from '../lib/fields';

export function Login() {
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const go = useNavigate();

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const username = String(f.get('username') ?? '').trim();
    const password = String(f.get('password') ?? '');
    setError('');
    setBusy(true);
    setSession(null);
    try {
      const s = await api.post<Session>('/auth/login', { username, password });
      setSession(s);
      go(s.mustChangePassword ? '/password' : '/', { replace: true });
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit}>
      <p className="eyebrow">TRUY CẬP HỆ THỐNG</p>
      <h1>Đăng nhập</h1>
      <p className="auth-sub">Dùng tài khoản được cấp để truy cập không gian làm việc phù hợp với vai trò của bạn.</p>
      <label>
        Tên đăng nhập hoặc mã bệnh nhân
        <input name="username" autoComplete="username" placeholder="vd: admin, BN00000001" required />
      </label>
      <label>
        Mật khẩu
        <PasswordInput name="password" autoComplete="current-password" placeholder="Nhập mật khẩu" required />
      </label>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <button type="submit" disabled={busy}>
        {busy ? 'Đang đăng nhập…' : 'Đăng nhập'}
      </button>
    </form>
  );
}

export function ChangePassword() {
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const go = useNavigate();
  const session = getSession();

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const oldPassword = String(f.get('old') ?? '');
    const newPassword = String(f.get('new') ?? '');
    const again = String(f.get('again') ?? '');
    if (newPassword !== again) {
      setError('Hai lần nhập mật khẩu mới không giống nhau');
      return;
    }
    setError('');
    setBusy(true);
    try {
      await api.post('/auth/password', { oldPassword, newPassword });
      setSession(null);
      go('/login', { replace: true });
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <form onSubmit={submit}>
      <p className="eyebrow">BẢO MẬT TÀI KHOẢN</p>
      <h1>Đổi mật khẩu</h1>
      {session?.mustChangePassword ? (
        <p className="notice">Đây là lần đăng nhập đầu, bạn cần đặt mật khẩu mới trước khi tiếp tục.</p>
      ) : (
        <p className="auth-sub">Đặt mật khẩu mới dài từ 8 đến 64 ký tự và khác mật khẩu hiện tại.</p>
      )}
      <label>
        Mật khẩu hiện tại
        <PasswordInput name="old" autoComplete="current-password" required />
      </label>
      <label>
        Mật khẩu mới (8–64 ký tự)
        <PasswordInput name="new" autoComplete="new-password" minLength={8} maxLength={64} required />
      </label>
      <label>
        Nhập lại mật khẩu mới
        <PasswordInput name="again" autoComplete="new-password" minLength={8} maxLength={64} required />
      </label>
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}
      <button type="submit" disabled={busy}>
        {busy ? 'Đang lưu…' : 'Lưu mật khẩu'}
      </button>
      <div className="actions">
        {!session?.mustChangePassword && (
          <button type="button" className="secondary" onClick={() => go('/')}>
            Quay lại
          </button>
        )}
        <button
          type="button"
          className="secondary"
          onClick={() => {
            setSession(null);
            go('/login', { replace: true });
          }}
        >
          Đăng xuất
        </button>
      </div>
    </form>
  );
}
