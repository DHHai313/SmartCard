import { ReactNode } from 'react';
import { BrowserRouter, NavLink, Navigate, Outlet, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import { getSession, Role, setSession } from './lib/api';
import { useStation } from './lib/StationPicker';
import { AdminAccounts } from './pages/AdminAccounts';
import { AdminAudit } from './pages/AdminAudit';
import { AdminCards } from './pages/AdminCards';
import { AdminOverview } from './pages/AdminOverview';
import { DoctorExam } from './pages/DoctorExam';
import { DoctorHistory } from './pages/DoctorHistory';
import { DoctorWaiting } from './pages/DoctorWaiting';
import { ChangePassword, Login } from './pages/Login';
import { Patient } from './pages/Patient';
import { StaffCashier } from './pages/StaffCashier';
import { StaffPatients } from './pages/StaffPatients';
import { StaffReception } from './pages/StaffReception';
import { StaffWallet } from './pages/StaffWallet';

const ROLE_LABEL: Record<Role, string> = {
  ADMIN: 'Quản trị viên',
  STAFF: 'Nhân viên',
  DOCTOR: 'Bác sĩ',
  PATIENT: 'Bệnh nhân',
};

const MENU: Record<Role, { to: string; label: string; page: ReactNode }[]> = {
  ADMIN: [
    { to: '/admin', label: 'Tổng quan', page: <AdminOverview /> },
    { to: '/cards', label: 'Quản lý thẻ', page: <AdminCards /> },
    { to: '/accounts', label: 'Tài khoản nhân sự', page: <AdminAccounts /> },
    { to: '/audit', label: 'Nhật ký hoạt động', page: <AdminAudit /> },
  ],
  STAFF: [
    { to: '/reception', label: 'Tiếp nhận khám', page: <StaffReception /> },
    { to: '/cashier', label: 'Thu ngân', page: <StaffCashier /> },
    { to: '/wallet', label: 'Ví & thẻ', page: <StaffWallet /> },
    { to: '/patients', label: 'Hồ sơ bệnh nhân', page: <StaffPatients /> },
  ],
  DOCTOR: [
    { to: '/doctor/waiting', label: 'Hàng chờ', page: <DoctorWaiting /> },
    { to: '/doctor/exam', label: 'Lượt đang khám', page: <DoctorExam /> },
    { to: '/doctor/history', label: 'Lịch sử khám', page: <DoctorHistory /> },
  ],
  PATIENT: [{ to: '/me', label: 'Hồ sơ của tôi', page: <Patient /> }],
};

export function BrandMark({ dark = false }: { dark?: boolean }) {
  return (
    <span className="brand">
      <span className={dark ? 'brand-mark dark' : 'brand-mark'} aria-hidden="true">
        <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="2.6" strokeLinecap="round">
          <path d="M12 5v14M5 12h14" />
        </svg>
      </span>
      <span className={dark ? 'brand-name dark' : 'brand-name'}>Smedicard</span>
    </span>
  );
}

function todayVi() {
  return new Date().toLocaleDateString('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' });
}

function StaffStationChip() {
  const { stationId, stations, selectStation } = useStation();
  if (stations.length === 0) return <span className="pill warn">Chưa có quầy</span>;
  return (
    <label className="toolbar-station">
      <span>Quầy</span>
      <select
        aria-label="Quầy đang chọn"
        value={stationId}
        onChange={(e) => selectStation(Number(e.target.value))}
      >
        {stations.map((s) => (
          <option key={s.id} value={s.id}>
            {s.name}
          </option>
        ))}
      </select>
    </label>
  );
}

function Layout() {
  const session = getSession();
  const loc = useLocation();
  const navigate = useNavigate();
  if (!session) return <Navigate to="/login" replace />;
  if (session.mustChangePassword) return <Navigate to="/password" replace />;

  const logout = () => {
    setSession(null);
    window.location.assign('/login');
  };

  if (session.role === 'PATIENT') {
    return (
      <div className="portal-shell">
        <header className="portal-bar">
          <BrandMark dark />
          <div className="portal-actions">
            <span className="context">
              Bệnh nhân · <b>{session.username}</b>
            </span>
            <NavLink to="/password">Đổi mật khẩu</NavLink>
            <button type="button" className="secondary" onClick={logout}>
              Đăng xuất
            </button>
          </div>
        </header>
        <main className="portal-body">
          <Outlet />
        </main>
      </div>
    );
  }

  const items = MENU[session.role];
  const currentItem = items.find((m) => m.to === loc.pathname) ?? items[0];

  return (
    <div className="app-shell">
      <aside className="sidebar" aria-label="Điều hướng chính">
        <div className="sidebar-top">
          <BrandMark />
          <div className="desktop-nav">
            <div className="sidebar-group">{ROLE_LABEL[session.role]}</div>
            <nav className="sidebar-nav">
              {items.map((item) => (
                <NavLink key={item.to} to={item.to}>
                  {item.label}
                </NavLink>
              ))}
            </nav>
          </div>
          {items.length > 1 && (
            <label className="mobile-nav-select">
              <span>{session.role === 'DOCTOR' ? 'Phòng khám' : 'Nghiệp vụ'}</span>
              <select
                aria-label={session.role === 'DOCTOR' ? 'Phòng khám' : 'Nghiệp vụ'}
                value={currentItem.to}
                onChange={(e) => navigate(e.target.value)}
              >
                {items.map((item) => (
                  <option key={item.to} value={item.to}>
                    {item.label}
                  </option>
                ))}
              </select>
            </label>
          )}
        </div>
        <div className="sidebar-footer">
          <div className="session-card">
            <b>{session.username}</b>
            <span>{ROLE_LABEL[session.role]}</span>
          </div>
          <NavLink to="/password" className="sidebar-action">
            Đổi mật khẩu
          </NavLink>
          <button type="button" className="sidebar-action" onClick={logout}>
            Đăng xuất
          </button>
        </div>
      </aside>

      <div className="workspace">
        <header className="toolbar">
          <div className="breadcrumb">
            <span>Không gian làm việc</span>
            <span aria-hidden="true">›</span>
            <strong>{currentItem.label}</strong>
          </div>
          <div className="toolbar-meta">
            {(session.role === 'STAFF' || session.role === 'ADMIN') && <StaffStationChip />}
            <span>{todayVi()}</span>
            {import.meta.env.VITE_DEMO ? (
              <span className="pill warn">Chế độ demo</span>
            ) : (
              <span className="pill">Phiên đang hoạt động</span>
            )}
          </div>
        </header>
        <main className="workspace-body">
          <Outlet />
        </main>
      </div>
    </div>
  );
}

/** Ẩn trang trên web chỉ để tiện dùng. Quyền thật luôn do backend kiểm ở từng API. */
function Guard({ role, children }: { role: Role; children: ReactNode }) {
  const session = getSession();
  if (!session) return <Navigate to="/login" replace />;
  if (session.mustChangePassword) return <Navigate to="/password" replace />;
  return session.role === role ? <>{children}</> : <Navigate to="/" replace />;
}

function Home() {
  const session = getSession();
  if (!session) return <Navigate to="/login" replace />;
  if (session.mustChangePassword) return <Navigate to="/password" replace />;
  return <Navigate to={MENU[session.role][0].to} replace />;
}

function AuthShell({ children }: { children: ReactNode }) {
  return (
    <div className="auth-shell">
      <section className="auth-hero">
        <div>
          <BrandMark />
          <div className="auth-hero-copy">
            <p className="eyebrow lime">HỆ THỐNG THẺ BỆNH NHÂN</p>
            <h1>
              Một thẻ bệnh nhân,
              <br />
              một hồ sơ xuyên suốt.
            </h1>
            <p className="auth-hero-desc">
              Kết nối tiếp nhận, phòng khám và thu ngân trong cùng một không gian làm việc an toàn với Java Card.
            </p>
          </div>
        </div>

        <div className="preview-card" aria-hidden="true">
          <div className="preview-card-top">
            <span>SMEDICARD / THẺ BỆNH NHÂN</span>
            <span>RSA-2048 · AES</span>
          </div>
          <div>
            <p className="preview-card-name">Nguyễn Minh Anh</p>
            <p className="preview-card-code">BN00000001 · HC26000001</p>
          </div>
        </div>

        <div className="auth-hero-foot">
          <b>Smedicard v3</b>
          <span>Xác thực PIN · Hồ sơ mã hóa · Ví điện tử y tế</span>
        </div>
      </section>

      <main className="auth-main">
        <div className="auth-box">{children}</div>
      </main>
    </div>
  );
}

function PasswordPage() {
  return getSession() ? (
    <AuthShell>
      <ChangePassword />
    </AuthShell>
  ) : (
    <Navigate to="/login" replace />
  );
}

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route
          path="/login"
          element={
            <AuthShell>
              <Login />
              {import.meta.env.VITE_DEMO && (
                <aside className="auth-demo-note">
                  <h2>Tài khoản thử (chế độ demo)</h2>
                  <p>
                    Nhân viên <b>nhanvien</b> · Quản trị <b>admin</b> · Bác sĩ <b>bacsi</b> · Bệnh nhân <b>benhnhan</b>
                    <br />
                    Mật khẩu: <b>Demo1234</b>
                  </p>
                </aside>
              )}
            </AuthShell>
          }
        />
        <Route path="/password" element={<PasswordPage />} />
        <Route element={<Layout />}>
          <Route index element={<Home />} />
          <Route path="/desk" element={<Navigate to="/reception" replace />} />
          <Route path="/system" element={<Navigate to="/accounts" replace />} />
          <Route path="/doctor" element={<Navigate to="/doctor/waiting" replace />} />
          {(Object.keys(MENU) as Role[]).flatMap((role) =>
            MENU[role].map((item) => (
              <Route key={item.to} path={item.to} element={<Guard role={role}>{item.page}</Guard>} />
            )),
          )}
        </Route>
        <Route path="*" element={<Home />} />
      </Routes>
    </BrowserRouter>
  );
}
