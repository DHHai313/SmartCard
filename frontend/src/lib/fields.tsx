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

/** Nút sao chép nhanh mật khẩu tạm hoặc mã bệnh nhân. */
export function CopyButton({ value, label = 'Sao chép' }: { value: string; label?: string }) {
  const [copied, setCopied] = useState(false);
  return (
    <button
      type="button"
      className="secondary"
      onClick={async () => {
        try {
          await navigator.clipboard.writeText(value);
          setCopied(true);
          window.setTimeout(() => setCopied(false), 1800);
        } catch {
          // trình duyệt không cho truy cập clipboard
        }
      }}
    >
      {copied ? 'Đã sao chép' : label}
    </button>
  );
}
