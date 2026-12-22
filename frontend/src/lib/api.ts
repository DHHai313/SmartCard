export type Role = 'ADMIN' | 'STAFF' | 'DOCTOR' | 'PATIENT';
export type Session = { token: string; username: string; role: Role; mustChangePassword: boolean };

const KEY = 'session';

export function getSession(): Session | null {
  const raw = sessionStorage.getItem(KEY);
  if (!raw) return null;
  try {
    return JSON.parse(raw) as Session;
  } catch {
    sessionStorage.removeItem(KEY);
    return null;
  }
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
    throw new Error('Phiên đăng nhập đã hết hạn');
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
