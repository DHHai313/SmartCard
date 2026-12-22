import { useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { CardRequests } from '../lib/CardRequests';
import { photoUrl } from '../lib/photo';

type Profile = { patientCode: string; fullName: string; birthDate: string; gender: string; hometown: string; insuranceNo: string | null; bloodType: string; phone: string; address: string; allergies: string; chronic: string; photo: string | null };
type Wallet = { cardCode: string; cardStatus: string; balance: number; transactions: { code: string; type: string; amount: number; balance: number; time: string }[] };
type Visit = { id: number; date: string; reason: string; diagnosis: string | null; doctor: string | null; invoiceCode: string | null; total: number | null; invoiceStatus: string | null; drugs: { name: string; quantity: number; unit: string; dosage: string }[] };

const gender: Record<string, string> = { NAM: 'Nam', NU: 'Nữ', KHAC: 'Khác' };
const cardStatus: Record<string, string> = { ACTIVE: 'Đang hoạt động', LOCKED: 'Đang bị khóa' };
const txType: Record<string, string> = { TOPUP: 'Nạp tiền', PAY: 'Thanh toán', REFUND: 'Hoàn tiền', TRANSFER: 'Chuyển từ thẻ cũ' };
const invoiceStatus: Record<string, string> = { PAID: 'Đã thanh toán', PROCESSING: 'Đang chờ thẻ xác nhận', UNPAID: 'Chưa thanh toán' };

function usePatientData() {
  const [profile, setProfile] = useState<Profile | null>(null);
  const [wallet, setWallet] = useState<Wallet | null>(null);
  const [visits, setVisits] = useState<Visit[]>([]);
  const [error, setError] = useState('');
  const load = useCallback(async () => {
    setError('');
    const [p, v, w] = await Promise.allSettled([
      api.get<Profile>('/me/profile'),
      api.get<Visit[]>('/me/visits'),
      api.get<Wallet>('/me/wallet'),
    ]);
    if (p.status === 'fulfilled') setProfile(p.value); else setError((p.reason as Error).message);
    if (v.status === 'fulfilled') setVisits(v.value); else if (p.status === 'fulfilled') setError((v.reason as Error).message);
    setWallet(w.status === 'fulfilled' ? w.value : null);
  }, []);
  useEffect(() => { load(); }, [load]);
  return { profile, wallet, visits, error, load };
}

function Heading({ eyebrow, title, description }: { eyebrow: string; title: string; description: string }) {
  return <div className="heading patient-heading"><div><p className="eyebrow">{eyebrow}</p><h1>{title}</h1><p>{description}</p></div></div>;
}

function ErrorMessage({ error }: { error: string }) { return error ? <p className="error" role="alert">{error}</p> : null; }

function DigitalCard({ profile, wallet, onLock }: { profile: Profile | null; wallet: Wallet | null; onLock: () => void }) {
  return <section className="digital-card" aria-label="Thẻ bệnh nhân số">
    <div className="digital-card-head"><span className="digital-card-title">THẺ BỆNH NHÂN SỐ</span><span className={wallet?.cardStatus === 'ACTIVE' ? 'pill' : wallet ? 'pill danger' : 'pill warn'}>{wallet ? (cardStatus[wallet.cardStatus] ?? wallet.cardStatus) : 'Chưa cấp thẻ'}</span></div>
    <p className="digital-card-name">{profile?.fullName ?? 'Bệnh nhân Smedicard'}</p>
    <p className="digital-card-sub">{wallet?.cardCode ?? 'Chưa có mã thẻ'} · {profile?.patientCode ?? '—'}</p>
    <div className="digital-card-foot"><div className="digital-card-balance"><span>Số dư ví trên thẻ</span><b>{wallet ? money(wallet.balance) : '—'}</b></div>{wallet?.cardStatus === 'ACTIVE' && <button type="button" className="danger" onClick={onLock}>Báo mất, khóa thẻ</button>}</div>
  </section>;
}

async function lockPatientCard(load: () => Promise<void>, setMessage: (value: string) => void, setError: (value: string) => void) {
  if (!window.confirm('Khóa thẻ ngay vì bị mất? Muốn mở lại bạn cần tới bệnh viện.')) return;
  setError('');
  try { await api.post('/me/card/lock'); setMessage('Đã khóa thẻ thành công. Liên hệ bệnh viện để mở khóa hoặc cấp lại thẻ.'); await load(); }
  catch (e) { setError((e as Error).message); }
}

export function PatientOverview() {
  const { profile, wallet, error, load } = usePatientData();
  const [message, setMessage] = useState('');
  const [actionError, setActionError] = useState('');
  return <><Heading eyebrow="CỔNG BỆNH NHÂN" title={profile ? `Chào, ${profile.fullName}` : 'Tổng quan của tôi'} description="Chọn một nội dung ở thanh điều hướng để xem riêng từng phần hồ sơ." />
    {(message || actionError) && <p className={message ? 'success' : 'error'} role={message ? 'status' : 'alert'}>{message || actionError}</p>}<ErrorMessage error={error}/>
    <DigitalCard profile={profile} wallet={wallet} onLock={() => lockPatientCard(load, setMessage, setActionError)} />
    <div className="patient-shortcuts" aria-label="Nội dung hồ sơ">
      <a className="shortcut-card" href="/me/profile"><b>Thông tin cá nhân</b><span>Hồ sơ hành chính, liên hệ, dị ứng và bệnh nền</span></a>
      <a className="shortcut-card" href="/me/wallet"><b>Ví và giao dịch</b><span>Số dư, lịch sử nạp tiền và thanh toán</span></a>
      <a className="shortcut-card" href="/me/visits"><b>Lịch sử khám</b><span>Chẩn đoán, bác sĩ, đơn thuốc và hóa đơn</span></a>
      <a className="shortcut-card" href="/me/pin"><b>Xác nhận PIN</b><span>Đọc thẻ hoặc xác nhận giao dịch trên web</span></a>
    </div></>;
}

export function PatientProfile() {
  const { profile, error } = usePatientData();
  return <><Heading eyebrow="HỒ SƠ CÁ NHÂN" title="Thông tin cá nhân" description="Thông tin định danh và y tế đang được lưu trong hồ sơ của bạn."/><ErrorMessage error={error}/>
    <section className="card">{!profile ? <p>Đang tải hồ sơ…</p> : <div className="person-box patient-profile-box">{profile.photo && <img className="photo" src={photoUrl(profile.photo)} alt="Ảnh đại diện"/>}<div className="details person-body">
      <p><b>Mã bệnh nhân</b>{profile.patientCode}</p><p><b>Họ tên</b>{profile.fullName}</p><p><b>Ngày sinh</b>{profile.birthDate}</p><p><b>Giới tính</b>{gender[profile.gender] ?? profile.gender}</p><p><b>Nhóm máu</b>{profile.bloodType === '?' ? 'Chưa rõ' : profile.bloodType}</p><p><b>Quê quán</b>{profile.hometown}</p><p><b>BHYT</b>{profile.insuranceNo || 'Chưa cập nhật'}</p><p><b>Điện thoại</b>{profile.phone}</p><p><b>Địa chỉ</b>{profile.address || 'Chưa cập nhật'}</p><p><b>Dị ứng</b>{profile.allergies || 'Chưa ghi nhận'}</p><p><b>Bệnh nền</b>{profile.chronic || 'Chưa ghi nhận'}</p>
    </div></div>}</section></>;
}

export function PatientWallet() {
  const { wallet, error } = usePatientData();
  return <><Heading eyebrow="VÍ TRÊN THẺ" title="Ví và giao dịch" description="Theo dõi số dư và các giao dịch đã thực hiện trên thẻ bệnh nhân."/><ErrorMessage error={error}/>
    <section className="card wallet-summary"><h2>Số dư hiện tại</h2><strong>{wallet ? money(wallet.balance) : '—'}</strong><span>{wallet?.cardCode ?? 'Chưa được cấp thẻ'}</span></section>
    <section className="card"><h2>Lịch sử giao dịch</h2>{!wallet ? <p>Bạn chưa được cấp thẻ. Vui lòng liên hệ quầy tiếp nhận bệnh viện.</p> : wallet.transactions.length === 0 ? <p>Chưa có giao dịch nào trên thẻ.</p> : <div className="scroll"><table><thead><tr><th>Thời gian</th><th>Mã giao dịch</th><th>Loại</th><th>Số tiền</th><th>Số dư sau</th></tr></thead><tbody>{wallet.transactions.map((tx) => <tr key={tx.code}><td>{tx.time}</td><td>{tx.code}</td><td>{txType[tx.type] ?? tx.type}</td><td>{money(tx.amount)}</td><td>{money(tx.balance)}</td></tr>)}</tbody></table></div>}</section></>;
}

export function PatientVisits() {
  const { visits, error } = usePatientData();
  return <><Heading eyebrow="LỊCH SỬ Y TẾ" title="Lịch sử khám bệnh" description="Xem lại các lượt khám, chẩn đoán, đơn thuốc và hóa đơn của bạn."/><ErrorMessage error={error}/><section className="card">{visits.length === 0 ? <p>Chưa có lịch sử khám bệnh.</p> : visits.map((v) => <article className="visit" key={v.id}><div><b>{v.date} · {v.reason}</b><small>Bác sĩ: {v.doctor || 'Đang chờ khám'}</small></div>{v.diagnosis && <p>Chẩn đoán: {v.diagnosis}</p>}{v.drugs?.length > 0 && <ul>{v.drugs.map((d, i) => <li key={i}>{d.name}: {d.quantity} {d.unit} — {d.dosage}</li>)}</ul>}{v.invoiceCode && v.total != null && <small>Hóa đơn {v.invoiceCode}: <b>{money(v.total)}</b> · {invoiceStatus[v.invoiceStatus ?? ''] ?? v.invoiceStatus}</small>}</article>)}</section></>;
}

export function PatientPin() {
  const { wallet, error, load } = usePatientData();
  return <><Heading eyebrow="THAO TÁC THẺ" title="Xác nhận PIN" description="Đọc hồ sơ hoặc xác nhận giao dịch bằng PIN trên thẻ bệnh nhân."/><ErrorMessage error={error}/><CardRequests hasActiveCard={wallet?.cardStatus === 'ACTIVE'} onCompleted={load}/></>;
}
