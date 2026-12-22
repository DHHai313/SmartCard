import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, money } from './api';
import { isWeakPin, onlyPin, PIN_ACTION_CHANGE, PIN_ACTION_UNLOCK, sealPin } from './cardPin';
import { PasswordInput } from './fields';
import { photoUrl } from './photo';

export type PinRequestItem = {
  id: number;
  kind: string;
  amount: number;
  code: string | null;
  note: string | null;
  station: string;
  cardCode: string;
  nonce: string;
  pinKey: string | null;
  seconds: number;
  lines?: { name: string; quantity: number; price: number }[];
};

type Station = { id: number; name: string };
type SelfStatus = {
  id: number;
  kind: string;
  status: string;
  note: string | null;
  card?: {
    balance?: number;
    profile?: {
      patientCode: string;
      fullName: string;
      birthDate: string;
      hometown: string;
      bloodType: string;
      allergies: string;
      chronic: string;
      photo: string | null;
    };
  };
};

const KIND_LABEL: Record<string, string> = {
  TOPUP: 'Nạp tiền vào thẻ',
  PAY: 'Thanh toán viện phí',
  REFUND: 'Hoàn tiền mặt',
  TRANSFER: 'Chuyển số dư từ thẻ cũ',
  VIEW: 'Đọc hồ sơ trong thẻ',
  CHANGE_PIN: 'Đổi mã PIN thẻ',
};

type Props = {
  hasActiveCard: boolean;
  onCompleted?: () => void;
};

/**
 * Khung nhận yêu cầu nhập PIN trên web bệnh nhân (mã hóa RSA-OAEP SHA-256 ngay trên trình duyệt)
 * và thao tác bệnh nhân tự yêu cầu đọc hồ sơ trong thẻ (VIEW) / đổi PIN (CHANGE_PIN).
 */
export function CardRequests({ hasActiveCard, onCompleted }: Props) {
  const [supported, setSupported] = useState(true);
  const [requests, setRequests] = useState<PinRequestItem[]>([]);
  const [stations, setStations] = useState<Station[]>([]);
  const [stationId, setStationId] = useState(0);
  const [selfCmdId, setSelfCmdId] = useState<number | null>(null);
  const [selfStatus, setSelfStatus] = useState<SelfStatus | null>(null);

  const [pin, setPin] = useState('');
  const [newPin, setNewPin] = useState('');
  const [confirmPin, setConfirmPin] = useState('');
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  useEffect(() => {
    if (!hasActiveCard) return;
    api
      .get<Station[]>('/me/stations')
      .then((list) => {
        setStations(list);
        setStationId((old) => (list.some((s) => s.id === old) ? old : (list[0]?.id ?? 0)));
      })
      .catch(() => setStations([]));
  }, [hasActiveCard]);

  const poll = useCallback(async () => {
    if (!hasActiveCard || !supported) return;
    try {
      const list = await api.get<PinRequestItem[]>('/me/requests');
      setRequests(list);
    } catch (e) {
      const msg = (e as Error).message;
      if (msg.includes('404') || msg.includes('Không tìm thấy')) {
        setSupported(false);
      }
    }
  }, [hasActiveCard, supported]);

  useEffect(() => {
    if (!hasActiveCard || !supported) return;
    poll();
    const t = window.setInterval(poll, 2000);
    return () => clearInterval(t);
  }, [hasActiveCard, supported, poll]);

  useEffect(() => {
    if (!selfCmdId) return;
    let stopped = false;
    let timer = 0;
    const ask = async () => {
      try {
        const s = await api.get<SelfStatus>(`/me/card/requests/${selfCmdId}`);
        if (stopped) return;
        setSelfStatus(s);
        if (s.status !== 'PENDING' && s.status !== 'CLAIMED') {
          if (s.status === 'DONE' && s.kind === 'CHANGE_PIN') {
            setMessage('Đã đổi mã PIN thẻ thành công.');
          }
          onCompleted?.();
          return;
        }
      } catch {
        // thử lại ở nhịp sau
      }
      if (!stopped) timer = window.setTimeout(ask, 1500);
    };
    ask();
    return () => {
      stopped = true;
      clearTimeout(timer);
    };
  }, [selfCmdId, onCompleted]);

  const active = requests[0] ?? null;

  useEffect(() => {
    setPin('');
    setNewPin('');
    setConfirmPin('');
    setError('');
  }, [active?.id, active?.nonce]);

  async function requestSelfAction(kind: 'VIEW' | 'CHANGE_PIN') {
    if (!stationId) {
      setError('Chưa có quầy trạm thẻ nào đang hoạt động.');
      return;
    }
    setBusy(true);
    setError('');
    setMessage('');
    setSelfStatus(null);
    try {
      const r = await api.post<{ commandId: number }>('/me/card/requests', { kind, stationId });
      setSelfCmdId(r.commandId);
      setMessage(
        kind === 'VIEW'
          ? 'Đã gửi yêu cầu đọc hồ sơ trong thẻ. Đặt thẻ lên đầu đọc và nhập PIN khi khung xác nhận hiện ra.'
          : 'Đã gửi yêu cầu đổi PIN. Đặt thẻ lên đầu đọc và nhập PIN cũ/mới khi khung xác nhận hiện ra.',
      );
      await poll();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function submitPin(e: FormEvent) {
    e.preventDefault();
    if (!active) return;
    setError('');
    setMessage('');

    if (!active.pinKey) {
      setError('Thẻ được cấp trước khi có chức năng nhập PIN trên web. Vui lòng nhập tại quầy hoặc cấp lại thẻ.');
      return;
    }
    if (!/^\d{6}$/.test(pin)) {
      setError('Mã PIN phải gồm đúng 6 chữ số.');
      return;
    }
    const isChange = active.kind === 'CHANGE_PIN';
    if (isChange) {
      if (isWeakPin(newPin)) {
        setError('PIN mới phải gồm 6 chữ số, không được dùng 123456, 6 số giống nhau hoặc dãy liên tiếp.');
        return;
      }
      if (newPin !== confirmPin) {
        setError('Hai lần nhập PIN mới không giống nhau.');
        return;
      }
      if (newPin === pin) {
        setError('PIN mới phải khác PIN hiện tại.');
        return;
      }
    }

    setBusy(true);
    try {
      const cipher = await sealPin(
        active.pinKey,
        active.nonce,
        isChange ? PIN_ACTION_CHANGE : PIN_ACTION_UNLOCK,
        pin,
        isChange ? newPin : null,
        active.amount ?? 0,
        active.code ?? null,
      );
      await api.post(`/me/requests/${active.id}/pin`, { cipher });
      setPin('');
      setNewPin('');
      setConfirmPin('');
      setMessage('Đã gửi bản mã PIN (256 byte) tới trạm thẻ. Đang chờ thẻ hoàn tất…');
      await poll();
      onCompleted?.();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function rejectRequest() {
    if (!active) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await api.post(`/me/requests/${active.id}/reject`);
      setMessage('Đã từ chối yêu cầu giao dịch.');
      await poll();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  if (!hasActiveCard || !supported) return null;

  return (
    <>
      {active && (
        <section className="pin-request" aria-live="polite">
          <h2>Yêu cầu xác nhận PIN tại {active.station}</h2>
          <p>
            <b>{KIND_LABEL[active.kind] ?? active.kind}</b> · Thẻ <b>{active.cardCode}</b>
            {active.code && <> · Mã {active.code}</>} · Còn {active.seconds}s
          </p>
          {active.amount > 0 && (
            <p>
              Số tiền: <b>{money(active.amount)}</b>
            </p>
          )}
          {active.lines && active.lines.length > 0 && (
            <ul>
              {active.lines.map((l, i) => (
                <li key={i}>
                  {l.name} × {l.quantity}: {money(l.price * l.quantity)}
                </li>
              ))}
            </ul>
          )}
          {active.note && (
            <p className="error" role="alert">
              {active.note}
            </p>
          )}
          {error && (
            <p className="error" role="alert">
              {error}
            </p>
          )}

          <form onSubmit={submitPin}>
            <label>
              Mã PIN hiện tại (đúng 6 chữ số)
              <PasswordInput
                inputMode="numeric"
                maxLength={6}
                pattern="\d{6}"
                value={pin}
                onChange={(e) => setPin(onlyPin(e.target.value))}
                required
              />
            </label>
            {active.kind === 'CHANGE_PIN' && (
              <div className="form-grid">
                <label>
                  PIN mới (6 chữ số)
                  <PasswordInput
                    inputMode="numeric"
                    maxLength={6}
                    pattern="\d{6}"
                    value={newPin}
                    onChange={(e) => setNewPin(onlyPin(e.target.value))}
                    required
                  />
                </label>
                <label>
                  Nhập lại PIN mới
                  <PasswordInput
                    inputMode="numeric"
                    maxLength={6}
                    pattern="\d{6}"
                    value={confirmPin}
                    onChange={(e) => setConfirmPin(onlyPin(e.target.value))}
                    required
                  />
                </label>
              </div>
            )}
            <div className="actions">
              <button type="submit" disabled={busy || pin.length !== 6}>
                {busy ? 'Đang mã hóa & gửi…' : 'Xác nhận giao dịch'}
              </button>
              <button type="button" className="danger" disabled={busy} onClick={rejectRequest}>
                Từ chối
              </button>
            </div>
          </form>
        </section>
      )}

      {message && (
        <p className="success" role="status">
          {message}
        </p>
      )}
      {!active && error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}

      {stations.length > 0 && (
        <section className="card">
          <h2>Dùng thẻ trên web</h2>
          <p className="context">
            Đặt thẻ lên đầu đọc tại quầy rồi chọn thao tác. PIN được mã hóa RSA-OAEP 256 byte ngay trên trình duyệt.
          </p>
          <div className="inline">
            <select
              aria-label="Chọn quầy"
              value={stationId}
              onChange={(e) => setStationId(Number(e.target.value))}
              style={{ width: 'auto', minWidth: 160 }}
            >
              {stations.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </select>
            <button type="button" className="secondary" disabled={busy} onClick={() => requestSelfAction('VIEW')}>
              Đọc hồ sơ trong thẻ
            </button>
            <button
              type="button"
              className="secondary"
              disabled={busy}
              onClick={() => requestSelfAction('CHANGE_PIN')}
            >
              Đổi mã PIN
            </button>
          </div>

          {selfStatus?.card?.profile && (
            <div className="person-box">
              {selfStatus.card.profile.photo && (
                <img className="photo" src={photoUrl(selfStatus.card.profile.photo)} alt="Ảnh trong chip" />
              )}
              <div className="person-body">
                <b>Dữ liệu đọc trực tiếp từ chip thẻ:</b>
                <p>
                  {selfStatus.card.profile.fullName} ({selfStatus.card.profile.patientCode}) · Sinh{' '}
                  {selfStatus.card.profile.birthDate} · Nhóm máu {selfStatus.card.profile.bloodType}
                </p>
                <p>
                  Dị ứng: {selfStatus.card.profile.allergies || 'chưa ghi nhận'} · Bệnh nền:{' '}
                  {selfStatus.card.profile.chronic || 'chưa ghi nhận'}
                </p>
                {selfStatus.card.balance != null && (
                  <p>
                    Số dư trong chip: <b>{money(selfStatus.card.balance)}</b>
                  </p>
                )}
              </div>
            </div>
          )}
        </section>
      )}
    </>
  );
}
