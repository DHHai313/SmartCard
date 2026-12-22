import { useEffect, useRef, useState } from 'react';
import { api } from './api';
import { CommandStatus, useCommand } from './useCommand';

const STATUS_TEXT: Record<CommandStatus['status'], string> = {
  PENDING: 'Đang chờ bệnh nhân xác nhận ở máy đọc thẻ…',
  CLAIMED: 'Thẻ đang xử lý. Nếu chờ lâu, mời bệnh nhân cắm lại thẻ và bấm "Xem thẻ của tôi".',
  DONE: 'Đã hoàn tất.',
  FAILED: 'Không thành công.',
  EXPIRED: 'Quá 2 phút chưa có ai xác nhận.',
};

const KIND_TEXT: Record<string, string> = {
  ISSUE: 'Cấp thẻ',
  RESET_PIN: 'Đặt lại PIN',
  CHECK_IN: 'Đọc thẻ tiếp nhận',
  TOPUP: 'Nạp tiền',
  PAY: 'Thanh toán',
  REFUND: 'Hoàn tiền',
  TRANSFER: 'Chuyển số dư',
};

const RESENDABLE = new Set(['TOPUP', 'REFUND', 'TRANSFER']);

type Props = {
  id: number | null;
  canResend?: boolean;
  onDone?: (c: CommandStatus) => void;
  onSettled?: (c: CommandStatus) => void;
  onResent?: (newId: number) => void;
};

/** Khung hiện tiến độ một lệnh gửi tới trạm thẻ, kèm nút gửi lại nếu lệnh tiền thất bại/hết hạn. */
export function CommandBox({ id, canResend, onDone, onSettled, onResent }: Props) {
  const { command, pollError } = useCommand(id);
  const [resending, setResending] = useState(false);
  const [actionError, setActionError] = useState('');
  const settledIdRef = useRef<number | null>(null);

  useEffect(() => {
    setActionError('');
  }, [id]);

  useEffect(() => {
    if (!command) return;
    if (command.status !== 'PENDING' && command.status !== 'CLAIMED' && settledIdRef.current !== command.id) {
      settledIdRef.current = command.id;
      onSettled?.(command);
      if (command.status === 'DONE') onDone?.(command);
    }
  }, [command, onDone, onSettled]);

  if (!id) return null;

  const showResend =
    canResend &&
    !!command &&
    (command.status === 'FAILED' || command.status === 'EXPIRED') &&
    RESENDABLE.has(command.kind);

  async function resend() {
    if (!command) return;
    setResending(true);
    setActionError('');
    try {
      const r = await api.post<{ commandId: number }>(`/staff/commands/${command.id}/resend`);
      onResent?.(r.commandId);
    } catch (e) {
      setActionError((e as Error).message);
    } finally {
      setResending(false);
    }
  }

  async function simulate(action: 'accept' | 'reject') {
    setActionError('');
    try {
      await api.post(`/demo/station/${id}`, { action });
    } catch (e) {
      setActionError((e as Error).message);
    }
  }

  const cls = command ? `command ${command.status.toLowerCase()}` : 'command pending';

  return (
    <div className={cls} role="status">
      <div>
        <b>Lệnh #{id}</b>
        {command && <> · {KIND_TEXT[command.kind] ?? command.kind}</>}
        {command?.code && <> ({command.code})</>}
        {' — '}
        {command ? STATUS_TEXT[command.status] : 'Đang lấy trạng thái…'}
        {command?.note && <> ({command.note})</>}
      </div>
      {pollError && <p className="error">{pollError}</p>}
      {actionError && <p className="error">{actionError}</p>}
      {showResend && (
        <div className="actions">
          <button type="button" disabled={resending} onClick={resend}>
            {resending ? 'Đang gửi lại…' : 'Gửi lại lệnh (giữ nguyên mã)'}
          </button>
        </div>
      )}
      {import.meta.env.VITE_DEMO && command?.status === 'PENDING' && (
        <div className="actions">
          <span>Trạm giả lập:</span>
          <button type="button" onClick={() => simulate('accept')}>Xác nhận</button>
          <button type="button" className="secondary" onClick={() => simulate('reject')}>Từ chối</button>
        </div>
      )}
    </div>
  );
}
