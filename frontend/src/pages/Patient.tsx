import { useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { CardRequests } from '../lib/CardRequests';
import { photoUrl } from '../lib/photo';

type Profile = {
  patientCode: string;
  fullName: string;
  birthDate: string;
  gender: string;
  hometown: string;
  insuranceNo: string | null;
  bloodType: string;
  phone: string;
  address: string;
  allergies: string;
  chronic: string;
  photo: string | null;
};

type Wallet = {
  cardCode: string;
  cardStatus: string;
  balance: number;
  transactions: { code: string; type: string; amount: number; balance: number; time: string }[];
};

type Visit = {
  id: number;
  date: string;
  reason: string;
  diagnosis: string | null;
  doctor: string | null;
  invoiceCode: string | null;
  total: number | null;
  invoiceStatus: string | null;
  drugs: { name: string; quantity: number; unit: string; dosage: string }[];
};

const GENDER_LABEL: Record<string, string> = { NAM: 'Nam', NU: 'Nữ', KHAC: 'Khác' };
const CARD_STATUS: Record<string, string> = { ACTIVE: 'Đang hoạt động', LOCKED: 'Đang bị khóa' };
const TX_TYPE: Record<string, string> = {
  TOPUP: 'Nạp tiền',
  PAY: 'Thanh toán',
  REFUND: 'Hoàn tiền',
  TRANSFER: 'Chuyển từ thẻ cũ',
};
const INVOICE_STATUS: Record<string, string> = {
  PAID: 'Đã thanh toán',
  PROCESSING: 'Đang chờ thẻ xác nhận',
  UNPAID: 'Chưa thanh toán',
};

/** Chỉ để xem và tự khóa thẻ khi mất. Mọi giao dịch tiền bắt buộc dùng thẻ + PIN tại quầy. */
export function Patient() {
  const [profile, setProfile] = useState<Profile | null>(null);
  const [wallet, setWallet] = useState<Wallet | null>(null);
  const [visits, setVisits] = useState<Visit[]>([]);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    setError('');
    const [pRes, vRes, wRes] = await Promise.allSettled([
      api.get<Profile>('/me/profile'),
      api.get<Visit[]>('/me/visits'),
      api.get<Wallet>('/me/wallet'),
    ]);

    if (pRes.status === 'fulfilled') setProfile(pRes.value);
    else setError((pRes.reason as Error).message);

    if (vRes.status === 'fulfilled') setVisits(vRes.value);
    else if (pRes.status === 'fulfilled') setError((vRes.reason as Error).message);

    // Chưa được cấp thẻ thì /me/wallet trả 404 — đây là trạng thái bình thường
    if (wRes.status === 'fulfilled') setWallet(wRes.value);
    else setWallet(null);
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  async function lockCard() {
    if (!window.confirm('Khóa thẻ ngay vì bị mất? Muốn mở lại bạn cần tới bệnh viện.')) return;
    setError('');
    setMessage('');
    try {
      await api.post('/me/card/lock');
      setMessage('Đã khóa thẻ thành công. Liên hệ bệnh viện để mở khóa hoặc cấp lại thẻ.');
      await load();
    } catch (e) {
      setError((e as Error).message);
    }
  }

  return (
    <>
      <div className="heading">
        <div>
          <h1>{profile ? `Chào, ${profile.fullName}` : 'Hồ sơ của tôi'}</h1>
          <p>Thẻ bệnh nhân số, số dư ví và lịch sử khám của bạn.</p>
        </div>
      </div>

      {message && (
        <p className="success" role="status">
          {message}
        </p>
      )}
      {error && (
        <p className="error" role="alert">
          {error}
        </p>
      )}

      <section className="digital-card" aria-label="Thẻ bệnh nhân số">
        <div className="digital-card-head">
          <span className="digital-card-title">THẺ BỆNH NHÂN SỐ</span>
          <span className={wallet?.cardStatus === 'ACTIVE' ? 'pill' : wallet ? 'pill danger' : 'pill warn'}>
            {wallet ? (CARD_STATUS[wallet.cardStatus] ?? wallet.cardStatus) : 'Chưa cấp thẻ'}
          </span>
        </div>
        <p className="digital-card-name">{profile?.fullName ?? 'Bệnh nhân Smedicard'}</p>
        <p className="digital-card-sub">
          {wallet?.cardCode ?? 'Chưa có mã thẻ'} · {profile?.patientCode ?? '—'}
        </p>
        <div className="digital-card-foot">
          <div className="digital-card-balance">
            <span>Số dư ví trên thẻ</span>
            <b>{wallet ? money(wallet.balance) : '—'}</b>
          </div>
          {wallet?.cardStatus === 'ACTIVE' && (
            <button type="button" className="danger" onClick={lockCard}>
              Báo mất, khóa thẻ
            </button>
          )}
        </div>
      </section>

      <CardRequests hasActiveCard={wallet?.cardStatus === 'ACTIVE'} onCompleted={load} />

      {profile && (
        <section className="card">
          <h2>Thông tin cá nhân</h2>
          <div className="person-box">
            {profile.photo && <img className="photo" src={photoUrl(profile.photo)} alt="Ảnh đại diện" />}
            <div className="details person-body">
              <p>
                <b>Mã bệnh nhân</b>
                {profile.patientCode}
              </p>
              <p>
                <b>Họ tên</b>
                {profile.fullName}
              </p>
              <p>
                <b>Ngày sinh</b>
                {profile.birthDate}
              </p>
              <p>
                <b>Giới tính</b>
                {GENDER_LABEL[profile.gender] ?? profile.gender}
              </p>
              <p>
                <b>Nhóm máu</b>
                {profile.bloodType === '?' ? 'Chưa rõ' : profile.bloodType}
              </p>
              <p>
                <b>Quê quán</b>
                {profile.hometown}
              </p>
              <p>
                <b>BHYT</b>
                {profile.insuranceNo || 'Chưa cập nhật'}
              </p>
              <p>
                <b>Điện thoại</b>
                {profile.phone}
              </p>
              <p>
                <b>Địa chỉ</b>
                {profile.address || 'Chưa cập nhật'}
              </p>
              <p>
                <b>Dị ứng</b>
                {profile.allergies || 'Chưa ghi nhận'}
              </p>
              <p>
                <b>Bệnh nền</b>
                {profile.chronic || 'Chưa ghi nhận'}
              </p>
            </div>
          </div>
        </section>
      )}

      <section className="card">
        <h2>Lịch sử giao dịch ví thẻ</h2>
        {!wallet ? (
          <p>Bạn chưa được cấp thẻ. Vui lòng liên hệ quầy tiếp nhận bệnh viện.</p>
        ) : wallet.transactions.length > 0 ? (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Thời gian</th>
                  <th>Mã giao dịch</th>
                  <th>Loại</th>
                  <th>Số tiền</th>
                  <th>Số dư sau</th>
                </tr>
              </thead>
              <tbody>
                {wallet.transactions.map((tx) => (
                  <tr key={tx.code}>
                    <td>{tx.time}</td>
                    <td>{tx.code}</td>
                    <td>{TX_TYPE[tx.type] ?? tx.type}</td>
                    <td>{money(tx.amount)}</td>
                    <td>{money(tx.balance)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        ) : (
          <p>Chưa có giao dịch nào trên thẻ.</p>
        )}
      </section>

      <section className="card">
        <h2>Lịch sử khám bệnh</h2>
        {visits.length > 0 ? (
          visits.map((v) => (
            <article className="visit" key={v.id}>
              <div>
                <b>
                  {v.date} · {v.reason}
                </b>
                <small>Bác sĩ: {v.doctor || 'Đang chờ khám'}</small>
              </div>
              {v.diagnosis && <p>Chẩn đoán: {v.diagnosis}</p>}
              {v.drugs?.length > 0 && (
                <ul>
                  {v.drugs.map((d, j) => (
                    <li key={j}>
                      {d.name}: {d.quantity} {d.unit} — {d.dosage}
                    </li>
                  ))}
                </ul>
              )}
              {v.invoiceCode && v.total != null && (
                <small>
                  Hóa đơn {v.invoiceCode}: <b>{money(v.total)}</b> ·{' '}
                  {INVOICE_STATUS[v.invoiceStatus ?? ''] ?? v.invoiceStatus}
                </small>
              )}
            </article>
          ))
        ) : (
          <p>Chưa có lịch sử khám bệnh.</p>
        )}
      </section>
    </>
  );
}
