# 07. Frontend

**Kết quả:** web React cho 4 vai trò, chạy ở cổng 5173.
**Cần trước:** bảng API ở file `02`, mục 5. Chưa có backend vẫn làm được tới bước 4.

| Trang | Vai trò | File |
|---|---|---|
| Đăng nhập, đổi mật khẩu | Tất cả | `pages/Login.tsx` |
| Quầy tiếp nhận và thu ngân | Nhân viên | `pages/StaffDesk.tsx` |
| Hồ sơ bệnh nhân | Nhân viên | `pages/StaffPatients.tsx` |
| Khám bệnh | Bác sĩ | `pages/Doctor.tsx` |
| Quản lý thẻ, tài khoản, nhật ký | Admin | `pages/Admin.tsx` |
| Hồ sơ của tôi | Bệnh nhân | `pages/Patient.tsx` |

## Bước 1. Tạo dự án

```powershell
npm create vite@5 frontend -- --template react-ts
cd frontend
npm install
npm install react-router-dom@6
```

Xóa `src/App.css` và `src/index.css`. Không cần Redux, axios hay thư viện giao diện. Ít thư viện thì dễ giải thích.

`vite.config.ts`:

```ts
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  // Trình duyệt chỉ thấy một địa chỉ, nên không phải mở CORS ở backend
  server: { port: 5173, proxy: { '/api': 'http://127.0.0.1:8080' } },
});
```

## Bước 2. Gọi API

`src/lib/api.ts`:

```ts
export type Role = 'ADMIN' | 'STAFF' | 'DOCTOR' | 'PATIENT';
export type Session = { token: string; username: string; role: Role; mustChangePassword: boolean };

const KEY = 'session';

export function getSession(): Session | null {
  const raw = sessionStorage.getItem(KEY);
  return raw ? (JSON.parse(raw) as Session) : null;
}

export function setSession(s: Session | null) {
  if (s) sessionStorage.setItem(KEY, JSON.stringify(s));
  else sessionStorage.removeItem(KEY);
}

/** Mọi lời gọi API đi qua đây. Lỗi ném ra là câu tiếng Việt của máy chủ. */
async function call<T>(method: string, path: string, body?: unknown): Promise<T> {
  const session = getSession();
  let res: Response;
  try {
    res = await fetch('/api' + path, {
      method,
      headers: {
        ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        ...(session ? { Authorization: 'Bearer ' + session.token } : {}),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });
  } catch {
    throw new Error('Không kết nối được máy chủ');
  }
  if (res.status === 401 && session) {
    setSession(null);
    window.location.assign('/login');
  }
  const text = await res.text();
  if (!res.ok) {
    let message = res.status === 403 ? 'Bạn không có quyền làm việc này' : `Lỗi ${res.status}`;
    try {
      message = JSON.parse(text).message ?? message;
    } catch {
      // máy chủ không trả JSON thì giữ câu mặc định
    }
    throw new Error(message);
  }
  return (text ? JSON.parse(text) : undefined) as T;
}

export const api = {
  get: <T>(path: string) => call<T>('GET', path),
  post: <T = void>(path: string, body?: unknown) => call<T>('POST', path, body ?? {}),
  put: <T = void>(path: string, body: unknown) => call<T>('PUT', path, body),
};

/** Máy chủ tính tiền theo đơn vị nghìn đồng. Chỉ đổi sang đồng lúc hiện ra. */
export const money = (thousand: number) => (thousand * 1000).toLocaleString('vi-VN') + ' đ';
```

Token để ở `sessionStorage`: đóng tab là mất, hợp với máy dùng chung ở quầy. Hàm `money` là **chỗ duy nhất** đổi nghìn đồng sang đồng.

## Bước 3. Khung trang và phân quyền

`src/App.tsx`:

```tsx
import { ReactNode } from 'react';
import { BrowserRouter, NavLink, Navigate, Outlet, Route, Routes } from 'react-router-dom';
import { getSession, Role, setSession } from './lib/api';
import { SecretBox } from './lib/secrets';
import { AdminCards, AdminSystem } from './pages/Admin';
import { AdminCatalog } from './pages/AdminCatalog';
import { Doctor } from './pages/Doctor';
import { DoctorDone } from './pages/DoctorDone';
import { ChangePassword, Login } from './pages/Login';
import { AdminOverview, DoctorOverview, StaffOverview } from './pages/Overview';
import { Patient } from './pages/Patient';
import { StaffDesk } from './pages/StaffDesk';
import { StaffInvoices } from './pages/StaffInvoices';
import { StaffPatients } from './pages/StaffPatients';

const MENU: Record<Role, { to: string; label: string; page: ReactNode }[]> = {
  ADMIN: [
    { to: '/hospital', label: 'Tổng quan', page: <AdminOverview /> },
    { to: '/cards', label: 'Quản lý thẻ', page: <AdminCards /> },
    { to: '/catalog', label: 'Danh mục, giá', page: <AdminCatalog /> },
    { to: '/system', label: 'Tài khoản, nhật ký', page: <AdminSystem /> },
  ],
  STAFF: [
    { to: '/today', label: 'Tổng quan', page: <StaffOverview /> },
    { to: '/desk', label: 'Quầy', page: <StaffDesk /> },
    { to: '/invoices', label: 'Hóa đơn', page: <StaffInvoices /> },
    { to: '/patients', label: 'Hồ sơ', page: <StaffPatients /> },
  ],
  DOCTOR: [
    { to: '/doctor', label: 'Tổng quan', page: <DoctorOverview /> },
    { to: '/exam', label: 'Khám bệnh', page: <Doctor /> },
    { to: '/done', label: 'Đã khám', page: <DoctorDone /> },
  ],
  PATIENT: [{ to: '/me', label: 'Hồ sơ của tôi', page: <Patient /> }],
};

function Layout() {
  const s = getSession();
  if (!s) return <Navigate to="/login" replace />;
  if (s.mustChangePassword) return <Navigate to="/password" replace />;
  return (
    <>
      <nav>
        <b>Thẻ bệnh nhân</b>
        {MENU[s.role].map((m) => <NavLink key={m.to} to={m.to}>{m.label}</NavLink>)}
        <span>{s.username}</span>
        <NavLink to="/password">Đổi mật khẩu</NavLink>
        <button className="plain" onClick={() => { setSession(null); window.location.assign('/login'); }}>Đăng xuất</button>
      </nav>
      <main><SecretBox /><Outlet /></main>
    </>
  );
}

/** Ẩn trang trên web chỉ để dễ dùng. Quyền thật do máy chủ kiểm ở từng API. */
function Guard({ role, children }: { role: Role; children: ReactNode }) {
  return getSession()?.role === role ? children : <Navigate to="/" replace />;
}

function Home() {
  const s = getSession();
  return <Navigate to={s ? MENU[s.role][0].to : '/login'} replace />;
}

export default function App() {
  return (
    <BrowserRouter>
      <Routes>
        <Route path="/login" element={<Login />} />
        <Route path="/password" element={<ChangePassword />} />
        <Route element={<Layout />}>
          <Route index element={<Home />} />
          {(Object.keys(MENU) as Role[]).flatMap((role) => MENU[role].map((m) => (
            <Route key={m.to} path={m.to} element={<Guard role={role}>{m.page}</Guard>} />
          )))}
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </BrowserRouter>
  );
}
```

`src/main.tsx`:

```tsx
import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import App from './App';
import './style.css';

createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>);
```

`src/pages/Login.tsx`:

```tsx
import { FormEvent, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, getSession, Session, setSession } from '../lib/api';
import { PasswordInput } from '../lib/fields';

export function Login() {
  const [error, setError] = useState('');
  const go = useNavigate();

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    setSession(null);
    try {
      const s = await api.post<Session>('/auth/login', { username: f.get('username'), password: f.get('password') });
      setSession(s);
      go(s.mustChangePassword ? '/password' : '/');
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <form className="card narrow" onSubmit={submit}>
      <h1>Đăng nhập</h1>
      <label>Mã bệnh nhân, họ tên hoặc tên đăng nhập<input name="username" autoComplete="username" required /></label>
      <label>Mật khẩu<PasswordInput name="password" autoComplete="current-password" required /></label>
      {error && <p className="error" role="alert">{error}</p>}
      <button>Đăng nhập</button>
    </form>
  );
}

export function ChangePassword() {
  const [error, setError] = useState('');
  const go = useNavigate();

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    if (f.get('new') !== f.get('again')) return setError('Hai lần nhập mật khẩu mới không giống nhau');
    try {
      await api.post('/auth/password', { oldPassword: f.get('old'), newPassword: f.get('new') });
      setSession(null);
      go('/login');
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <form className="card narrow" onSubmit={submit}>
      <h1>Đổi mật khẩu</h1>
      {getSession()?.mustChangePassword && <p>Đây là lần đăng nhập đầu, hãy đặt mật khẩu của riêng bạn.</p>}
      <label>Mật khẩu hiện tại<PasswordInput name="old" autoComplete="current-password" required /></label>
      <label>Mật khẩu mới, ít nhất 8 ký tự<PasswordInput name="new" autoComplete="new-password" minLength={8} required /></label>
      <label>Nhập lại mật khẩu mới<PasswordInput name="again" autoComplete="new-password" required /></label>
      {error && <p className="error" role="alert">{error}</p>}
      <button>Lưu</button>
    </form>
  );
}
```

**Câu cô hay hỏi:** *Sửa `role` trong `sessionStorage` thành ADMIN thì sao?* Menu admin hiện ra, nhưng mọi API đều trả 403, vì máy chủ đọc vai trò từ CSDL. Nên tự thử trước khi báo cáo.

## Bước 4. Nén ảnh ngay trên trình duyệt

`src/lib/photo.ts`:

```ts
const MAX = 6144;

/** Cắt vuông, thu nhỏ và nén JPEG tới khi vừa 6 KB. Trả Base64 không có phần đầu "data:". */
export async function toCardPhoto(file: File): Promise<string> {
  const img = await createImageBitmap(file);
  const side = Math.min(img.width, img.height);
  for (const size of [160, 128, 112, 96, 80]) {
    const canvas = document.createElement('canvas');
    canvas.width = canvas.height = size;
    canvas.getContext('2d')!.drawImage(
      img, (img.width - side) / 2, (img.height - side) / 2, side, side, 0, 0, size, size);
    for (const quality of [0.85, 0.7, 0.55, 0.4]) {
      const base64 = canvas.toDataURL('image/jpeg', quality).split(',')[1];
      if (atob(base64).length <= MAX) return base64;
    }
  }
  throw new Error('Không nén được ảnh, hãy chọn ảnh khác');
}

export const photoUrl = (base64: string | null) => (base64 ? 'data:image/jpeg;base64,' + base64 : undefined);
```

Vẽ lại qua `canvas` còn xóa luôn thông tin ẩn trong ảnh, ví dụ tọa độ nơi chụp.

## Bước 5. Chờ kết quả từ trạm thẻ

Web không biết bệnh nhân bấm PIN lúc nào, nên hỏi lại mỗi giây.

`src/lib/useCommand.ts`:

```ts
import { useEffect, useState } from 'react';
import { api } from './api';

export type CommandStatus = {
  id: number;
  kind: string;
  status: 'PENDING' | 'CLAIMED' | 'DONE' | 'FAILED' | 'EXPIRED';
  note: string | null;
  patientCode: string | null;
  code: string | null;
};

/** Hỏi trạng thái lệnh mỗi giây cho tới khi xong. */
export function useCommand(id: number | null) {
  const [command, setCommand] = useState<CommandStatus | null>(null);
  useEffect(() => {
    setCommand(null);
    if (id === null) return;
    let stopped = false;
    let timer: number;
    const ask = async () => {
      try {
        const c = await api.get<CommandStatus>(`/desk/commands/${id}`);
        if (stopped) return;
        setCommand(c);
        if (c.status !== 'PENDING' && c.status !== 'CLAIMED') return;
      } catch {
        // mất mạng một nhịp thì nhịp sau hỏi lại
      }
      if (!stopped) timer = window.setTimeout(ask, 1000);
    };
    ask();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [id]);
  return command;
}
```

`src/lib/CommandBox.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { api } from './api';
import { CommandStatus, useCommand } from './useCommand';

const TEXT: Record<CommandStatus['status'], string> = {
  PENDING: 'Đang chờ bệnh nhân xác nhận ở máy đọc thẻ…',
  CLAIMED: 'Thẻ đang xử lý. Nếu chờ lâu, mời bệnh nhân cắm lại thẻ và bấm "Xem thẻ của tôi".',
  DONE: 'Đã xong.',
  FAILED: 'Không thành công.',
  EXPIRED: 'Quá 2 phút chưa có ai xác nhận.',
};

type Props = {
  id: number | null;
  onDone?: (c: CommandStatus) => void;
  /** Có thì hiện nút gửi lại khi lệnh nạp, hoàn, chuyển bị hỏng hoặc hết hạn. */
  onResend?: (newId: number) => void;
  onError?: (message: string) => void;
};

/** Khung hiện tiến độ một lệnh gửi tới trạm thẻ. */
export function CommandBox({ id, onDone, onResend, onError }: Props) {
  const c = useCommand(id);
  const [hidden, setHidden] = useState(false);
  useEffect(() => {
    setHidden(false);
    if (c?.status !== 'DONE') return;
    onDone?.(c);
    const t = setTimeout(() => setHidden(true), 8000); // xong 8 giây thì tự ẩn
    return () => clearTimeout(t);
    // chỉ chạy khi trạng thái đổi
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [c?.status]);
  if (id === null || !c || hidden) return null;
  const canResend = onResend && (c.status === 'FAILED' || c.status === 'EXPIRED')
    && ['TOPUP', 'REFUND', 'TRANSFER'].includes(c.kind);

  async function resend() {
    try {
      const r = await api.post<{ commandId: number }>(`/staff/commands/${c!.id}/resend`);
      onResend!(r.commandId);
    } catch (e) {
      onError?.((e as Error).message);
    }
  }

  return (
    <div className={`command ${c.status.toLowerCase()}`} role="status">
      {c.code && <b>{c.code}: </b>}
      {TEXT[c.status]} {c.note}
      {canResend && <button onClick={resend}>Gửi lại, giữ nguyên mã</button>}
    </div>
  );
}
```

`src/lib/StationPicker.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { api } from './api';

type Station = { id: number; name: string };

/** Nhân viên ngồi quầy nào thì chọn quầy đó một lần, trình duyệt nhớ lại. */
export function useStation() {
  const [id, setId] = useState(() => Number(localStorage.getItem('station')) || 0);
  const [list, setList] = useState<Station[]>([]);
  useEffect(() => {
    api.get<Station[]>('/desk/stations').then((s) => {
      setList(s);
      setId((old) => (s.some((x) => x.id === old) ? old : (s[0]?.id ?? 0)));
    }).catch(() => setList([]));
  }, []);
  useEffect(() => {
    if (id) localStorage.setItem('station', String(id));
  }, [id]);
  const picker = (
    <label className="station">
      Quầy
      <select value={id} onChange={(e) => setId(Number(e.target.value))}>
        {list.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
      </select>
    </label>
  );
  return { stationId: id, picker };
}
```

**Vì sao không dùng WebSocket?** Một quầy chỉ chờ một lệnh, hỏi mỗi giây là đủ nhanh. WebSocket thêm nhiều thứ phải giải thích mà người dùng không thấy khác.

## Bước 6. Màn hình nhân viên

`src/pages/StaffPatients.tsx`:

```tsx
import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api } from '../lib/api';
import { CARD, day } from '../lib/labels';
import { PatientDetail } from '../lib/PatientDetail';
import { onlyInsurance, onlyPhone } from '../lib/fields';
import { photoUrl, toCardPhoto } from '../lib/photo';
import { keepSecret } from '../lib/secrets';

type Row = { code: string; fullName: string; birthDate: string; phone: string; cardCode: string | null; cardStatus: string | null };
type Patient = {
  fullName: string; birthDate: string; gender: string; hometown: string; insuranceNo: string | null;
  phone: string; address: string; bloodType: string; photo: string | null;
  occupation: string; emergencyName: string; emergencyPhone: string;
  insuranceFrom: string | null; insuranceTo: string | null;
};

const EMPTY: Patient = {
  fullName: '', birthDate: '', gender: 'NAM', hometown: '', insuranceNo: '', phone: '', address: '', bloodType: '?', photo: null,
  occupation: '', emergencyName: '', emergencyPhone: '', insuranceFrom: null, insuranceTo: null,
};
const BLOOD = ['?', 'A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];

export function StaffPatients() {
  const [q, setQ] = useState('');
  const [rows, setRows] = useState<Row[]>([]);
  const [editing, setEditing] = useState<{ code: string | null; data: Patient } | null>(null);
  const [viewing, setViewing] = useState<string | null>(null);
  const [message, setMessage] = useState('');

  const load = useCallback(() => {
    api.get<Row[]>('/desk/patients?q=' + encodeURIComponent(q)).then(setRows).catch((e) => setMessage(e.message));
  }, [q]);
  useEffect(() => {
    const t = setTimeout(load, 300); // gõ xong 0,3 giây mới tìm
    return () => clearTimeout(t);
  }, [load]);

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!editing) return;
    try {
      if (editing.code) {
        await api.put('/staff/patients/' + editing.code, editing.data);
        setMessage('Đã lưu. Thẻ sẽ tự cập nhật ở lần bệnh nhân bấm PIN trả tiền.');
      } else {
        const r = await api.post<{ code: string; tempPassword: string }>('/staff/patients', editing.data);
        keepSecret(r.code, r.tempPassword);
        setMessage(`Đã tạo hồ sơ ${r.code}. Đưa mật khẩu tạm cho bệnh nhân.`);
      }
      setEditing(null);
      load();
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  async function edit(code: string) {
    try {
      setEditing({ code, data: await api.get<Patient>('/desk/patients/' + code) });
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  async function lockCard(code: string) {
    if (!window.confirm(`Khóa thẻ của ${code}? Chỉ admin mở lại được.`)) return;
    try {
      await api.post(`/desk/cards/${code}/lock`);
      setMessage('Đã khóa thẻ của ' + code);
      load();
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  async function newPassword(code: string) {
    if (!window.confirm(`Cấp mật khẩu web mới cho ${code}? Mật khẩu cũ sẽ hết tác dụng.`)) return;
    try {
      const r = await api.post<{ tempPassword: string }>(`/staff/patients/${code}/password`);
      keepSecret(code, r.tempPassword);
      setMessage('Đã cấp mật khẩu mới cho ' + code);
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  const d = editing?.data;
  const set = (k: keyof Patient, clean = (s: string) => s) => (e: { target: { value: string } }) =>
    setEditing((x) => x && { ...x, data: { ...x.data, [k]: clean(e.target.value) || (k.startsWith('insurance') ? null : '') } });

  return (
    <section>
      <header className="bar">
        <h1>Hồ sơ bệnh nhân</h1>
        <button onClick={() => setEditing({ code: null, data: EMPTY })}>Thêm hồ sơ</button>
      </header>
      {message && <p className="notice" role="status">{message}</p>}

      {d && (
        <form className="card grid" onSubmit={save}>
          <label>Họ tên<input value={d.fullName} onChange={set('fullName')} required maxLength={64} /></label>
          <label>Ngày sinh<input type="date" value={d.birthDate} onChange={set('birthDate')} required /></label>
          <label>Giới tính
            <select value={d.gender} onChange={set('gender')}>
              <option value="NAM">Nam</option><option value="NU">Nữ</option><option value="KHAC">Khác</option>
            </select>
          </label>
          <label>Quê quán<input value={d.hometown} onChange={set('hometown')} required /></label>
          <label>Nghề nghiệp<input value={d.occupation} onChange={set('occupation')} /></label>
          <label>Mã thẻ BHYT<input value={d.insuranceNo ?? ''} onChange={set('insuranceNo', onlyInsurance)} placeholder="GD4010123456789" /></label>
          <label>BHYT từ ngày<input type="date" value={d.insuranceFrom ?? ''} onChange={set('insuranceFrom')} disabled={!d.insuranceNo} /></label>
          <label>BHYT đến ngày<input type="date" value={d.insuranceTo ?? ''} onChange={set('insuranceTo')} disabled={!d.insuranceNo} /></label>
          <label>Điện thoại<input value={d.phone} onChange={set('phone', onlyPhone)} inputMode="numeric" placeholder="0912345678" pattern="0[0-9]{9}" title="10 số, bắt đầu bằng 0" required /></label>
          <label>Địa chỉ<input value={d.address} onChange={set('address')} /></label>
          <label>Người liên hệ khi cần<input value={d.emergencyName} onChange={set('emergencyName')} /></label>
          <label>Điện thoại người liên hệ<input value={d.emergencyPhone} onChange={set('emergencyPhone', onlyPhone)} inputMode="numeric" pattern="0[0-9]{9}" title="10 số, bắt đầu bằng 0" /></label>
          <label>Nhóm máu
            <select value={d.bloodType} onChange={set('bloodType')}>
              {BLOOD.map((b) => <option key={b} value={b}>{b === '?' ? 'Chưa rõ' : b}</option>)}
            </select>
          </label>
          <label>Ảnh
            <input type="file" accept="image/*" onChange={async (e) => {
              const file = e.target.files?.[0];
              if (!file) return;
              try {
                const photo = await toCardPhoto(file);
                setEditing((x) => x && { ...x, data: { ...x.data, photo } });
              } catch (err) {
                setMessage((err as Error).message);
              }
            }} />
          </label>
          {d.photo && <img className="photo" src={photoUrl(d.photo)} alt="Ảnh bệnh nhân" />}
          <div className="actions">
            <button>Lưu</button>
            <button type="button" className="plain" onClick={() => setEditing(null)}>Bỏ qua</button>
          </div>
        </form>
      )}

      {viewing && <PatientDetail code={viewing} onClose={() => setViewing(null)} />}

      <input className="search" placeholder="Tìm theo mã, tên hoặc số điện thoại" value={q} onChange={(e) => setQ(e.target.value)} />
      <table>
        <thead><tr><th>Mã</th><th>Họ tên</th><th>Ngày sinh</th><th>Điện thoại</th><th>Thẻ</th><th /></tr></thead>
        <tbody>
          {rows.length === 0 && <tr><td colSpan={6}>Không có hồ sơ nào khớp.</td></tr>}
          {rows.map((r) => (
            <tr key={r.code}>
              <td>{r.code}</td><td>{r.fullName}</td><td>{day(r.birthDate)}</td><td>{r.phone}</td>
              <td>{r.cardCode ? `${r.cardCode}, ${CARD[r.cardStatus!]}` : 'Chưa cấp'}</td>
              <td className="row-actions">
                <button onClick={() => setViewing(r.code)}>Chi tiết</button>
                <button className="plain" onClick={() => { setViewing(null); edit(r.code); }}>Sửa</button>
                <button className="plain" onClick={() => newPassword(r.code)}>Mật khẩu mới</button>
                {r.cardStatus === 'ACTIVE' && <button className="plain" onClick={() => lockCard(r.code)}>Khóa thẻ</button>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}
```

`src/pages/StaffDesk.tsx`:

```tsx
import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { InvoiceDetail } from '../lib/InvoiceDetail';
import { day } from '../lib/labels';
import { photoUrl } from '../lib/photo';
import { useStation } from '../lib/StationPicker';

type Invoice = { code: string; total: number; status: 'UNPAID' | 'PROCESSING'; patientCode: string; fullName: string };
type Seen = { code: string; fullName: string; birthDate: string; photo: string | null };

/** Quầy tiếp nhận và thu ngân. Trang này chỉ TẠO lệnh, bệnh nhân bấm PIN ở trạm thẻ. */
export function StaffDesk() {
  const { stationId, picker } = useStation();
  const [command, setCommand] = useState<number | null>(null);
  const [seen, setSeen] = useState<Seen | null>(null);
  const [invoices, setInvoices] = useState<Invoice[]>([]);
  const [detail, setDetail] = useState<string | null>(null);
  const [message, setMessage] = useState('');

  const load = useCallback(() => {
    api.get<Invoice[]>('/staff/invoices').then(setInvoices).catch((e) => setMessage(e.message));
  }, []);
  useEffect(load, [load]);

  async function run(job: () => Promise<string | void>) {
    setMessage('');
    try {
      setMessage((await job()) ?? '');
      load();
      return true;
    } catch (e) {
      setMessage((e as Error).message);
      return false;
    }
  }
  const send = (path: string, body: object) => run(async () => {
    const r = await api.post<{ commandId: number }>('/staff/' + path, { ...body, stationId });
    setCommand(r.commandId);
  });
  const find = async (code: string) => {
    const p = await api.get<Omit<Seen, 'code'>>('/desk/patients/' + code);
    setSeen({ ...p, code });
  };

  async function wallet(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    const action = (e.nativeEvent as SubmitEvent).submitter?.getAttribute('value') ?? 'topup';
    const patientCode = String(f.get('patient')).trim().toUpperCase();
    const sent = action === 'transfer' ? await send('transfer', { code: patientCode })
      : await send(action, { patientCode, amount: Number(f.get('amount')) / 1000 });
    if (sent) form.reset(); // lệnh đã lập thì xóa ô, tránh bấm nạp lần hai
  }

  return (
    <section>
      <header className="bar"><h1>Quầy tiếp nhận và thu ngân</h1>{picker}</header>
      {message && <p className="notice" role="status">{message}</p>}
      <CommandBox id={command} onResend={setCommand} onError={setMessage} onDone={(c) => {
        load();
        if (c.kind === 'CHECK_IN' && c.patientCode) run(() => find(c.patientCode!));
        if (c.kind === 'REFUND') setMessage('Thẻ đã trừ, bây giờ mới đưa tiền mặt cho bệnh nhân.');
      }} />

      <div className="card">
        <h2>Tiếp nhận khám</h2>
        <button onClick={() => send('check-in', { code: '' })}>Đọc thẻ bệnh nhân</button>
        <form className="inline" onSubmit={(e) => {
          e.preventDefault();
          const code = String(new FormData(e.currentTarget).get('code')).trim().toUpperCase();
          run(() => find(code));
        }}>
          <input name="code" placeholder="Quên thẻ: nhập mã BN" required />
          <button className="plain">Tìm</button>
        </form>
        {seen && (
          <form className="person" onSubmit={(e) => {
            e.preventDefault();
            const reason = new FormData(e.currentTarget).get('reason');
            run(async () => {
              await api.post('/staff/visits', { patientCode: seen.code, reason });
              setSeen(null);
              return `Đã đưa ${seen.fullName} vào danh sách chờ khám`;
            });
          }}>
            {seen.photo && <img className="photo" src={photoUrl(seen.photo)} alt="Ảnh để đối chiếu" />}
            <div>
              <b>{seen.fullName}</b> · {seen.code} · {day(seen.birthDate)}
              <input name="reason" placeholder="Lý do khám" required maxLength={200} />
              <button>Đúng người, tiếp nhận</button>
            </div>
          </form>
        )}
      </div>

      <form className="card inline" onSubmit={wallet}>
        <h2>Ví trên thẻ</h2>
        <input name="patient" placeholder="Mã bệnh nhân" required />
        <input name="amount" type="number" min={1000} max={30000000} step={1000} placeholder="Số tiền (đồng)" />
        <button value="topup">Đã nhận tiền mặt, nạp</button>
        <button value="refund" className="plain">Hoàn tiền</button>
        <button value="transfer" className="plain">Chuyển số dư thẻ cũ</button>
      </form>

      <div className="card">
        <h2>Hóa đơn chưa trả</h2>
        <table>
          <thead><tr><th>Mã</th><th>Bệnh nhân</th><th>Số tiền</th><th /></tr></thead>
          <tbody>
            {invoices.length === 0 && <tr><td colSpan={4}>Không có hóa đơn nào chờ trả.</td></tr>}
            {invoices.map((i) => (
              <tr key={i.code}>
                <td>{i.code}</td><td>{i.fullName}</td><td>{money(i.total)}</td>
                <td className="row-actions">
                  <button className="plain" onClick={() => setDetail(i.code)}>Xem từng khoản</button>
                  {i.status === 'PROCESSING' ? 'Đang chờ thẻ xác nhận' : (
                    <>
                      <button onClick={() => send('pay-card', { code: i.code })}>Thu bằng thẻ</button>
                      <button className="plain" onClick={() => {
                        if (window.confirm(`Đã nhận đủ ${money(i.total)} tiền mặt?`)) {
                          run(() => api.post('/staff/pay-cash/' + i.code));
                        }
                      }}>Tiền mặt</button>
                    </>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {detail && <InvoiceDetail code={detail} onClose={() => setDetail(null)} />}
    </section>
  );
}
```

Màn hình này nhắc nhân viên đúng thứ tự tiền mặt: nút nạp ghi "Đã nhận tiền mặt, nạp", còn hoàn tiền thì chỉ khi thẻ đã trừ mới hiện "bây giờ mới đưa tiền mặt".

Lệnh nạp, hoàn hay chuyển số dư bị hỏng hoặc hết hạn thì `CommandBox` hiện nút "Gửi lại, giữ nguyên mã". Tiền mặt đã nhận không phải thu lần nữa.

## Bước 7. Màn hình bác sĩ

`src/pages/Doctor.tsx`:

```tsx
import { useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { age, day } from '../lib/labels';
import { photoUrl } from '../lib/photo';
import { InvoiceLine, InvoiceLines, Visit, VisitHistory } from '../lib/VisitRecord';

type Waiting = { id: number; code: string; fullName: string; reason: string; time: string };
type Profile = { patientCode: string; fullName: string; birthDate: string; bloodType: string; allergies: string; chronic: string; photo: string | null };
type Medicine = { id: number; name: string; unit: string; price: number; allergyGroup: string | null };
type Service = { id: number; name: string; category: string; price: number };
type Catalog = { examFee: number; medicines: Medicine[]; services: Service[] };
type Line = { medicineId: number; quantity: number; dosage: string; overrideReason: string };

const BLOOD = ['?', 'A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];
const NO_DETAIL = { symptoms: '', pulse: '', temperature: '', bloodPressure: '', weight: '', height: '', results: '', advice: '' };
const names = (s: string) => s.split(',').map((x) => x.trim().toLowerCase()).filter(Boolean);
const risky = (m: Medicine | undefined, allergies: string) =>
  !!m?.allergyGroup && names(allergies).includes(m.allergyGroup.toLowerCase());
/** Ô số để trống thì gửi null. Chấp nhận cả 37,5 lẫn 37.5 */
const num = (s: string) => (s.trim() === '' ? null : Number(s.replace(',', '.')));

export function Doctor() {
  const [waiting, setWaiting] = useState<Waiting[]>([]);
  const [catalog, setCatalog] = useState<Catalog>({ examFee: 0, medicines: [], services: [] });
  const [visitId, setVisitId] = useState<number | null>(null);
  const [message, setMessage] = useState('');

  const load = useCallback(() => {
    api.get<Waiting[]>('/doctor/waiting').then(setWaiting).catch((e) => setMessage(e.message));
  }, []);
  useEffect(() => {
    load();
    api.get<Catalog>('/doctor/catalog').then(setCatalog).catch((e) => setMessage(e.message));
  }, [load]);

  if (visitId !== null) {
    return <Exam visitId={visitId} catalog={catalog} onClose={(text) => { setVisitId(null); setMessage(text); load(); }} />;
  }
  return (
    <section>
      <header className="bar"><h1>Danh sách chờ khám</h1><button className="plain" onClick={load}>Tải lại</button></header>
      {message && <p className="notice" role="status">{message}</p>}
      <table>
        <thead><tr><th>Giờ</th><th>Mã</th><th>Họ tên</th><th>Lý do khám</th><th /></tr></thead>
        <tbody>
          {waiting.length === 0 && <tr><td colSpan={5}>Chưa có ai chờ khám.</td></tr>}
          {waiting.map((w) => (
            <tr key={w.id}>
              <td>{w.time}</td><td>{w.code}</td><td>{w.fullName}</td><td>{w.reason}</td>
              <td className="row-actions"><button onClick={() => setVisitId(w.id)}>Khám</button></td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}

function Exam({ visitId, catalog, onClose }: { visitId: number; catalog: Catalog; onClose: (text: string) => void }) {
  const { examFee, medicines, services } = catalog;
  const [profile, setProfile] = useState<Profile | null>(null);
  const [history, setHistory] = useState<Visit[]>([]);
  const [tab, setTab] = useState<'exam' | 'history'>('exam');
  const [detail, setDetail] = useState(NO_DETAIL);
  const [diagnosis, setDiagnosis] = useState('');
  const [followUp, setFollowUp] = useState('');
  const [serviceIds, setServiceIds] = useState<number[]>([]);
  const [lines, setLines] = useState<Line[]>([]);
  const [message, setMessage] = useState('');

  useEffect(() => {
    api.get<Profile>('/doctor/visits/' + visitId).then(setProfile).catch((e) => setMessage(e.message));
    api.get<Visit[]>(`/doctor/visits/${visitId}/history`)
      .then((all) => setHistory(all.filter((v) => v.id !== visitId))).catch((e) => setMessage(e.message));
  }, [visitId]);

  if (!profile) return <section><p>{message || 'Đang mở hồ sơ…'}</p><button className="plain" onClick={() => onClose('')}>Quay lại</button></section>;

  async function finish() {
    if (!profile) return;
    if ([detail.pulse, detail.temperature, detail.weight, detail.height].some((x) => Number.isNaN(num(x)))) {
      setMessage('Mạch, nhiệt độ, cân nặng, chiều cao chỉ ghi số');
      window.scrollTo({ top: 0 });
      return;
    }
    try {
      const r = await api.post<{ invoiceCode: string }>(`/doctor/visits/${visitId}/finish`, {
        diagnosis, drugs: lines, allergies: profile.allergies, chronic: profile.chronic, bloodType: profile.bloodType,
        serviceIds, followUp: followUp || null,
        detail: { ...detail, pulse: num(detail.pulse), temperature: num(detail.temperature), weight: num(detail.weight), height: num(detail.height) },
      });
      onClose(`Đã khám xong ${profile.fullName}, hóa đơn ${r.invoiceCode} chuyển sang quầy thu ngân.`);
    } catch (e) {
      setMessage((e as Error).message); // gồm cả cảnh báo dị ứng từ máy chủ
      window.scrollTo({ top: 0 });
    }
  }

  const set = (k: keyof typeof NO_DETAIL) => (e: { target: { value: string } }) => setDetail({ ...detail, [k]: e.target.value });
  const edit = (k: keyof Profile) => (e: { target: { value: string } }) => setProfile({ ...profile, [k]: e.target.value });
  const change = (i: number, part: Partial<Line>) => setLines(lines.map((l, k) => (k === i ? { ...l, ...part } : l)));

  // Nhóm có trong danh mục thuốc, bấm để thêm cho đúng tên. Gõ sai tên nhóm thì cảnh báo không chạy
  const groups = [...new Set(medicines.map((m) => m.allergyGroup).filter((g): g is string => !!g))];
  const bill: InvoiceLine[] = [
    { name: 'Tiền khám', quantity: 1, price: examFee },
    ...services.filter((s) => serviceIds.includes(s.id)).map((s) => ({ name: s.name, quantity: 1, price: s.price })),
    ...lines.map((l) => {
      const m = medicines.find((x) => x.id === l.medicineId)!;
      return { name: m.name, quantity: l.quantity, price: m.price };
    }),
  ];

  return (
    <section>
      <header className="bar">
        <h1>{profile.fullName}</h1>
        <button className="plain" onClick={() => onClose('')}>Quay lại danh sách</button>
      </header>
      {message && <p className="notice" role="status">{message}</p>}
      <div className="card person">
        {profile.photo && <img className="photo" src={photoUrl(profile.photo)} alt="" />}
        <div>
          <p>{profile.patientCode} · {day(profile.birthDate)} ({age(profile.birthDate)} tuổi) · đã khám {history.length} lần</p>
          <p>Dị ứng: <b className={profile.allergies ? 'error' : ''}>{profile.allergies || 'chưa ghi nhận'}</b></p>
          <p>Bệnh nền: {profile.chronic || 'chưa ghi nhận'}</p>
        </div>
      </div>

      <div className="tabs">
        <button className={tab === 'exam' ? '' : 'plain'} onClick={() => setTab('exam')}>Khám lần này</button>
        <button className={tab === 'history' ? '' : 'plain'} onClick={() => setTab('history')}>Bệnh án cũ ({history.length})</button>
      </div>

      {tab === 'history' && <div className="card"><VisitHistory visits={history} /></div>}

      {tab === 'exam' && (
        <>
          <div className="card">
            <h2>Thông tin y tế</h2>
            <div className="grid">
              <label>Nhóm máu
                <select value={profile.bloodType} onChange={edit('bloodType')}>
                  {BLOOD.map((b) => <option key={b} value={b}>{b === '?' ? 'Chưa rõ' : b}</option>)}
                </select>
              </label>
              <label>Dị ứng, cách nhau bằng dấu phẩy<input value={profile.allergies} onChange={edit('allergies')} /></label>
              <label>Bệnh nền<input value={profile.chronic} onChange={edit('chronic')} /></label>
            </div>
            <div className="inline">
              Thêm nhanh dị ứng:
              {groups.map((g) => (
                <button key={g} type="button" className="plain" disabled={names(profile.allergies).includes(g.toLowerCase())}
                  onClick={() => setProfile({ ...profile, allergies: profile.allergies ? `${profile.allergies}, ${g}` : g })}>{g}</button>
              ))}
            </div>
          </div>

          <div className="card">
            <h2>Khám lâm sàng</h2>
            <label>Triệu chứng<textarea value={detail.symptoms} onChange={set('symptoms')} /></label>
            <div className="grid small">
              <label>Mạch (lần/phút)<input inputMode="numeric" value={detail.pulse} onChange={set('pulse')} placeholder="78" /></label>
              <label>Nhiệt độ (°C)<input inputMode="decimal" value={detail.temperature} onChange={set('temperature')} placeholder="37,5" /></label>
              <label>Huyết áp<input value={detail.bloodPressure} onChange={set('bloodPressure')} placeholder="120/80" /></label>
              <label>Cân nặng (kg)<input inputMode="decimal" value={detail.weight} onChange={set('weight')} placeholder="55" /></label>
              <label>Chiều cao (cm)<input inputMode="decimal" value={detail.height} onChange={set('height')} placeholder="160" /></label>
            </div>
          </div>

          <div className="card">
            <h2>Xét nghiệm, chụp chiếu</h2>
            <div className="checks">
              {services.map((s) => (
                <label key={s.id}>
                  <input type="checkbox" checked={serviceIds.includes(s.id)}
                    onChange={() => setServiceIds(serviceIds.includes(s.id) ? serviceIds.filter((x) => x !== s.id) : [...serviceIds, s.id])} />
                  {s.name}, {money(s.price)}
                </label>
              ))}
            </div>
            <label>Kết quả<textarea value={detail.results} onChange={set('results')} /></label>
          </div>

          <div className="card">
            <h2>Chẩn đoán và điều trị</h2>
            <label>Chẩn đoán<textarea value={diagnosis} onChange={(e) => setDiagnosis(e.target.value)} /></label>
            <h3>Đơn thuốc</h3>
            {lines.map((l, i) => {
              const m = medicines.find((x) => x.id === l.medicineId);
              return (
                <div className="line" key={i}>
                  <select aria-label="Thuốc" value={l.medicineId} onChange={(e) => change(i, { medicineId: Number(e.target.value) })}>
                    {medicines.map((x) => <option key={x.id} value={x.id}>{x.name} ({money(x.price)}/{x.unit})</option>)}
                  </select>
                  <input aria-label="Số lượng" type="number" min={1} max={500} value={l.quantity} onChange={(e) => change(i, { quantity: Number(e.target.value) })} />
                  <input placeholder="Cách dùng" value={l.dosage} onChange={(e) => change(i, { dosage: e.target.value })} />
                  <button type="button" className="plain" onClick={() => setLines(lines.filter((_, k) => k !== i))}>Xóa</button>
                  {risky(m, profile.allergies) && (
                    <p className="error" role="alert">
                      Bệnh nhân dị ứng nhóm {m!.allergyGroup}.
                      <input placeholder="Lý do vẫn kê" value={l.overrideReason} onChange={(e) => change(i, { overrideReason: e.target.value })} />
                    </p>
                  )}
                </div>
              );
            })}
            <button type="button" className="plain" disabled={medicines.length === 0}
              onClick={() => setLines([...lines, { medicineId: medicines[0].id, quantity: 1, dosage: '', overrideReason: '' }])}>Thêm thuốc</button>
            <label>Lời dặn<textarea value={detail.advice} onChange={set('advice')} /></label>
            <label>Ngày tái khám, không hẹn thì để trống<input type="date" value={followUp} onChange={(e) => setFollowUp(e.target.value)} /></label>
          </div>

          <div className="card">
            <h2>Tạm tính</h2>
            <InvoiceLines lines={bill} />
            <div className="actions"><button onClick={finish}>Hoàn tất khám, lập hóa đơn</button></div>
          </div>
        </>
      )}
    </section>
  );
}
```

Cảnh báo dị ứng hiện ngay khi chọn thuốc để tiện tay. Máy chủ kiểm lại lần nữa khi bấm hoàn tất, và đó mới là lớp chặn thật.

## Bước 8. Màn hình admin và bệnh nhân

`src/pages/Admin.tsx`:

```tsx
import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { onlyPhone } from '../lib/fields';
import { CARD, day, ROLE } from '../lib/labels';
import { keepSecret } from '../lib/secrets';
import { useStation } from '../lib/StationPicker';

type Pending = { code: string; fullName: string; birthDate: string };
type Card = { code: string; status: string; date: string; patientCode: string; fullName: string; replaces: string | null; fingerprint: string | null; balance: number };
type Log = { id: number; time: string; actor: string; action: string; target: string | null; detail: string | null };
type Account = { username: string; fullName: string; role: string; department: string; phone: string; active: boolean; firstLogin: boolean };
const SHOW = 8; // danh sách chờ chỉ hiện vài người đầu, còn lại thì tìm

export function AdminCards() {
  const { stationId, picker } = useStation();
  const [pending, setPending] = useState<Pending[]>([]);
  const [cards, setCards] = useState<Card[]>([]);
  const [q, setQ] = useState('');
  const [code, setCode] = useState('');
  const [command, setCommand] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const load = useCallback(() => {
    api.get<Pending[]>('/admin/pending-cards').then(setPending).catch((e) => setMessage(e.message));
    api.get<Card[]>('/admin/cards?q=' + encodeURIComponent(q)).then(setCards).catch((e) => setMessage(e.message));
  }, [q]);
  useEffect(() => {
    const t = setTimeout(load, 300);
    return () => clearTimeout(t);
  }, [load]);
  const match = pending.filter((p) => `${p.code} ${p.fullName}`.toLowerCase().includes(q.trim().toLowerCase()));

  async function act(path: string, patientCode: string, reason?: string) {
    setMessage('');
    try {
      const r = await api.post<{ commandId: number } | undefined>('/admin/cards/' + path, { patientCode, stationId, reason });
      if (r) setCommand(r.commandId);
      else {
        setMessage('Đã mở khóa thẻ');
        load();
      }
    } catch (e) {
      setMessage((e as Error).message);
    }
  }

  function existing(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const action = (e.nativeEvent as SubmitEvent).submitter?.getAttribute('value');
    if (action === 'lock') {
      api.post(`/desk/cards/${code}/lock`).then(() => { setMessage('Đã khóa thẻ của ' + code); load(); })
        .catch((err) => setMessage(err.message));
    } else if (action === 'unlock') act(`${code}/unlock`, code);
    else act(action!, code, String(f.get('reason')));
  }

  return (
    <section>
      <header className="bar"><h1>Quản lý thẻ</h1>{picker}</header>
      {message && <p className="notice" role="status">{message}</p>}
      <CommandBox id={command} onDone={load} />
      <input className="search" placeholder="Tìm theo mã hoặc tên bệnh nhân, mã thẻ" value={q} onChange={(e) => setQ(e.target.value)} />
      <div className="card">
        <h2>Chờ cấp thẻ ({match.length})</h2>
        <table>
          <tbody>
            {match.length === 0 && <tr><td>Không có hồ sơ nào chờ cấp thẻ.</td></tr>}
            {match.slice(0, SHOW).map((p) => (
              <tr key={p.code}>
                <td>{p.code}</td><td>{p.fullName}</td><td>{day(p.birthDate)}</td>
                <td className="row-actions"><button onClick={() => act('issue', p.code)}>Cấp thẻ</button></td>
              </tr>
            ))}
          </tbody>
        </table>
        {match.length > SHOW && <p>Còn {match.length - SHOW} người nữa, gõ tên ở ô tìm kiếm.</p>}
      </div>
      <div className="card">
        <h2>Thẻ đã cấp</h2>
        <table>
          <thead><tr><th>Mã thẻ</th><th>Bệnh nhân</th><th>Ngày cấp</th><th>Khóa công khai</th><th>Trạng thái</th><th className="num">Số dư</th><th /></tr></thead>
          <tbody>
            {cards.length === 0 && <tr><td colSpan={7}>Chưa có thẻ nào khớp.</td></tr>}
            {cards.map((c) => (
              <tr key={c.code}>
                <td>{c.code}{c.replaces && <><br /><small>thay {c.replaces}</small></>}</td>
                <td>{c.fullName}<br /><small>{c.patientCode}</small></td><td>{c.date}</td>
                <td><code>{c.fingerprint ? c.fingerprint + '…' : ''}</code></td><td>{CARD[c.status]}</td><td className="num">{money(c.balance)}</td>
                <td className="row-actions">
                  {(c.status === 'ACTIVE' || c.status === 'LOCKED') && <button className="plain" onClick={() => setCode(c.patientCode)}>Chọn</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <form className="card inline" onSubmit={existing}>
        <h2>Xử lý thẻ đã cấp</h2>
        <ul className="hint">
          <li><b>Sai PIN 3 lần:</b> thẻ tự khóa trong chip, web không thấy. Bấm <b>Đặt lại PIN</b>, rồi bệnh nhân xác nhận ở trạm và đặt PIN mới.</li>
          <li><b>Báo mất hoặc nhân viên khóa:</b> bấm <b>Mở khóa</b> khi tìm lại được thẻ, hoặc <b>Cấp lại thẻ</b> nếu mất hẳn.</li>
        </ul>
        <input name="code" placeholder="Mã bệnh nhân hoặc mã thẻ" value={code} onChange={(e) => setCode(e.target.value.trim().toUpperCase())} required />
        <input name="reason" placeholder="Lý do (bắt buộc khi cấp lại, đặt lại PIN)" />
        <button value="reset-pin">Đặt lại PIN</button>
        <button value="issue">Cấp lại thẻ</button>
        <button value="lock" className="plain">Khóa</button>
        <button value="unlock" className="plain">Mở khóa</button>
      </form>
    </section>
  );
}

export function AdminSystem() {
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [logs, setLogs] = useState<Log[]>([]);
  const [message, setMessage] = useState('');
  const load = useCallback(() => {
    Promise.all([api.get<Account[]>('/admin/accounts'), api.get<Log[]>('/admin/audit')])
      .then(([a, l]) => { setAccounts(a); setLogs(l); }).catch((e) => setMessage(e.message));
  }, []);
  useEffect(load, [load]);

  async function create(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const f = new FormData(form);
    try {
      const r = await api.post<{ tempPassword: string }>('/admin/accounts', Object.fromEntries(f));
      keepSecret(String(f.get('username')), r.tempPassword);
      setMessage('Đã tạo tài khoản ' + f.get('username'));
      form.reset();
      load();
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  async function reset(username: string) {
    if (!window.confirm(`Cấp mật khẩu mới cho ${username}?`)) return;
    try {
      const r = await api.post<{ tempPassword: string }>(`/admin/accounts/${username}/password`);
      keepSecret(username, r.tempPassword);
      setMessage('Đã cấp mật khẩu mới cho ' + username);
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  async function setActive(a: Account) {
    if (!window.confirm(`${a.active ? 'Khóa' : 'Mở'} tài khoản ${a.username}?`)) return;
    try {
      await api.post(`/admin/accounts/${a.username}/active/${!a.active}`);
      setMessage(`Đã ${a.active ? 'khóa' : 'mở'} tài khoản ${a.username}`);
      load();
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  async function more() {
    try {
      const older = await api.get<Log[]>('/admin/audit?before=' + logs[logs.length - 1].id);
      setLogs([...logs, ...older]);
      if (older.length === 0) setMessage('Đã hết nhật ký');
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  return (
    <section>
      <h1>Tài khoản và nhật ký</h1>
      {message && <p className="notice" role="status">{message}</p>}
      <form className="card inline" onSubmit={create}>
        <input name="username" placeholder="Tên đăng nhập" required />
        <input name="fullName" placeholder="Họ tên" required />
        <select name="role"><option value="STAFF">Nhân viên y tế</option><option value="DOCTOR">Bác sĩ</option><option value="ADMIN">Admin</option></select>
        <input name="department" placeholder="Khoa" maxLength={48} />
        <input name="phone" placeholder="Điện thoại" inputMode="numeric" onChange={(e) => { e.target.value = onlyPhone(e.target.value); }} />
        <button>Tạo tài khoản</button>
      </form>
      <table>
        <thead><tr><th>Tên đăng nhập</th><th>Họ tên</th><th>Vai trò</th><th>Khoa</th><th>Điện thoại</th><th>Trạng thái</th><th /></tr></thead>
        <tbody>
          {accounts.map((a) => (
            <tr key={a.username}>
              <td>{a.username}</td><td>{a.fullName}</td><td>{ROLE[a.role]}</td><td>{a.department}</td><td>{a.phone}</td>
              <td>{!a.active ? 'Đã khóa' : a.firstLogin ? 'Chưa đăng nhập lần đầu' : 'Hoạt động'}</td>
              <td className="row-actions">
                <button className="plain" onClick={() => reset(a.username)}>Mật khẩu mới</button>
                <button className="plain" onClick={() => setActive(a)}>{a.active ? 'Khóa' : 'Mở khóa'}</button>
              </td>
            </tr>
          ))}
        </tbody>
      </table>
      <h2>Nhật ký</h2>
      <table>
        <thead><tr><th>Lúc</th><th>Ai</th><th>Việc</th><th>Đối tượng</th><th>Chi tiết</th></tr></thead>
        <tbody>{logs.map((l) => <tr key={l.id}><td>{l.time}</td><td>{l.actor}</td><td>{l.action}</td><td>{l.target}</td><td>{l.detail}</td></tr>)}</tbody>
      </table>
      {logs.length >= 100 && <button className="plain" onClick={more}>Xem cũ hơn</button>}
    </section>
  );
}
```

`src/pages/Patient.tsx`:

```tsx
import { useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { CardRequests } from '../lib/CardRequests';
import { age, day, TX } from '../lib/labels';
import { photoUrl } from '../lib/photo';
import { Stat } from '../lib/Stats';
import { Visit, VisitHistory } from '../lib/VisitRecord';

type Profile = { patientCode: string; fullName: string; birthDate: string; hometown: string; insuranceNo: string | null; bloodType: string; allergies: string; chronic: string; phone: string; address: string; photo: string | null };
type Wallet = { cardCode: string; cardStatus: string; balance: number; transactions: { code: string; type: string; amount: number; balance: number; time: string }[] };

/** Bệnh nhân xem hồ sơ, và xác nhận bằng PIN ngay trên điện thoại khi thẻ đang ở đầu đọc của quầy. */
export function Patient() {
  const [profile, setProfile] = useState<Profile | null>(null);
  const [visits, setVisits] = useState<Visit[]>([]);
  const [wallet, setWallet] = useState<Wallet | null>(null);
  const [tab, setTab] = useState<'visits' | 'wallet'>('visits');
  const [message, setMessage] = useState('');

  const load = useCallback(() => {
    api.get<Profile>('/me/profile').then(setProfile).catch((e) => setMessage(e.message));
    api.get<Visit[]>('/me/visits').then(setVisits).catch((e) => setMessage(e.message));
    api.get<Wallet>('/me/wallet').then(setWallet).catch(() => setWallet(null)); // chưa được cấp thẻ
  }, []);
  useEffect(load, [load]);

  async function lock() {
    if (!window.confirm('Khóa thẻ ngay? Muốn mở lại phải tới bệnh viện.')) return;
    try {
      await api.post('/me/card/lock');
      load();
    } catch (e) {
      setMessage((e as Error).message);
    }
  }

  if (!profile) return <p>{message || 'Đang tải…'}</p>;
  const paid = visits.filter((v) => v.invoiceStatus === 'PAID').reduce((s, v) => s + v.total!, 0);
  const debt = visits.filter((v) => v.invoiceCode && v.invoiceStatus !== 'PAID').reduce((s, v) => s + v.total!, 0);
  const today = new Date().toLocaleDateString('sv-SE');
  const next = visits.map((v) => v.followUp).filter((f): f is string => !!f && f >= today).sort()[0];
  const facts: [string, string][] = [
    ['Mã bệnh nhân', profile.patientCode], ['Ngày sinh', `${day(profile.birthDate)} (${age(profile.birthDate)} tuổi)`],
    ['Quê quán', profile.hometown], ['Điện thoại', profile.phone], ['Địa chỉ', profile.address],
    ['Mã thẻ BHYT', profile.insuranceNo ?? ''], ['Nhóm máu', profile.bloodType === '?' ? '' : profile.bloodType],
    ['Dị ứng', profile.allergies], ['Bệnh nền', profile.chronic],
  ];

  return (
    <section>
      {message && <p className="notice" role="status">{message}</p>}
      <h1>{profile.fullName}</h1>
      <CardRequests hasCard={wallet?.cardStatus === 'ACTIVE'} onDone={load} />
      <div className="stats">
        <Stat label="Số dư thẻ" value={wallet ? money(wallet.balance) : 'Chưa có thẻ'} />
        <Stat label="Số lần khám" value={visits.length} />
        <Stat label="Tổng đã trả" value={money(paid)} />
        <Stat label="Còn phải trả" value={money(debt)} />
        <Stat label="Tái khám tới" value={next ? day(next) : 'Không hẹn'} />
      </div>
      <div className="card person">
        {profile.photo && <img className="photo" src={photoUrl(profile.photo)} alt="" />}
        <dl className="facts">{facts.map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v || 'Chưa ghi'}</dd></div>)}</dl>
      </div>
      <div className="tabs">
        <button className={tab === 'visits' ? '' : 'plain'} onClick={() => setTab('visits')}>Lịch sử khám</button>
        <button className={tab === 'wallet' ? '' : 'plain'} onClick={() => setTab('wallet')}>Thẻ và giao dịch</button>
      </div>
      {tab === 'visits' && <div className="card"><VisitHistory visits={visits} /></div>}
      {tab === 'wallet' && (
        <div className="card">
          {!wallet ? <p>Bạn chưa được cấp thẻ, hoặc thẻ cũ đã hủy. Hãy hỏi quầy tiếp nhận.</p> : (
            <>
              <header className="bar">
                <h2>Thẻ {wallet.cardCode}</h2>
                {wallet.cardStatus === 'ACTIVE' ? <button className="danger" onClick={lock}>Báo mất, khóa thẻ</button> : <b>Thẻ đang khóa</b>}
              </header>
              <table>
                <thead><tr><th>Lúc</th><th>Loại</th><th>Mã</th><th className="num">Số tiền</th><th className="num">Số dư sau</th></tr></thead>
                <tbody>
                  {wallet.transactions.length === 0 && <tr><td colSpan={5}>Chưa có giao dịch nào.</td></tr>}
                  {wallet.transactions.map((t) => (
                    <tr key={t.code}><td>{t.time}</td><td>{TX[t.type]}</td><td>{t.code}</td><td className="num">{money(t.amount)}</td><td className="num">{money(t.balance)}</td></tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </div>
      )}
    </section>
  );
}
```

Mật khẩu web chỉ để xem. Muốn dùng tiền vẫn phải có **thẻ đặt trên đầu đọc** và **PIN**, nhưng PIN được gõ trên điện thoại
của bệnh nhân rồi mã hóa ngay trong trình duyệt (`09-PIN-TREN-WEB.md`).

`src/lib/cardPin.ts`: đóng khối 41 byte và mã hóa. **Không sửa khuôn byte**, applet đọc đúng từng byte này.

```ts
/**
 * Mã hóa PIN ngay trong trình duyệt bằng khóa công khai riêng của thẻ.
 * Máy chủ và máy trạm chỉ chuyển bản mã, chỉ con chip giải được.
 * Khối 41 byte phải giống hệt PinBlock.encode bên Java:
 * "PN" | số ngẫu nhiên 16 | việc 1 | PIN 6 | PIN mới 6 | số tiền 2 | mã lệnh 8
 */
export const UNLOCK = 1;
export const CHANGE = 2;

const fromBase64 = (s: string) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));
const toBase64 = (b: Uint8Array) => btoa(String.fromCharCode(...b));

function base64url(bytes: Uint8Array) {
  let i = 0;
  while (i < bytes.length - 1 && bytes[i] === 0) i++; // JWK không để số 0 ở đầu
  return toBase64(bytes.subarray(i)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function ascii(text: string, length: number) {
  const out = new Uint8Array(length);
  for (let i = 0; i < Math.min(text.length, length); i++) out[i] = text.charCodeAt(i);
  return out;
}

export function block(nonce: Uint8Array, op: number, pin: string, newPin: string | null, amount: number, code: string | null) {
  if (nonce.length !== 16) throw new Error('Yêu cầu bị hỏng, hãy để quầy gửi lại');
  const b = new Uint8Array(41);
  b.set([0x50, 0x4e], 0);
  b.set(nonce, 2);
  b[18] = op;
  b.set(ascii(pin, 6), 19);
  if (newPin) b.set(ascii(newPin, 6), 25);
  b[31] = (amount >> 8) & 0xff;
  b[32] = amount & 0xff;
  if (code) b.set(ascii(code, 8), 33);
  return b;
}

/** pinKey, nonce: base64 máy chủ gửi. Trả bản mã base64 256 byte. */
export async function seal(pinKey: string, nonce: string, op: number, pin: string, newPin: string | null,
                           amount: number, code: string | null) {
  if (!window.crypto?.subtle) {
    throw new Error('Trình duyệt chỉ cho mã hóa khi mở trang bằng localhost hoặc HTTPS');
  }
  const key = await crypto.subtle.importKey('jwk',
    { kty: 'RSA', n: base64url(fromBase64(pinKey)), e: 'AQAB', alg: 'RSA-OAEP-256', ext: true },
    { name: 'RSA-OAEP', hash: 'SHA-256' }, false, ['encrypt']);
  const data = block(fromBase64(nonce), op, pin, newPin, amount, amount === 0 ? null : code);
  const cipher = new Uint8Array(await crypto.subtle.encrypt({ name: 'RSA-OAEP' }, key, data));
  data.fill(0);
  return toBase64(cipher);
}

/** Giống luật trong chip: toàn một số, hoặc dãy tăng/giảm đều 1. */
export function weakPin(p: string) {
  const step = p.charCodeAt(1) - p.charCodeAt(0);
  if (Math.abs(step) > 1) return false;
  for (let i = 2; i < p.length; i++) if (p.charCodeAt(i) - p.charCodeAt(i - 1) !== step) return false;
  return true;
}

export const onlyPin = (s: string) => s.replace(/\D/g, '').slice(0, 6);
```

`src/lib/CardRequests.tsx`: khung yêu cầu và hai nút Đọc hồ sơ trong thẻ, Đổi PIN.

```tsx
import { FormEvent, useCallback, useEffect, useRef, useState } from 'react';
import { api, money } from './api';
import { CHANGE, onlyPin, seal, UNLOCK, weakPin } from './cardPin';
import { PasswordInput } from './fields';
import { day } from './labels';
import { Modal } from './Modal';
import { photoUrl } from './photo';

type Line = { name: string; quantity: number; price: number };
type Request = {
  id: number; kind: string; amount: number; code: string | null; note: string | null; station: string;
  cardCode: string; nonce: string; pinKey: string; seconds: number; lines?: Line[];
};
type Station = { id: number; name: string };
type CardView = {
  patientCode: string; fullName: string; birthDate: string; hometown: string; insuranceNo: string | null;
  bloodType: string; phone: string; address: string; allergies: string; chronic: string; photo: string | null; balance: number;
};
type Status = { id: number; kind: string; status: string; note: string | null; pinState: string | null; card?: CardView };

const WHAT: Record<string, string> = {
  TOPUP: 'Nạp tiền vào thẻ', PAY: 'Thanh toán hóa đơn', REFUND: 'Hoàn tiền vào thẻ', TRANSFER: 'Chuyển số dư từ thẻ cũ',
  VIEW: 'Đọc hồ sơ trong thẻ', CHANGE_PIN: 'Đổi PIN',
};

/**
 * Bệnh nhân xác nhận bằng PIN trên điện thoại khi thẻ đang ở đầu đọc của quầy.
 * PIN được mã hóa ngay tại đây bằng khóa của thẻ, máy chủ không đọc được.
 */
export function CardRequests({ hasCard, onDone }: { hasCard: boolean; onDone: () => void }) {
  const [list, setList] = useState<Request[]>([]);
  const [stations, setStations] = useState<Station[]>([]);
  const [station, setStation] = useState(0);
  const [mine, setMine] = useState<number | null>(null);
  const [status, setStatus] = useState<Status | null>(null);
  const [card, setCard] = useState<CardView | null>(null);
  const [message, setMessage] = useState('');
  const open = useRef(new Set<number>());

  const poll = useCallback(() => {
    api.get<Request[]>('/me/requests').then((r) => {
      setList(r);
      // Một yêu cầu tiền vừa biến mất là quầy đã làm xong: tải lại số dư, hóa đơn
      const gone = [...open.current].filter((id) => !r.some((x) => x.id === id));
      open.current = new Set(r.filter((x) => x.kind !== 'VIEW' && x.kind !== 'CHANGE_PIN').map((x) => x.id));
      if (gone.length) window.setTimeout(onDone, 1500);
    }).catch(() => undefined);
  }, [onDone]);

  useEffect(() => {
    poll();
    const t = window.setInterval(poll, 2000);
    return () => window.clearInterval(t);
  }, [poll]);

  useEffect(() => {
    if (!hasCard) return;
    api.get<Station[]>('/me/stations').then((s) => {
      setStations(s);
      setStation((old) => old || s[0]?.id || 0);
    }).catch(() => setStations([]));
  }, [hasCard]);

  // Theo dõi việc bệnh nhân tự bấm cho tới khi quầy làm xong
  useEffect(() => {
    if (mine === null) return;
    const t = window.setInterval(async () => {
      try {
        const s = await api.get<Status>(`/me/card/requests/${mine}`);
        setStatus(s);
        if (s.card) setCard(s.card);
        if (s.status !== 'PENDING' && s.status !== 'CLAIMED') {
          setMine(null);
          onDone();
        }
      } catch (e) {
        setMessage((e as Error).message);
        setMine(null);
      }
    }, 1500);
    return () => window.clearInterval(t);
  }, [mine, onDone]);

  async function start(kind: 'VIEW' | 'CHANGE_PIN') {
    setMessage('');
    setStatus(null);
    try {
      const r = await api.post<{ id: number }>('/me/card/requests', { kind, stationId: station });
      setMine(r.id);
    } catch (e) {
      setMessage((e as Error).message);
    }
  }

  const stationName = stations.find((s) => s.id === station)?.name ?? 'quầy';
  return (
    <>
      {list.map((r) => <RequestCard key={r.id + r.nonce} request={r} onAnswered={poll} />)}
      {hasCard && (
        <div className="card self">
          <h2>Dùng thẻ bằng điện thoại</h2>
          <p>Chọn quầy, bấm việc cần làm rồi đặt thẻ lên đầu đọc. Khi quầy nhận thẻ, ô nhập PIN sẽ hiện ngay tại đây.</p>
          <div className="row">
            <label>Quầy
              <select value={station} onChange={(e) => setStation(Number(e.target.value))}>
                {stations.map((s) => <option key={s.id} value={s.id}>{s.name}</option>)}
              </select>
            </label>
            <button type="button" disabled={!station || mine !== null} onClick={() => start('VIEW')}>Đọc hồ sơ trong thẻ</button>
            <button type="button" className="plain" disabled={!station || mine !== null} onClick={() => start('CHANGE_PIN')}>Đổi PIN</button>
          </div>
          {mine !== null && list.length === 0 && <p className="notice" role="status">Hãy đặt thẻ lên đầu đọc ở {stationName}…</p>}
          {status && mine === null && <Outcome status={status} />}
          {message && <p className="error" role="alert">{message}</p>}
        </div>
      )}
      {card && <CardModal card={card} onClose={() => setCard(null)} />}
    </>
  );
}

function Outcome({ status }: { status: Status }) {
  if (status.status === 'DONE') {
    return <p className="ok" role="status">{status.kind === 'CHANGE_PIN' ? 'Đã đổi PIN trong thẻ. Lần sau dùng PIN mới.' : 'Đã đọc xong thẻ.'}</p>;
  }
  if (status.status === 'EXPIRED') return <p className="error" role="alert">Quá thời gian chờ, hãy bấm lại.</p>;
  return <p className="error" role="alert">Không làm được: {status.note ?? 'quầy đã hủy'}</p>;
}

function RequestCard({ request: r, onAnswered }: { request: Request; onAnswered: () => void }) {
  const change = r.kind === 'CHANGE_PIN';
  const [pin, setPin] = useState('');
  const [next, setNext] = useState('');
  const [again, setAgain] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [left, setLeft] = useState(r.seconds);

  useEffect(() => {
    const t = window.setInterval(() => setLeft((s) => Math.max(0, s - 1)), 1000);
    return () => window.clearInterval(t);
  }, []);

  let problem = '';
  if (change && next.length === 6) {
    if (weakPin(next)) problem = 'PIN mới quá dễ đoán, hãy chọn PIN khác';
    else if (next === pin) problem = 'PIN mới phải khác PIN hiện tại';
    else if (next === '123456') problem = 'Không dùng lại PIN mặc định';
    else if (again.length === 6 && again !== next) problem = 'Hai lần nhập PIN mới không giống nhau';
  }
  const ready = pin.length === 6 && (!change || (next.length === 6 && again === next && !problem));

  async function submit(e: FormEvent) {
    e.preventDefault();
    if (!ready) return;
    setBusy(true);
    setError('');
    try {
      const cipher = await seal(r.pinKey, r.nonce, change ? CHANGE : UNLOCK, pin, change ? next : null, r.amount, r.code);
      await api.post(`/me/requests/${r.id}/pin`, { cipher });
      setPin('');
      setNext('');
      setAgain('');
      onAnswered();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function reject() {
    if (!window.confirm('Từ chối yêu cầu này? Quầy sẽ không làm tiếp.')) return;
    try {
      await api.post(`/me/requests/${r.id}/reject`);
      onAnswered();
    } catch (err) {
      setError((err as Error).message);
    }
  }

  return (
    <form className="card request" onSubmit={submit} aria-label="Yêu cầu xác nhận">
      <header className="bar">
        <h2>{WHAT[r.kind] ?? r.kind}</h2>
        <span className="muted">{r.station} · thẻ {r.cardCode} · còn {left}s</span>
      </header>
      {r.amount > 0 && <p className="amount">{money(r.amount)} <span className="muted">{r.code}</span></p>}
      {r.lines && r.lines.length > 0 && (
        <table>
          <thead><tr><th>Dịch vụ, thuốc</th><th className="num">SL</th><th className="num">Thành tiền</th></tr></thead>
          <tbody>{r.lines.map((l, i) => <tr key={i}><td>{l.name}</td><td className="num">{l.quantity}</td><td className="num">{money(l.price * l.quantity)}</td></tr>)}</tbody>
        </table>
      )}
      {r.note && <p className="error" role="alert">{r.note}</p>}
      <p className="muted">Kiểm tra đúng quầy{r.amount > 0 ? ', đúng số tiền' : ''} rồi mới nhập PIN. Không phải bạn yêu cầu thì bấm Từ chối.</p>
      <label>{change ? 'PIN hiện tại' : 'PIN của thẻ'}
        <PasswordInput inputMode="numeric" autoComplete="off" value={pin} onChange={(e) => setPin(onlyPin(e.target.value))} autoFocus />
      </label>
      {change && (
        <>
          <label>PIN mới (6 số, không dùng số dễ đoán như 111111, 234567)
            <PasswordInput inputMode="numeric" autoComplete="off" value={next} onChange={(e) => setNext(onlyPin(e.target.value))} />
          </label>
          <label>Nhập lại PIN mới
            <PasswordInput inputMode="numeric" autoComplete="off" value={again} onChange={(e) => setAgain(onlyPin(e.target.value))} />
          </label>
        </>
      )}
      {problem && <p className="error" role="alert">{problem}</p>}
      {error && <p className="error" role="alert">{error}</p>}
      <div className="row">
        <button type="submit" disabled={!ready || busy || left === 0}>{busy ? 'Đang gửi…' : 'Xác nhận'}</button>
        <button type="button" className="plain" onClick={reject} disabled={busy}>Từ chối</button>
      </div>
    </form>
  );
}

function CardModal({ card, onClose }: { card: CardView; onClose: () => void }) {
  const facts: [string, string][] = [
    ['Mã bệnh nhân', card.patientCode], ['Ngày sinh', day(card.birthDate)], ['Quê quán', card.hometown],
    ['Mã thẻ BHYT', card.insuranceNo ?? ''], ['Nhóm máu', card.bloodType === '?' ? '' : card.bloodType],
    ['Điện thoại', card.phone], ['Địa chỉ', card.address], ['Dị ứng', card.allergies], ['Bệnh nền', card.chronic],
    ['Số dư trong chip', money(card.balance)],
  ];
  return (
    <Modal title={`Hồ sơ trong thẻ: ${card.fullName}`} onClose={onClose}>
      <p className="muted">Đọc trực tiếp từ con chip vừa rồi, không lấy từ máy chủ. Đóng cửa sổ là xóa khỏi màn hình.</p>
      <div className="person">
        {card.photo && <img className="photo" src={photoUrl(card.photo)} alt="" />}
        <dl className="facts">{facts.map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v || 'Chưa ghi'}</dd></div>)}</dl>
      </div>
    </Modal>
  );
}
```

## Phần mở rộng

`src/lib/fields.tsx`:

```tsx
import { InputHTMLAttributes, useState } from 'react';

type Props = InputHTMLAttributes<HTMLInputElement>;

/** Ô mật khẩu có con mắt để xem lại chữ vừa gõ. */
export function PasswordInput(props: Props) {
  const [show, setShow] = useState(false);
  return (
    <span className="password">
      <input {...props} type={show ? 'text' : 'password'} />
      <EyeButton on={show} toggle={() => setShow(!show)} />
    </span>
  );
}

export function EyeButton({ on, toggle }: { on: boolean; toggle: () => void }) {
  return (
    <button type="button" className="eye" onClick={toggle} aria-pressed={on} aria-label={on ? 'Ẩn mật khẩu' : 'Hiện mật khẩu'}>
      <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round">
        <path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12Z" />
        <circle cx="12" cy="12" r="3" />
        {on && <path d="M4 4l16 16" />}
      </svg>
    </button>
  );
}

/** Dán "091 234 5678" hay gõ nhầm chữ đều tự còn lại tối đa 10 chữ số. */
export const onlyPhone = (s: string) => s.replace(/\D/g, '').slice(0, 10);

/** Mã BHYT: bỏ khoảng trắng và dấu gạch, đổi thành chữ hoa. */
export const onlyInsurance = (s: string) => s.replace(/[^0-9a-z]/gi, '').toUpperCase().slice(0, 15);
```

`src/lib/secrets.tsx`:

```tsx
import { useState, useSyncExternalStore } from 'react';
import { EyeButton } from './fields';

type Secret = { who: string; password: string };
let list: Secret[] = [];
const listeners = new Set<() => void>();

function update(next: Secret[]) {
  list = next;
  listeners.forEach((f) => f());
}

/** Giữ mật khẩu tạm trên màn hình cho tới khi nhân viên bấm "Đã đưa xong". Không lưu xuống máy. */
export const keepSecret = (who: string, password: string) =>
  update([...list.filter((s) => s.who !== who), { who, password }]);

export function SecretBox() {
  const items = useSyncExternalStore((f) => {
    listeners.add(f);
    return () => listeners.delete(f);
  }, () => list);
  return <>{items.map((s) => <SecretLine key={s.who} {...s} />)}</>;
}

function SecretLine({ who, password }: Secret) {
  const [show, setShow] = useState(true);
  const [copied, setCopied] = useState(false);
  return (
    <div className="secret" role="status">
      <span>Mật khẩu tạm của <b>{who}</b>:</span>
      <code>{show ? password : '••••••••••'}</code>
      <EyeButton on={show} toggle={() => setShow(!show)} />
      <button type="button" className="plain" onClick={async () => {
        await navigator.clipboard.writeText(`${who} / ${password}`);
        setCopied(true);
      }}>{copied ? 'Đã chép' : 'Chép'}</button>
      <button type="button" onClick={() => {
        if (window.confirm('Đóng rồi là không xem lại được, chỉ cấp mật khẩu mới. Đóng?')) {
          update(list.filter((x) => x.who !== who));
        }
      }}>Đã đưa xong</button>
    </div>
  );
}
```

`src/lib/labels.ts`:

```ts
/** Đổi mã trong CSDL thành chữ hiện trên màn hình. */
export const CARD: Record<string, string> = {
  ACTIVE: 'Hoạt động', LOCKED: 'Đang khóa', ISSUING: 'Đang cấp', REPLACED: 'Đã thay', NONE: 'Chưa cấp',
};
export const TX: Record<string, string> = {
  TOPUP: 'Nạp tiền', PAY: 'Thanh toán', REFUND: 'Hoàn tiền', TRANSFER: 'Nhận từ thẻ cũ',
};
export const VISIT: Record<string, string> = {
  WAITING: 'Chờ khám', WAIT_PAY: 'Chờ thanh toán', DONE: 'Hoàn tất', CANCELED: 'Đã hủy',
};
export const INVOICE: Record<string, string> = { UNPAID: 'Chưa trả', PROCESSING: 'Chờ thẻ xác nhận', PAID: 'Đã trả' };
export const GENDER: Record<string, string> = { NAM: 'Nam', NU: 'Nữ', KHAC: 'Khác' };
export const ROLE: Record<string, string> = { ADMIN: 'Admin', STAFF: 'Nhân viên y tế', DOCTOR: 'Bác sĩ' };

/** 1994-05-02 thành 02/05/1994 */
export const day = (iso: string | null | undefined) => (iso ? iso.slice(0, 10).split('-').reverse().join('/') : '');

export function age(iso: string) {
  const b = new Date(iso);
  const now = new Date();
  const passed = now.getMonth() > b.getMonth() || (now.getMonth() === b.getMonth() && now.getDate() >= b.getDate());
  return now.getFullYear() - b.getFullYear() - (passed ? 0 : 1);
}
```

`src/lib/Modal.tsx`:

```tsx
import { ReactNode, useEffect, useRef } from 'react';

/** Cửa sổ nổi. Dùng thẻ dialog của trình duyệt nên có sẵn phím Esc và khóa nền. */
export function Modal({ title, onClose, children }: { title: string; onClose: () => void; children: ReactNode }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const d = ref.current!;
    if (!d.open) d.showModal();
  }, []);
  return (
    <dialog ref={ref} onClose={onClose} aria-label={title}>
      <header className="bar">
        <h2>{title}</h2>
        <button type="button" className="plain" onClick={onClose}>Đóng</button>
      </header>
      {children}
    </dialog>
  );
}
```

`src/lib/Stats.tsx`:

```tsx
import { ReactNode } from 'react';

export type Day = { day: string; visits: number; paid: number };

/** Một con số lớn kèm nhãn. */
export function Stat({ label, value }: { label: string; value: ReactNode }) {
  return <div className="stat"><span>{label}</span><strong>{value}</strong></div>;
}

/** Biểu đồ cột một dãy số. Rê chuột hoặc bấm Tab vào cột để xem số, có bảng số liệu bên dưới. */
export function Bars({ title, data, format = String }: {
  title: string; data: { label: string; value: number }[]; format?: (n: number) => string;
}) {
  const max = Math.max(1, ...data.map((d) => d.value));
  const top = data.findIndex((d) => d.value === max);
  return (
    <figure className="chart">
      <figcaption>{title}</figcaption>
      <div className="bars">
        {data.map((d, i) => (
          <div className="col" key={d.label} tabIndex={0} aria-label={`${d.label}: ${format(d.value)}`}>
            <span className={i === top ? 'value always' : 'value'}>{format(d.value)}</span>
            <i style={{ height: `${(d.value / max) * 100}%` }} />
            <small>{d.label}</small>
          </div>
        ))}
      </div>
      <details>
        <summary>Xem dạng bảng</summary>
        <table><tbody>{data.map((d) => <tr key={d.label}><td>{d.label}</td><td className="num">{format(d.value)}</td></tr>)}</tbody></table>
      </details>
    </figure>
  );
}
```

`src/lib/VisitRecord.tsx`:

```tsx
import { money } from './api';
import { day, INVOICE } from './labels';

export type InvoiceLine = { name: string; quantity: number; price: number };
export type Detail = {
  symptoms: string | null; pulse: number | null; temperature: number | null; bloodPressure: string | null;
  weight: number | null; height: number | null; results: string | null; advice: string | null;
};
export type Visit = {
  id: number; status: string; date: string; reason: string; doctor: string | null; department: string | null;
  patientCode: string; fullName: string; diagnosis: string; detail: Detail | null; followUp: string | null;
  drugs: { name: string; quantity: number; unit: string; dosage: string; overrideReason: string | null }[];
  services: string[]; lines: InvoiceLine[]; invoiceCode: string | null; total: number | null; invoiceStatus: string | null;
};

/** Từng dòng tiền: số lượng x đơn giá = thành tiền, rồi cộng lại. */
export function InvoiceLines({ lines }: { lines: InvoiceLine[] }) {
  return (
    <table>
      <thead><tr><th>Khoản</th><th className="num">Số lượng</th><th className="num">Đơn giá</th><th className="num">Thành tiền</th></tr></thead>
      <tbody>
        {lines.map((l, i) => (
          <tr key={i}><td>{l.name}</td><td className="num">{l.quantity}</td><td className="num">{money(l.price)}</td><td className="num">{money(l.quantity * l.price)}</td></tr>
        ))}
      </tbody>
      <tfoot><tr><th colSpan={3}>Tổng cộng</th><th className="num">{money(lines.reduce((s, l) => s + l.quantity * l.price, 0))}</th></tr></tfoot>
    </table>
  );
}

/** Một lượt khám đầy đủ, dùng chung cho bác sĩ và bệnh nhân. */
export function VisitRecord({ v }: { v: Visit }) {
  const d = v.detail;
  const vitals = d ? [
    d.pulse && `mạch ${d.pulse} lần/phút`,
    d.temperature && `nhiệt độ ${d.temperature}°C`,
    d.bloodPressure && `huyết áp ${d.bloodPressure}`,
    d.weight && `nặng ${d.weight} kg`,
    d.height && `cao ${d.height} cm`,
  ].filter(Boolean).join(', ') : '';
  return (
    <div className="record">
      <p><b>Lý do khám:</b> {v.reason}</p>
      {d?.symptoms && <p><b>Triệu chứng:</b> {d.symptoms}</p>}
      {vitals && <p><b>Sinh hiệu:</b> {vitals}</p>}
      {v.services.length > 0 && <p><b>Đã chỉ định:</b> {v.services.join(', ')}</p>}
      {d?.results && <p><b>Kết quả:</b> {d.results}</p>}
      {v.diagnosis && <p><b>Chẩn đoán:</b> {v.diagnosis}</p>}
      {v.drugs.length > 0 && (
        <>
          <b>Đơn thuốc</b>
          <ul>
            {v.drugs.map((x) => (
              <li key={x.name}>{x.name}: {x.quantity} {x.unit}, {x.dosage}{x.overrideReason && ` (kê dù dị ứng: ${x.overrideReason})`}</li>
            ))}
          </ul>
        </>
      )}
      {d?.advice && <p><b>Lời dặn:</b> {d.advice}</p>}
      {v.followUp && <p><b>Tái khám:</b> {day(v.followUp)}</p>}
      {v.invoiceCode && (
        <details>
          <summary>Hóa đơn {v.invoiceCode}: {money(v.total!)}, {INVOICE[v.invoiceStatus!].toLowerCase()}</summary>
          <InvoiceLines lines={v.lines} />
        </details>
      )}
    </div>
  );
}

/** Danh sách lượt khám gập lại được, mới nhất ở trên. */
export function VisitHistory({ visits }: { visits: Visit[] }) {
  if (visits.length === 0) return <p>Chưa có lượt khám nào trước đây.</p>;
  return (
    <>
      {visits.map((v, i) => (
        <details className="visit" key={v.id} open={i === 0}>
          <summary><b>{v.date}</b> · {v.diagnosis || v.reason} · {v.doctor ?? 'chưa khám'}{v.department && `, ${v.department}`}</summary>
          <VisitRecord v={v} />
        </details>
      ))}
    </>
  );
}
```

`src/lib/PatientDetail.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { api, money } from './api';
import { age, CARD, day, GENDER, INVOICE, TX, VISIT } from './labels';
import { Modal } from './Modal';
import { photoUrl } from './photo';

type Info = {
  fullName: string; birthDate: string; gender: string; hometown: string; insuranceNo: string | null; phone: string;
  address: string; bloodType: string; photo: string | null; occupation: string; emergencyName: string;
  emergencyPhone: string; insuranceFrom: string | null; insuranceTo: string | null;
};
type Summary = {
  cards: { code: string; status: string; date: string; balance: number }[];
  transactions: { code: string; type: string; amount: number; balance: number; cardCode: string; time: string }[];
  visits: { id: number; status: string; reason: string; date: string; doctor: string | null; invoiceCode: string | null; total: number | null; invoiceStatus: string | null }[];
  totalPaid: number;
};

function insurance(i: Info) {
  if (!i.insuranceNo) return 'Không có';
  if (!i.insuranceTo) return i.insuranceNo;
  // So theo chuỗi ngày ở máy người dùng, dạng 2026-12-17
  const today = new Date().toLocaleDateString('sv-SE');
  return `${i.insuranceNo}, ${i.insuranceTo < today ? 'HẾT HẠN' : 'còn hạn đến'} ${day(i.insuranceTo)}`;
}

/** Hồ sơ đầy đủ cho nhân viên và admin. Phần bệnh án chỉ bác sĩ xem được. */
export function PatientDetail({ code, onClose }: { code: string; onClose: () => void }) {
  const [info, setInfo] = useState<Info | null>(null);
  const [sum, setSum] = useState<Summary | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    Promise.all([api.get<Info>('/desk/patients/' + code), api.get<Summary>(`/desk/patients/${code}/summary`)])
      .then(([i, s]) => { setInfo(i); setSum(s); }).catch((e) => setError(e.message));
  }, [code]);

  const rows: [string, string][] = info ? [
    ['Mã bệnh nhân', code],
    ['Ngày sinh', `${day(info.birthDate)} (${age(info.birthDate)} tuổi)`],
    ['Giới tính', GENDER[info.gender]],
    ['Quê quán', info.hometown],
    ['Nghề nghiệp', info.occupation],
    ['Nhóm máu', info.bloodType === '?' ? '' : info.bloodType],
    ['Điện thoại', info.phone],
    ['Địa chỉ', info.address],
    ['BHYT', insurance(info)],
    ['Người liên hệ', [info.emergencyName, info.emergencyPhone].filter(Boolean).join(', ')],
  ] : [];

  return (
    <Modal title={info?.fullName ?? code} onClose={onClose}>
      {error && <p className="error" role="alert">{error}</p>}
      {info && sum && (
        <>
          <div className="person">
            {info.photo ? <img className="photo" src={photoUrl(info.photo)} alt="" /> : <div className="photo none">Chưa có ảnh</div>}
            <dl className="facts">
              {rows.map(([k, v]) => <div key={k}><dt>{k}</dt><dd>{v || 'Chưa ghi'}</dd></div>)}
            </dl>
          </div>

          <h3>Thẻ</h3>
          <table>
            <thead><tr><th>Mã thẻ</th><th>Ngày cấp</th><th>Trạng thái</th><th className="num">Số dư</th></tr></thead>
            <tbody>
              {sum.cards.length === 0 && <tr><td colSpan={4}>Chưa cấp thẻ.</td></tr>}
              {sum.cards.map((c) => <tr key={c.code}><td>{c.code}</td><td>{c.date}</td><td>{CARD[c.status]}</td><td className="num">{money(c.balance)}</td></tr>)}
            </tbody>
          </table>

          <h3>Lượt khám, đã trả {money(sum.totalPaid)}</h3>
          <table>
            <thead><tr><th>Ngày</th><th>Lý do</th><th>Bác sĩ</th><th>Trạng thái</th><th className="num">Hóa đơn</th></tr></thead>
            <tbody>
              {sum.visits.length === 0 && <tr><td colSpan={5}>Chưa khám lần nào.</td></tr>}
              {sum.visits.map((v) => (
                <tr key={v.id}>
                  <td>{v.date}</td><td>{v.reason}</td><td>{v.doctor}</td><td>{VISIT[v.status]}</td>
                  <td className="num">{v.total !== null && `${money(v.total)}, ${INVOICE[v.invoiceStatus!].toLowerCase()}`}</td>
                </tr>
              ))}
            </tbody>
          </table>

          {sum.transactions.length > 0 && (
            <>
              <h3>Giao dịch trên thẻ</h3>
              <table>
                <thead><tr><th>Lúc</th><th>Loại</th><th>Mã</th><th>Thẻ</th><th className="num">Số tiền</th><th className="num">Số dư sau</th></tr></thead>
                <tbody>
                  {sum.transactions.map((t) => (
                    <tr key={t.code}><td>{t.time}</td><td>{TX[t.type]}</td><td>{t.code}</td><td>{t.cardCode}</td><td className="num">{money(t.amount)}</td><td className="num">{money(t.balance)}</td></tr>
                  ))}
                </tbody>
              </table>
            </>
          )}
        </>
      )}
    </Modal>
  );
}
```

`src/lib/InvoiceDetail.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { api, money } from './api';
import { INVOICE } from './labels';
import { Modal } from './Modal';
import { InvoiceLine, InvoiceLines } from './VisitRecord';

type Invoice = {
  code: string; total: number; status: string; method: 'CARD' | 'CASH' | null; paidAt: string | null; patientCode: string;
  fullName: string; doctor: string; date: string; cardCode: string | null; seq: number | null; balance: number | null;
  lines: InvoiceLine[];
};

/** Hóa đơn từng khoản. Trả rồi thì in làm biên lai. */
export function InvoiceDetail({ code, onClose }: { code: string; onClose: () => void }) {
  const [i, setInvoice] = useState<Invoice | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    api.get<Invoice>(`/staff/invoices/${code}/detail`).then(setInvoice).catch((e) => setError(e.message));
  }, [code]);
  return (
    <Modal title={i?.status === 'PAID' ? `Biên lai ${code}` : `Hóa đơn ${code}`} onClose={onClose}>
      {error && <p className="error" role="alert">{error}</p>}
      {i && (
        <>
          <p>Bệnh nhân: <b>{i.fullName}</b> ({i.patientCode})<br />Bác sĩ: {i.doctor}. Ngày khám: {i.date}</p>
          <InvoiceLines lines={i.lines} />
          <p>
            Trạng thái: <b>{INVOICE[i.status]}</b>
            {i.method === 'CASH' && `, tiền mặt, lúc ${i.paidAt}`}
            {i.method === 'CARD' && `, thẻ ${i.cardCode}, giao dịch số ${i.seq}, lúc ${i.paidAt}. Số dư sau khi trả: ${money(i.balance!)}`}
          </p>
          {i.status === 'PAID' && <button className="no-print" onClick={() => window.print()}>In biên lai</button>}
        </>
      )}
    </Modal>
  );
}
```

`src/pages/Overview.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, money } from '../lib/api';
import { day, VISIT } from '../lib/labels';
import { Bars, Day, Stat } from '../lib/Stats';

function useData<T>(path: string) {
  const [data, setData] = useState<T | null>(null);
  const [error, setError] = useState('');
  useEffect(() => {
    api.get<T>(path).then(setData).catch((e) => setError(e.message));
  }, [path]);
  return { data, error };
}

const visitsBars = (days: Day[]) => days.map((d) => ({ label: d.day, value: d.visits }));
const paidBars = (days: Day[]) => days.map((d) => ({ label: d.day, value: d.paid }));

type StaffData = {
  stats: { visitsToday: number; waiting: number; paidToday: number; unpaid: number; newPatients: number };
  days: Day[];
  today: { id: number; code: string; fullName: string; reason: string; status: string; time: string; total: number | null }[];
};

export function StaffOverview() {
  const { data, error } = useData<StaffData>('/staff/dashboard');
  if (!data) return <p>{error || 'Đang tải…'}</p>;
  const s = data.stats;
  return (
    <section>
      <h1>Tổng quan hôm nay</h1>
      <div className="stats">
        <Stat label="Lượt khám hôm nay" value={s.visitsToday} />
        <Stat label="Đang chờ khám" value={s.waiting} />
        <Stat label="Đã thu hôm nay" value={money(s.paidToday)} />
        <Stat label="Hóa đơn chưa trả" value={s.unpaid} />
        <Stat label="Hồ sơ mới trong 7 ngày" value={s.newPatients} />
      </div>
      <div className="two">
        <Bars title="Lượt khám 7 ngày qua" data={visitsBars(data.days)} />
        <Bars title="Tiền thu 7 ngày qua" data={paidBars(data.days)} format={money} />
      </div>
      <header className="bar"><h2>Bệnh nhân hôm nay và đang chờ</h2><Link to="/desk">Tới quầy tiếp nhận</Link></header>
      <table>
        <thead><tr><th>Giờ</th><th>Mã</th><th>Họ tên</th><th>Lý do khám</th><th>Trạng thái</th><th className="num">Số tiền</th></tr></thead>
        <tbody>
          {data.today.length === 0 && <tr><td colSpan={6}>Hôm nay chưa có lượt khám nào.</td></tr>}
          {data.today.map((v) => (
            <tr key={v.id}>
              <td>{v.time}</td><td>{v.code}</td><td>{v.fullName}</td><td>{v.reason}</td>
              <td><span className={'tag ' + v.status}>{VISIT[v.status]}</span></td><td className="num">{v.total !== null && money(v.total)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}

type DoctorData = {
  stats: { waiting: number; today: number; month: number; patients: number };
  followUps: { id: number; code: string; fullName: string; phone: string; reason: string; followUp: string }[];
};

export function DoctorOverview() {
  const { data, error } = useData<DoctorData>('/doctor/dashboard');
  if (!data) return <p>{error || 'Đang tải…'}</p>;
  return (
    <section>
      <header className="bar"><h1>Tổng quan</h1><Link to="/exam">Tới danh sách chờ khám</Link></header>
      <div className="stats">
        <Stat label="Đang chờ khám" value={data.stats.waiting} />
        <Stat label="Tôi đã khám hôm nay" value={data.stats.today} />
        <Stat label="Tôi đã khám tháng này" value={data.stats.month} />
        <Stat label="Tổng số bệnh nhân của tôi" value={data.stats.patients} />
      </div>
      <h2>Lịch hẹn tái khám sắp tới</h2>
      <table>
        <thead><tr><th>Ngày hẹn</th><th>Mã</th><th>Họ tên</th><th>Điện thoại</th><th>Lần trước khám vì</th></tr></thead>
        <tbody>
          {data.followUps.length === 0 && <tr><td colSpan={5}>Chưa có lịch hẹn nào.</td></tr>}
          {data.followUps.map((f) => (
            <tr key={f.id}><td>{day(f.followUp)}</td><td>{f.code}</td><td>{f.fullName}</td><td>{f.phone}</td><td>{f.reason}</td></tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}

type AdminData = {
  stats: { patients: number; activeCards: number; lockedCards: number; paidMonth: number };
  days: Day[];
  departments: { name: string; visits: number; total: number }[];
  medicines: { name: string; quantity: number; unit: string }[];
};

export function AdminOverview() {
  const { data, error } = useData<AdminData>('/admin/dashboard');
  if (!data) return <p>{error || 'Đang tải…'}</p>;
  return (
    <section>
      <h1>Tổng quan bệnh viện</h1>
      <div className="stats">
        <Stat label="Bệnh nhân" value={data.stats.patients} />
        <Stat label="Thẻ đang hoạt động" value={data.stats.activeCards} />
        <Stat label="Thẻ đang khóa" value={data.stats.lockedCards} />
        <Stat label="Đã thu tháng này" value={money(data.stats.paidMonth)} />
      </div>
      <Bars title="Tiền thu 14 ngày qua" data={paidBars(data.days)} format={money} />
      <Bars title="Lượt khám 14 ngày qua" data={visitsBars(data.days)} />
      <div className="two">
        <div className="card">
          <h2>Theo khoa</h2>
          <table>
            <thead><tr><th>Khoa</th><th className="num">Lượt khám</th><th className="num">Tổng hóa đơn</th></tr></thead>
            <tbody>{data.departments.map((d) => <tr key={d.name}><td>{d.name}</td><td className="num">{d.visits}</td><td className="num">{money(d.total)}</td></tr>)}</tbody>
          </table>
        </div>
        <div className="card">
          <h2>Thuốc kê nhiều nhất</h2>
          <table>
            <thead><tr><th>Thuốc</th><th className="num">Số lượng</th></tr></thead>
            <tbody>{data.medicines.map((m) => <tr key={m.name}><td>{m.name}</td><td className="num">{m.quantity} {m.unit}</td></tr>)}</tbody>
          </table>
        </div>
      </div>
    </section>
  );
}
```

`src/pages/StaffInvoices.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { InvoiceDetail } from '../lib/InvoiceDetail';
import { INVOICE } from '../lib/labels';

type Row = { code: string; total: number; status: string; method: string | null; patientCode: string; fullName: string; date: string };
const FILTERS = [['', 'Tất cả'], ['UNPAID', 'Chưa trả'], ['PAID', 'Đã trả']];

export function StaffInvoices() {
  const [status, setStatus] = useState('');
  const [q, setQ] = useState('');
  const [rows, setRows] = useState<Row[]>([]);
  const [open, setOpen] = useState<string | null>(null);
  const [message, setMessage] = useState('');
  useEffect(() => {
    const t = setTimeout(() => {
      api.get<Row[]>(`/staff/invoices/search?status=${status}&q=${encodeURIComponent(q)}`)
        .then(setRows).catch((e) => setMessage(e.message));
    }, 300);
    return () => clearTimeout(t);
  }, [status, q]);

  return (
    <section>
      <h1>Hóa đơn</h1>
      {message && <p className="notice" role="status">{message}</p>}
      <div className="tabs">
        {FILTERS.map(([value, label]) => (
          <button key={value} className={status === value ? '' : 'plain'} onClick={() => setStatus(value)}>{label}</button>
        ))}
      </div>
      <input className="search" placeholder="Tìm theo mã hóa đơn, mã hoặc tên bệnh nhân" value={q} onChange={(e) => setQ(e.target.value)} />
      <table>
        <thead><tr><th>Mã</th><th>Ngày khám</th><th>Bệnh nhân</th><th className="num">Số tiền</th><th>Trạng thái</th><th>Cách trả</th><th /></tr></thead>
        <tbody>
          {rows.length === 0 && <tr><td colSpan={7}>Không có hóa đơn nào khớp.</td></tr>}
          {rows.map((r) => (
            <tr key={r.code}>
              <td>{r.code}</td><td>{r.date}</td><td>{r.fullName}<br /><small>{r.patientCode}</small></td><td className="num">{money(r.total)}</td>
              <td>{INVOICE[r.status]}</td><td>{r.method === 'CARD' ? 'Thẻ' : r.method === 'CASH' ? 'Tiền mặt' : ''}</td>
              <td className="row-actions"><button className="plain" onClick={() => setOpen(r.code)}>Xem từng khoản</button></td>
            </tr>
          ))}
        </tbody>
      </table>
      {rows.length === 100 && <p>Chỉ hiện 100 hóa đơn gần nhất, hãy tìm theo tên để thu hẹp.</p>}
      {open && <InvoiceDetail code={open} onClose={() => setOpen(null)} />}
    </section>
  );
}
```

`src/pages/DoctorDone.tsx`:

```tsx
import { useEffect, useState } from 'react';
import { api } from '../lib/api';
import { day, VISIT } from '../lib/labels';
import { Modal } from '../lib/Modal';
import { Visit, VisitRecord } from '../lib/VisitRecord';

type Row = { id: number; code: string; fullName: string; reason: string; status: string; time: string; followUp: string | null };

/** Các lượt do chính bác sĩ này đã khám. */
export function DoctorDone() {
  const [q, setQ] = useState('');
  const [rows, setRows] = useState<Row[]>([]);
  const [open, setOpen] = useState<Visit | null>(null);
  const [message, setMessage] = useState('');
  useEffect(() => {
    const t = setTimeout(() => {
      api.get<Row[]>('/doctor/done?q=' + encodeURIComponent(q)).then(setRows).catch((e) => setMessage(e.message));
    }, 300);
    return () => clearTimeout(t);
  }, [q]);

  return (
    <section>
      <h1>Bệnh nhân đã khám</h1>
      {message && <p className="notice" role="status">{message}</p>}
      <input className="search" placeholder="Tìm theo mã hoặc tên" value={q} onChange={(e) => setQ(e.target.value)} />
      <table>
        <thead><tr><th>Lúc</th><th>Mã</th><th>Họ tên</th><th>Lý do khám</th><th>Trạng thái</th><th>Tái khám</th><th /></tr></thead>
        <tbody>
          {rows.length === 0 && <tr><td colSpan={7}>Chưa có lượt khám nào.</td></tr>}
          {rows.map((r) => (
            <tr key={r.id}>
              <td>{r.time}</td><td>{r.code}</td><td>{r.fullName}</td><td>{r.reason}</td><td>{VISIT[r.status]}</td><td>{day(r.followUp)}</td>
              <td className="row-actions"><button className="plain" onClick={() => {
                api.get<Visit>('/doctor/done/' + r.id).then(setOpen).catch((e) => setMessage(e.message));
              }}>Xem bệnh án</button></td>
            </tr>
          ))}
        </tbody>
      </table>
      {open && <Modal title={`${open.fullName}, ngày ${open.date}`} onClose={() => setOpen(null)}><VisitRecord v={open} /></Modal>}
    </section>
  );
}
```

`src/pages/AdminCatalog.tsx`:

```tsx
import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';

type Item = { id: number | null; name: string; group: string; unit: string; price: number; active: boolean };
type Kind = 'medicines' | 'services';
const EMPTY: Item = { id: null, name: '', group: '', unit: '', price: 0, active: true };

/** Danh mục thuốc và dịch vụ. Bác sĩ kê đơn, máy chủ tính tiền đều lấy giá từ đây. */
export function AdminCatalog() {
  const [kind, setKind] = useState<Kind>('medicines');
  const [items, setItems] = useState<Item[]>([]);
  const [edit, setEdit] = useState<Item | null>(null);
  const [message, setMessage] = useState('');
  const load = useCallback(() => {
    api.get<Item[]>('/admin/' + kind).then(setItems).catch((e) => setMessage(e.message));
  }, [kind]);
  useEffect(load, [load]);
  const drug = kind === 'medicines';

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!edit) return;
    try {
      if (edit.id) await api.put(`/admin/${kind}/${edit.id}`, edit);
      else await api.post('/admin/' + kind, edit);
      setMessage('Đã lưu ' + edit.name);
      setEdit(null);
      load();
    } catch (err) {
      setMessage((err as Error).message);
    }
  }

  function switchTo(k: Kind) {
    setKind(k);
    setItems([]);
    setEdit(null);
  }

  return (
    <section>
      <header className="bar"><h1>Danh mục và giá</h1><button onClick={() => setEdit(EMPTY)}>Thêm mới</button></header>
      {message && <p className="notice" role="status">{message}</p>}
      <div className="tabs">
        <button className={drug ? '' : 'plain'} onClick={() => switchTo('medicines')}>Thuốc</button>
        <button className={drug ? 'plain' : ''} onClick={() => switchTo('services')}>Dịch vụ</button>
      </div>
      {edit && (
        <form className="card grid" onSubmit={save}>
          <label>Tên<input value={edit.name} onChange={(e) => setEdit({ ...edit, name: e.target.value })} required maxLength={96} /></label>
          <label>{drug ? 'Nhóm dị ứng (nếu có)' : 'Loại dịch vụ'}<input value={edit.group} onChange={(e) => setEdit({ ...edit, group: e.target.value })} required={!drug} maxLength={48} /></label>
          {drug && <label>Đơn vị<input value={edit.unit} onChange={(e) => setEdit({ ...edit, unit: e.target.value })} required maxLength={16} placeholder="viên" /></label>}
          <label>Giá (đồng)<input type="number" min={1000} max={30000000} step={1000} value={edit.price ? edit.price * 1000 : ''} required
            onChange={(e) => setEdit({ ...edit, price: Number(e.target.value) / 1000 })} /></label>
          <label>Trạng thái
            <select value={String(edit.active)} onChange={(e) => setEdit({ ...edit, active: e.target.value === 'true' })}>
              <option value="true">Đang dùng</option><option value="false">Ngừng dùng</option>
            </select>
          </label>
          <div className="actions"><button>Lưu</button><button type="button" className="plain" onClick={() => setEdit(null)}>Bỏ qua</button></div>
        </form>
      )}
      <table>
        <thead><tr><th>Tên</th><th>{drug ? 'Nhóm dị ứng' : 'Loại'}</th><th className="num">Giá</th><th>Trạng thái</th><th /></tr></thead>
        <tbody>
          {items.map((i) => (
            <tr key={i.id}>
              <td>{i.name}</td><td>{i.group}</td><td className="num">{money(i.price)}{i.unit && `/${i.unit}`}</td><td>{i.active ? 'Đang dùng' : 'Ngừng dùng'}</td>
              <td className="row-actions"><button className="plain" onClick={() => setEdit(i)}>Sửa</button></td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}
```

## Bước 9. Giao diện

`src/style.css`:

```css
:root { --ink: #17323a; --line: #d5e0e2; --brand: #0b6e6e; --soft: #eef5f5; --bad: #b3261e; }
* { box-sizing: border-box; }
body { margin: 0; font: 16px/1.5 "Segoe UI", system-ui, sans-serif; color: var(--ink); background: #f7fafa; }
nav { display: flex; flex-wrap: wrap; gap: 20px; align-items: center; padding: 12px 24px; background: #fff; border-bottom: 1px solid var(--line); }
nav a { color: inherit; text-decoration: none; padding: 4px 0; }
nav a.active { color: var(--brand); border-bottom: 2px solid var(--brand); }
nav span { margin-left: auto; }
main { max-width: 1100px; margin: 24px auto; padding: 0 16px; }
h1 { font-size: 26px; margin: 0 0 16px; }
h2 { font-size: 19px; margin: 0 0 12px; }
.card { background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 20px; margin-bottom: 20px; }
.narrow { max-width: 380px; margin: 10vh auto; }
.grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(240px, 1fr)); gap: 14px; }
.bar { display: flex; justify-content: space-between; align-items: center; gap: 16px; }
.inline, .line, .actions { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; margin: 10px 0; }
.inline h2 { width: 100%; }
.person { display: flex; gap: 16px; align-items: flex-start; }
.photo { width: 112px; height: 112px; object-fit: cover; border-radius: 8px; }
label { display: block; margin-bottom: 10px; }
label input, label select, label textarea { display: block; width: 100%; margin-top: 4px; }
input, select, textarea { font: inherit; padding: 8px 10px; border: 1px solid #9fb4b8; border-radius: 6px; background: #fff; }
.search { width: 100%; margin-bottom: 12px; }
button { font: inherit; padding: 8px 14px; border: 1px solid var(--brand); border-radius: 6px; background: var(--brand); color: #fff; cursor: pointer; }
button.plain { background: #fff; color: var(--brand); }
button.danger { background: var(--bad); border-color: var(--bad); }
button:disabled { opacity: .5; cursor: default; }
:focus-visible { outline: 3px solid #f2b84b; outline-offset: 1px; }
table { width: 100%; border-collapse: collapse; background: #fff; }
th, td { text-align: left; padding: 10px 12px; border-bottom: 1px solid var(--line); }
.notice, .command { padding: 10px 14px; background: var(--soft); border-radius: 6px; margin: 0 0 16px; }
.command.done { background: #dff3e4; }
.command.failed, .command.expired { background: #fbe6e4; }
.error { color: var(--bad); }
.person input, .error input { margin: 0 8px; }
.command button { margin-left: 12px; }
.row-actions { white-space: nowrap; text-align: right; }
.row-actions button { margin-left: 6px; }
.password { position: relative; display: block; margin-top: 4px; }
.password input { margin: 0; width: 100%; padding-right: 46px; }
.password .eye { position: absolute; right: 4px; top: 50%; transform: translateY(-50%); }
button.eye { display: inline-flex; padding: 6px; border: 0; background: none; color: var(--brand); }
.secret { display: flex; flex-wrap: wrap; gap: 10px; align-items: center; padding: 12px 16px; margin-bottom: 16px; background: #fff6dd; border: 1px solid #e3c469; border-radius: 8px; }
.secret code { font-size: 20px; letter-spacing: 1px; }
dialog { width: min(960px, calc(100vw - 32px)); max-height: 90vh; border: 0; border-radius: 12px; padding: 24px; color: inherit; }
dialog::backdrop { background: rgb(16 59 53 / 45%); }
dialog h2 { margin: 0; }
h3 { font-size: 17px; margin: 22px 0 8px; }
.facts { flex: 1; display: grid; grid-template-columns: repeat(auto-fit, minmax(230px, 1fr)); gap: 10px 24px; margin: 0; }
.facts dt { font-size: 14px; color: #55707a; }
.facts dd { margin: 0; }
.photo.none { display: grid; place-items: center; padding: 8px; text-align: center; font-size: 14px; background: var(--soft); flex-shrink: 0; }
.num { text-align: right; font-variant-numeric: tabular-nums; }
.tabs { display: flex; gap: 8px; margin-bottom: 16px; }
.grid.small { grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); }
.checks { display: grid; grid-template-columns: repeat(auto-fit, minmax(260px, 1fr)); gap: 4px 20px; margin-bottom: 12px; }
.checks label { display: flex; gap: 8px; align-items: center; margin: 0; }
.checks input { width: auto; margin: 0; }
.visit { border-bottom: 1px solid var(--line); padding: 12px 0; }
summary { cursor: pointer; }
.record { padding: 4px 0 4px 18px; }
.record p { margin: 6px 0; }
tfoot th { border-bottom: 0; }
@media print {
  nav, main > section > :not(dialog), .secret, dialog .bar button, .no-print { display: none !important; }
  dialog { position: static; width: 100%; max-height: none; padding: 0; }
  dialog::backdrop { display: none; }
}
.stats { display: grid; grid-template-columns: repeat(auto-fit, minmax(180px, 1fr)); gap: 14px; margin-bottom: 20px; }
.stat { background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 16px 18px; }
.stat span { display: block; color: #55707a; font-size: 15px; }
.stat strong { font-size: 25px; font-weight: 600; }
.two { display: grid; grid-template-columns: repeat(auto-fit, minmax(360px, 1fr)); gap: 20px; align-items: start; }
.chart { background: #fff; border: 1px solid var(--line); border-radius: 10px; padding: 18px; margin: 0 0 20px; }
.chart figcaption { font-weight: 600; }
.bars { display: flex; gap: 2px; height: 190px; padding-top: 28px; border-bottom: 0; margin-bottom: 8px; }
.col { flex: 1; min-width: 0; position: relative; display: grid; grid-template-rows: 1fr 24px; justify-items: center; align-items: end; border-radius: 4px; }
.col i { width: min(24px, 70%); background: var(--brand); border-radius: 4px 4px 0 0; }
.col small { width: 100%; text-align: center; line-height: 24px; border-top: 1px solid var(--line); font-size: 13px; color: #55707a; }
.col:hover, .col:focus { background: var(--soft); }
.col .value { display: none; position: absolute; top: -26px; white-space: nowrap; font-size: 14px; background: #fff; padding: 0 6px; z-index: 1; }
.col .value.always { display: block; z-index: 0; }
.col:hover .value, .col:focus .value { display: block; z-index: 2; box-shadow: 0 0 0 1px var(--line); border-radius: 4px; }
.bars:hover .value.always, .bars:focus-within .value.always { display: none; }
.bars .col:hover .value, .bars .col:focus .value { display: block; }
.col:first-child .value { left: 0; }
.col:last-child .value { right: 0; }
.tag { padding: 2px 10px; border-radius: 20px; background: var(--soft); white-space: nowrap; }
.tag.WAITING { background: #fdeed8; }
.tag.WAIT_PAY { background: #fff6cc; }
.tag.DONE { background: #dff3e4; }
.hint { width: 100%; margin: 0 0 6px; padding-left: 20px; font-size: 15px; color: #3d5a62; }
.hint li { margin-bottom: 4px; }
/* Yêu cầu xác nhận trên web bệnh nhân */
.muted { color: #5b7178; font-size: 14px; }
.ok { color: #1d6b3a; }
.row { display: flex; flex-wrap: wrap; gap: 10px; align-items: flex-end; }
.row label { margin: 0; min-width: 180px; }
.request { border: 2px solid #e3a33a; background: #fffaf0; max-width: 560px; }
.request .amount { font-size: 28px; font-weight: 700; margin: 4px 0 10px; }
.self { max-width: 760px; }
```

## Làm khi chưa có backend

Tạm thay hàm `call` trong `api.ts` bằng bản giả, trả dữ liệu cứng theo đường dẫn:

```ts
const FAKE: Record<string, unknown> = {
  'GET /desk/stations': [{ id: 1, name: 'Quầy 1' }],
  'GET /staff/invoices': [
    { code: 'HD000001', total: 170, status: 'UNPAID', patientCode: 'BN00000001', fullName: 'Nguyễn Thị Minh Anh' },
  ],
};
async function call<T>(method: string, path: string): Promise<T> {
  await new Promise((r) => setTimeout(r, 300));
  const key = `${method} ${path.split('?')[0]}`;
  if (!(key in FAKE)) throw new Error('Chưa có dữ liệu giả cho ' + key);
  return FAKE[key] as T;
}
```

Backend xong thì trả lại hàm thật, các trang không phải sửa gì.

## Danh sách xong việc

- [ ] `npm run build` không báo lỗi
- [ ] Đăng nhập lần đầu bị đưa thẳng tới trang đổi mật khẩu
- [ ] Chọn ảnh 5 MB vẫn lưu được
- [ ] Tạo lệnh nạp rồi để quá 2 phút, web báo hết hạn
- [ ] Đăng nhập bác sĩ rồi gõ tay địa chỉ `/cards` thì bị đưa về trang của mình
- [ ] Tắt backend, web báo "Không kết nối được máy chủ" hoặc mã lỗi, không trắng trang
