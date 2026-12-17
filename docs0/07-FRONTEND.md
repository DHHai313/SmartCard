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
  server: { port: 5173, proxy: { '/api': 'http://localhost:8080' } },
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
import { AdminCards, AdminSystem } from './pages/Admin';
import { Doctor } from './pages/Doctor';
import { ChangePassword, Login } from './pages/Login';
import { Patient } from './pages/Patient';
import { StaffDesk } from './pages/StaffDesk';
import { StaffPatients } from './pages/StaffPatients';

const MENU: Record<Role, { to: string; label: string; page: ReactNode }[]> = {
  ADMIN: [
    { to: '/cards', label: 'Quản lý thẻ', page: <AdminCards /> },
    { to: '/system', label: 'Tài khoản, nhật ký', page: <AdminSystem /> },
  ],
  STAFF: [
    { to: '/desk', label: 'Quầy', page: <StaffDesk /> },
    { to: '/patients', label: 'Hồ sơ', page: <StaffPatients /> },
  ],
  DOCTOR: [{ to: '/exam', label: 'Khám bệnh', page: <Doctor /> }],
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
      <main><Outlet /></main>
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
      <label>Tên đăng nhập hoặc mã bệnh nhân<input name="username" autoComplete="username" required /></label>
      <label>Mật khẩu<input name="password" type="password" autoComplete="current-password" required /></label>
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
      <label>Mật khẩu hiện tại<input name="old" type="password" required /></label>
      <label>Mật khẩu mới, ít nhất 8 ký tự<input name="new" type="password" minLength={8} required /></label>
      <label>Nhập lại mật khẩu mới<input name="again" type="password" required /></label>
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
import { useEffect } from 'react';
import { CommandStatus, useCommand } from './useCommand';

const TEXT: Record<CommandStatus['status'], string> = {
  PENDING: 'Đang chờ bệnh nhân xác nhận ở máy đọc thẻ…',
  CLAIMED: 'Thẻ đang xử lý. Nếu chờ lâu, mời bệnh nhân cắm lại thẻ và bấm "Xem thẻ của tôi".',
  DONE: 'Đã xong.',
  FAILED: 'Không thành công.',
  EXPIRED: 'Quá 2 phút chưa có ai xác nhận.',
};

/** Khung hiện tiến độ một lệnh gửi tới trạm thẻ. */
export function CommandBox({ id, onDone }: { id: number | null; onDone?: (c: CommandStatus) => void }) {
  const c = useCommand(id);
  useEffect(() => {
    if (c?.status === 'DONE') onDone?.(c);
    // chỉ chạy khi trạng thái đổi
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [c?.status]);
  if (id === null || !c) return null;
  return (
    <div className={`command ${c.status.toLowerCase()}`} role="status">
      {c.code && <b>{c.code}: </b>}
      {TEXT[c.status]} {c.note}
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
import { photoUrl, toCardPhoto } from '../lib/photo';

type Row = { code: string; fullName: string; birthDate: string; phone: string; cardCode: string | null; cardStatus: string | null };
type Patient = {
  fullName: string; birthDate: string; gender: string; hometown: string; insuranceNo: string | null;
  phone: string; address: string; bloodType: string; photo: string | null;
};

const EMPTY: Patient = {
  fullName: '', birthDate: '', gender: 'NAM', hometown: '', insuranceNo: '', phone: '', address: '', bloodType: '?', photo: null,
};
const BLOOD = ['?', 'A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];

export function StaffPatients() {
  const [q, setQ] = useState('');
  const [rows, setRows] = useState<Row[]>([]);
  const [editing, setEditing] = useState<{ code: string | null; data: Patient } | null>(null);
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
        setMessage(`Mã ${r.code}, mật khẩu tạm ${r.tempPassword}. Chỉ hiện một lần, hãy đưa cho bệnh nhân.`);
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

  const d = editing?.data;
  const set = (k: keyof Patient) => (e: { target: { value: string } }) =>
    setEditing((x) => x && { ...x, data: { ...x.data, [k]: e.target.value } });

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
          <label>Mã thẻ BHYT<input value={d.insuranceNo ?? ''} onChange={set('insuranceNo')} maxLength={15} /></label>
          <label>Điện thoại<input value={d.phone} onChange={set('phone')} inputMode="tel" required /></label>
          <label>Địa chỉ<input value={d.address} onChange={set('address')} /></label>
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

      <input className="search" placeholder="Tìm theo mã, tên hoặc số điện thoại" value={q} onChange={(e) => setQ(e.target.value)} />
      <table>
        <thead><tr><th>Mã</th><th>Họ tên</th><th>Ngày sinh</th><th>Điện thoại</th><th>Thẻ</th><th /></tr></thead>
        <tbody>
          {rows.map((r) => (
            <tr key={r.code}>
              <td>{r.code}</td><td>{r.fullName}</td><td>{r.birthDate}</td><td>{r.phone}</td>
              <td>{r.cardCode ? `${r.cardCode} (${r.cardStatus})` : 'Chưa cấp'}</td>
              <td><button className="plain" onClick={() => edit(r.code)}>Sửa</button></td>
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
    } catch (e) {
      setMessage((e as Error).message);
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

  function wallet(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const action = (e.nativeEvent as SubmitEvent).submitter?.getAttribute('value') ?? 'topup';
    const patientCode = String(f.get('patient')).trim().toUpperCase();
    if (action === 'transfer') send('transfer', { code: patientCode });
    else send(action, { patientCode, amount: Number(f.get('amount')) / 1000 });
  }

  return (
    <section>
      <header className="bar"><h1>Quầy tiếp nhận và thu ngân</h1>{picker}</header>
      {message && <p className="notice" role="status">{message}</p>}
      <CommandBox id={command} onDone={(c) => {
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
              <b>{seen.fullName}</b> · {seen.code} · {seen.birthDate}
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
            {invoices.map((i) => (
              <tr key={i.code}>
                <td>{i.code}</td><td>{i.fullName}</td><td>{money(i.total)}</td>
                <td>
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
    </section>
  );
}
```

Màn hình này nhắc nhân viên đúng thứ tự tiền mặt: nút nạp ghi "Đã nhận tiền mặt, nạp", còn hoàn tiền thì chỉ khi thẻ đã trừ mới hiện "bây giờ mới đưa tiền mặt".

Nút gửi lại lệnh hết hạn chưa có trong code trên. API đã sẵn: `POST /api/staff/commands/{id}/resend`. Đây là bài tự làm tốt để hiểu `CommandBox`: khi trạng thái là `FAILED` hoặc `EXPIRED` và `kind` là `TOPUP`, `REFUND` hoặc `TRANSFER` thì hiện nút, bấm vào thì đổi `command` sang mã mới nhận được.

## Bước 7. Màn hình bác sĩ

`src/pages/Doctor.tsx`:

```tsx
import { useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { photoUrl } from '../lib/photo';

type Waiting = { id: number; code: string; fullName: string; reason: string; time: string };
type Profile = { patientCode: string; fullName: string; birthDate: string; bloodType: string; allergies: string; chronic: string; photo: string | null };
type Medicine = { id: number; name: string; unit: string; price: number; allergyGroup: string | null };
type Line = { medicineId: number; quantity: number; dosage: string; overrideReason: string };

const risky = (m: Medicine | undefined, allergies: string) =>
  !!m?.allergyGroup && allergies.split(',').some((a) => a.trim().toLowerCase() === m.allergyGroup!.toLowerCase());

export function Doctor() {
  const [waiting, setWaiting] = useState<Waiting[]>([]);
  const [medicines, setMedicines] = useState<Medicine[]>([]);
  const [visit, setVisit] = useState<{ id: number; profile: Profile } | null>(null);
  const [diagnosis, setDiagnosis] = useState('');
  const [lines, setLines] = useState<Line[]>([]);
  const [message, setMessage] = useState('');

  const load = useCallback(() => {
    api.get<Waiting[]>('/doctor/waiting').then(setWaiting).catch((e) => setMessage(e.message));
  }, []);
  useEffect(() => {
    load();
    api.get<Medicine[]>('/doctor/medicines').then(setMedicines).catch((e) => setMessage(e.message));
  }, [load]);

  async function open(id: number) {
    try {
      setVisit({ id, profile: await api.get<Profile>('/doctor/visits/' + id) });
      setDiagnosis('');
      setLines([]);
      setMessage('');
    } catch (e) {
      setMessage((e as Error).message);
    }
  }

  async function finish() {
    if (!visit) return;
    try {
      const r = await api.post<{ invoiceCode: string }>(`/doctor/visits/${visit.id}/finish`, {
        diagnosis, drugs: lines, allergies: visit.profile.allergies, chronic: visit.profile.chronic,
      });
      setMessage('Đã khám xong, hóa đơn ' + r.invoiceCode);
      setVisit(null);
      load();
    } catch (e) {
      setMessage((e as Error).message); // gồm cả cảnh báo dị ứng từ máy chủ
    }
  }

  const change = (i: number, part: Partial<Line>) =>
    setLines((all) => all.map((l, k) => (k === i ? { ...l, ...part } : l)));
  const note = (k: 'allergies' | 'chronic') => (e: { target: { value: string } }) =>
    setVisit((v) => v && { ...v, profile: { ...v.profile, [k]: e.target.value } });

  return (
    <section>
      <h1>Khám bệnh</h1>
      {message && <p className="notice" role="status">{message}</p>}
      {!visit ? (
        <table>
          <thead><tr><th>Giờ</th><th>Mã</th><th>Họ tên</th><th>Lý do khám</th><th /></tr></thead>
          <tbody>
            {waiting.map((w) => (
              <tr key={w.id}>
                <td>{w.time}</td><td>{w.code}</td><td>{w.fullName}</td><td>{w.reason}</td>
                <td><button onClick={() => open(w.id)}>Khám</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      ) : (
        <div className="card">
          <div className="person">
            {visit.profile.photo && <img className="photo" src={photoUrl(visit.profile.photo)} alt="" />}
            <div><h2>{visit.profile.fullName}</h2>{visit.profile.patientCode} · {visit.profile.birthDate} · Nhóm máu {visit.profile.bloodType}</div>
          </div>
          <label>Dị ứng, cách nhau bằng dấu phẩy<input value={visit.profile.allergies} onChange={note('allergies')} /></label>
          <label>Bệnh nền<input value={visit.profile.chronic} onChange={note('chronic')} /></label>
          <label>Chẩn đoán<textarea value={diagnosis} onChange={(e) => setDiagnosis(e.target.value)} /></label>
          <h3>Đơn thuốc</h3>
          {lines.map((l, i) => {
            const m = medicines.find((x) => x.id === l.medicineId);
            return (
              <div className="line" key={i}>
                <select value={l.medicineId} onChange={(e) => change(i, { medicineId: Number(e.target.value) })}>
                  {medicines.map((x) => <option key={x.id} value={x.id}>{x.name} ({money(x.price)}/{x.unit})</option>)}
                </select>
                <input type="number" min={1} max={500} value={l.quantity} onChange={(e) => change(i, { quantity: Number(e.target.value) })} />
                <input placeholder="Cách dùng" value={l.dosage} onChange={(e) => change(i, { dosage: e.target.value })} />
                <button type="button" className="plain" onClick={() => setLines(lines.filter((_, k) => k !== i))}>Xóa</button>
                {risky(m, visit.profile.allergies) && (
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
          <div className="actions">
            <button onClick={finish}>Hoàn tất khám</button>
            <button className="plain" onClick={() => setVisit(null)}>Quay lại</button>
          </div>
        </div>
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
import { api } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { useStation } from '../lib/StationPicker';

type Pending = { code: string; fullName: string; birthDate: string };
type Log = { id: number; time: string; actor: string; action: string; target: string | null; detail: string | null };
type Account = { username: string; fullName: string; role: string };

export function AdminCards() {
  const { stationId, picker } = useStation();
  const [pending, setPending] = useState<Pending[]>([]);
  const [command, setCommand] = useState<number | null>(null);
  const [message, setMessage] = useState('');
  const load = useCallback(() => {
    api.get<Pending[]>('/admin/pending-cards').then(setPending).catch((e) => setMessage(e.message));
  }, []);
  useEffect(load, [load]);

  async function act(path: string, patientCode: string, reason?: string) {
    setMessage('');
    try {
      const r = await api.post<{ commandId: number } | undefined>('/admin/cards/' + path, { patientCode, stationId, reason });
      if (r) setCommand(r.commandId);
      else setMessage('Đã mở khóa thẻ');
    } catch (e) {
      setMessage((e as Error).message);
    }
  }

  function existing(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const code = String(f.get('code')).trim().toUpperCase();
    const action = (e.nativeEvent as SubmitEvent).submitter?.getAttribute('value');
    if (action === 'unlock') act(`${code}/unlock`, code);
    else act(action!, code, String(f.get('reason')));
  }

  return (
    <section>
      <header className="bar"><h1>Quản lý thẻ</h1>{picker}</header>
      {message && <p className="notice" role="status">{message}</p>}
      <CommandBox id={command} onDone={load} />
      <div className="card">
        <h2>Chờ cấp thẻ</h2>
        <table>
          <tbody>
            {pending.map((p) => (
              <tr key={p.code}>
                <td>{p.code}</td><td>{p.fullName}</td><td>{p.birthDate}</td>
                <td><button onClick={() => act('issue', p.code)}>Cấp thẻ</button></td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <form className="card inline" onSubmit={existing}>
        <h2>Thẻ đã cấp</h2>
        <input name="code" placeholder="Mã bệnh nhân" required />
        <input name="reason" placeholder="Lý do (bắt buộc khi cấp lại, đặt lại PIN)" />
        <button value="reset-pin">Đặt lại PIN</button>
        <button value="issue">Cấp lại thẻ</button>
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
      setMessage(`Mật khẩu tạm của ${f.get('username')}: ${r.tempPassword}. Chỉ hiện một lần.`);
      form.reset();
      load();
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
        <button>Tạo tài khoản</button>
      </form>
      <table>
        <thead><tr><th>Tên đăng nhập</th><th>Họ tên</th><th>Vai trò</th></tr></thead>
        <tbody>{accounts.map((a) => <tr key={a.username}><td>{a.username}</td><td>{a.fullName}</td><td>{a.role}</td></tr>)}</tbody>
      </table>
      <h2>Nhật ký</h2>
      <table>
        <thead><tr><th>Lúc</th><th>Ai</th><th>Việc</th><th>Đối tượng</th><th>Chi tiết</th></tr></thead>
        <tbody>{logs.map((l) => <tr key={l.id}><td>{l.time}</td><td>{l.actor}</td><td>{l.action}</td><td>{l.target}</td><td>{l.detail}</td></tr>)}</tbody>
      </table>
    </section>
  );
}
```

`src/pages/Patient.tsx`:

```tsx
import { useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { photoUrl } from '../lib/photo';

type Profile = { patientCode: string; fullName: string; birthDate: string; hometown: string; insuranceNo: string | null; bloodType: string; allergies: string; chronic: string; photo: string | null };
type Visit = { id: number; date: string; doctor: string | null; reason: string; diagnosis: string; invoiceCode: string | null; total: number | null; invoiceStatus: string | null; drugs: { name: string; quantity: number; unit: string; dosage: string }[] };
type Wallet = { cardCode: string; cardStatus: string; balance: number; transactions: { code: string; type: string; amount: number; balance: number; time: string }[] };
const TYPE: Record<string, string> = { TOPUP: 'Nạp tiền', PAY: 'Thanh toán', REFUND: 'Hoàn tiền', TRANSFER: 'Chuyển từ thẻ cũ' };

/** Chỉ để xem. Muốn dùng tiền phải có thẻ và PIN ở quầy. */
export function Patient() {
  const [profile, setProfile] = useState<Profile | null>(null);
  const [visits, setVisits] = useState<Visit[]>([]);
  const [wallet, setWallet] = useState<Wallet | null>(null);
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

  return (
    <section>
      {message && <p className="notice" role="status">{message}</p>}
      {profile && (
        <div className="card person">
          {profile.photo && <img className="photo" src={photoUrl(profile.photo)} alt="" />}
          <div>
            <h1>{profile.fullName}</h1>
            <p>{profile.patientCode} · {profile.birthDate} · {profile.hometown}</p>
            <p>BHYT: {profile.insuranceNo ?? 'chưa có'} · Nhóm máu: {profile.bloodType === '?' ? 'chưa rõ' : profile.bloodType}</p>
            <p>Dị ứng: {profile.allergies || 'chưa ghi nhận'} · Bệnh nền: {profile.chronic || 'chưa ghi nhận'}</p>
          </div>
        </div>
      )}
      {wallet && (
        <div className="card">
          <header className="bar">
            <h2>Thẻ {wallet.cardCode}: {money(wallet.balance)}</h2>
            {wallet.cardStatus === 'ACTIVE' ? <button className="danger" onClick={lock}>Báo mất, khóa thẻ</button> : <b>Thẻ đang khóa</b>}
          </header>
          <table>
            <tbody>{wallet.transactions.map((t) => (
              <tr key={t.code}><td>{t.time}</td><td>{TYPE[t.type]}</td><td>{t.code}</td><td>{money(t.amount)}</td><td>còn {money(t.balance)}</td></tr>
            ))}</tbody>
          </table>
        </div>
      )}
      <h2>Lịch sử khám</h2>
      {visits.map((v) => (
        <article className="card" key={v.id}>
          <b>{v.date}</b> · {v.doctor ?? 'chưa khám'} · {v.reason}
          {v.diagnosis && <p>Chẩn đoán: {v.diagnosis}</p>}
          <ul>{v.drugs.map((d) => <li key={d.name}>{d.name}: {d.quantity} {d.unit}, {d.dosage}</li>)}</ul>
          {v.invoiceCode && <p>Hóa đơn {v.invoiceCode}: {money(v.total!)} ({v.invoiceStatus === 'PAID' ? 'đã trả' : 'chưa trả'})</p>}
        </article>
      ))}
    </section>
  );
}
```

Bệnh nhân không có nút nạp tiền, trả tiền hay đổi PIN. Đó là chủ ý: mật khẩu để xem, thẻ và PIN để dùng tiền.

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
