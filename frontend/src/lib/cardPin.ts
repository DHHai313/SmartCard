/** Đóng khối 41 byte và mã hóa PIN bằng RSA-OAEP (SHA-256) ngay trên trình duyệt. */

export const PIN_ACTION_UNLOCK = 1;
export const PIN_ACTION_CHANGE = 2;

export function onlyPin(s: string): string {
  return s.replace(/\D/g, '').slice(0, 6);
}

/** Kiểm tra PIN yếu: không đủ 6 số, trùng 6 số (111111), dãy tăng/giảm liên tiếp (123456, 654321). */
export function isWeakPin(pin: string): boolean {
  if (!/^\d{6}$/.test(pin)) return true;
  if (pin === '123456') return true;
  if (/^(\d)\1{5}$/.test(pin)) return true;
  let asc = true;
  let desc = true;
  for (let i = 1; i < 6; i++) {
    const diff = pin.charCodeAt(i) - pin.charCodeAt(i - 1);
    if (diff !== 1) asc = false;
    if (diff !== -1) desc = false;
  }
  return asc || desc;
}

export function fromBase64(b64: string): Uint8Array {
  const bin = atob(b64);
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}

export function toBase64(bytes: Uint8Array): string {
  let bin = '';
  for (let i = 0; i < bytes.length; i++) bin += String.fromCharCode(bytes[i]);
  return btoa(bin);
}

function toBase64Url(bytes: Uint8Array): string {
  return toBase64(bytes).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');
}

/**
 * Tạo khối 41 byte theo hợp đồng 09-PIN-TREN-WEB / 10-BAN-GIAO:
 *   0..1   "PN"
 *   2..17  nonce 16 byte
 *   18     action (1 mở khóa, 2 đổi PIN)
 *   19..24 PIN 6 số ASCII
 *   25..30 PIN mới 6 số ASCII (hoặc 0 nếu action = 1)
 *   31..32 amount (nghìn đồng, big-endian 2 byte)
 *   33..40 code 8 ký tự ASCII (hoặc 0 nếu null)
 */
export function block(
  nonce: Uint8Array,
  action: 1 | 2,
  pin: string,
  newPin: string | null,
  amount: number,
  code: string | null,
): Uint8Array {
  if (nonce.length !== 16) throw new Error('Số ngẫu nhiên phải đúng 16 byte');
  if (!/^\d{6}$/.test(pin)) throw new Error('PIN phải gồm đúng 6 chữ số');
  if (action === PIN_ACTION_CHANGE && (!newPin || !/^\d{6}$/.test(newPin))) {
    throw new Error('PIN mới phải gồm đúng 6 chữ số');
  }
  if (amount < 0 || amount > 0xffff) throw new Error('Số tiền không hợp lệ');
  if (code && code.length !== 8) throw new Error('Mã lệnh phải đúng 8 ký tự');

  const out = new Uint8Array(41);
  out[0] = 0x50; // 'P'
  out[1] = 0x4e; // 'N'
  out.set(nonce, 2);
  out[18] = action;
  for (let i = 0; i < 6; i++) out[19 + i] = pin.charCodeAt(i);
  if (action === PIN_ACTION_CHANGE && newPin) {
    for (let i = 0; i < 6; i++) out[25 + i] = newPin.charCodeAt(i);
  }
  out[31] = (amount >> 8) & 0xff;
  out[32] = amount & 0xff;
  if (code) {
    for (let i = 0; i < 8; i++) out[33 + i] = code.charCodeAt(i);
  }
  return out;
}

/** Mã hóa khối PIN bằng RSA-OAEP (SHA-256) với khóa công khai 256 byte của chip, trả Base64 (256 byte). */
export async function sealPin(
  pinKeyBase64: string,
  nonceBase64: string,
  action: 1 | 2,
  pin: string,
  newPin: string | null,
  amount: number,
  code: string | null,
): Promise<string> {
  if (!globalThis.crypto?.subtle) {
    throw new Error('Trình duyệt chỉ cho mã hóa PIN khi mở trang bằng localhost hoặc HTTPS');
  }
  const rawKey = fromBase64(pinKeyBase64);
  let start = 0;
  while (start < rawKey.length - 1 && rawKey[start] === 0) start++;
  const modulus = rawKey.subarray(start);

  const publicKey = await crypto.subtle.importKey(
    'jwk',
    { kty: 'RSA', n: toBase64Url(modulus), e: 'AQAB', alg: 'RSA-OAEP-256', ext: true },
    { name: 'RSA-OAEP', hash: 'SHA-256' },
    false,
    ['encrypt'],
  );

  const payload = block(fromBase64(nonceBase64), action, pin, newPin, amount, code);
  const cipherBuf = await crypto.subtle.encrypt(
    { name: 'RSA-OAEP' },
    publicKey,
    payload as BufferSource,
  );
  const cipherBytes = new Uint8Array(cipherBuf);
  if (cipherBytes.length !== 256) {
    throw new Error('Bản mã PIN không đúng 256 byte');
  }
  return toBase64(cipherBytes);
}
