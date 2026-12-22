import { FormEvent, useCallback, useEffect, useState } from 'react';
import { api, money } from '../lib/api';
import { photoUrl } from '../lib/photo';

type Waiting = { id: number; code: string; fullName: string; reason: string; time: string };
type Medicine = { id: number; name: string; unit: string; price: number; allergyGroup: string | null };
type Profile = {
  patientCode: string;
  fullName: string;
  birthDate: string;
  gender: string;
  bloodType: string;
  allergies: string;
  chronic: string;
  photo: string | null;
};
type DrugLine = { medicineId: number; quantity: number; dosage: string; overrideReason: string };

const EXAM_FEE = 150; // 150.000 đ, khớp VisitService.EXAM_FEE
const GENDER_LABEL: Record<string, string> = { NAM: 'Nam', NU: 'Nữ', KHAC: 'Khác' };

function isAllergyConflict(medicine: Medicine | undefined, allergiesText: string): boolean {
  if (!medicine?.allergyGroup) return false;
  const group = medicine.allergyGroup.toLowerCase();
  return allergiesText
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .some((a) => a === group);
}

export function Doctor() {
  const [waiting, setWaiting] = useState<Waiting[]>([]);
  const [medicines, setMedicines] = useState<Medicine[]>([]);
  const [visit, setVisit] = useState<{ item: Waiting; profile: Profile } | null>(null);
  const [allergies, setAllergies] = useState('');
  const [chronic, setChronic] = useState('');
  const [diagnosis, setDiagnosis] = useState('');
  const [lines, setLines] = useState<DrugLine[]>([]);
  const [message, setMessage] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const loadWaiting = useCallback(async () => {
    try {
      setWaiting(await api.get<Waiting[]>('/doctor/waiting'));
    } catch (e) {
      setError((e as Error).message);
    }
  }, []);

  useEffect(() => {
    loadWaiting();
    api
      .get<Medicine[]>('/doctor/medicines')
      .then(setMedicines)
      .catch((e) => setError((e as Error).message));
  }, [loadWaiting]);

  async function openVisit(item: Waiting) {
    setError('');
    setMessage('');
    try {
      const profile = await api.get<Profile>(`/doctor/visits/${item.id}`);
      setVisit({ item, profile });
      setAllergies(profile.allergies ?? '');
      setChronic(profile.chronic ?? '');
      setDiagnosis('');
      setLines([]);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  function updateLine(index: number, patch: Partial<DrugLine>) {
    setLines((prev) => prev.map((row, i) => (i === index ? { ...row, ...patch } : row)));
  }

  function addLine() {
    if (medicines.length === 0) return;
    setLines((prev) => [
      ...prev,
      { medicineId: medicines[0].id, quantity: 1, dosage: '', overrideReason: '' },
    ]);
  }

  async function finishVisit(e: FormEvent) {
    e.preventDefault();
    if (!visit) return;
    setError('');
    setMessage('');
    setBusy(true);
    try {
      const r = await api.post<{ invoiceCode: string }>(`/doctor/visits/${visit.item.id}/finish`, {
        diagnosis,
        allergies,
        chronic,
        drugs: lines.map((l) => ({
          medicineId: l.medicineId,
          quantity: l.quantity,
          dosage: l.dosage,
          overrideReason: l.overrideReason.trim() || null,
        })),
      });
      setMessage(`Đã hoàn tất khám cho ${visit.profile.fullName}. Hóa đơn ${r.invoiceCode} đã được lập.`);
      setVisit(null);
      setLines([]);
      setDiagnosis('');
      await loadWaiting();
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const estimatedTotal =
    EXAM_FEE +
    lines.reduce((sum, l) => {
      const m = medicines.find((x) => x.id === l.medicineId);
      return sum + (m ? m.price * (l.quantity || 0) : 0);
    }, 0);

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">CHUYÊN MÔN KHÁM BỆNH</p>
          <h1>Phòng khám</h1>
          <p>Tiếp nhận bệnh nhân chờ khám, cập nhật dị ứng/bệnh nền và kê đơn thuốc.</p>
        </div>
        {!visit && (
          <button type="button" className="secondary" onClick={loadWaiting}>
            Làm mới danh sách
          </button>
        )}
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

      {!visit ? (
        <section className="card">
          <h2>Bệnh nhân đang chờ ({waiting.length})</h2>
          {waiting.length > 0 ? (
            <div className="scroll">
              <table>
                <thead>
                  <tr>
                    <th>Giờ</th>
                    <th>Bệnh nhân</th>
                    <th>Lý do khám</th>
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {waiting.map((v) => (
                    <tr key={v.id}>
                      <td>{v.time}</td>
                      <td>
                        <b>{v.fullName}</b>
                        <small>{v.code}</small>
                      </td>
                      <td>{v.reason}</td>
                      <td>
                        <button type="button" onClick={() => openVisit(v)}>
                          Mở lượt khám
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          ) : (
            <p>Hiện không có bệnh nhân đang chờ khám.</p>
          )}
        </section>
      ) : (
        <section className="card">
          <div className="person-box">
            {visit.profile.photo && (
              <img className="photo" src={photoUrl(visit.profile.photo)} alt="Ảnh bệnh nhân" />
            )}
            <div className="person-body">
              <h2>{visit.profile.fullName}</h2>
              <p>
                {visit.profile.patientCode} · Sinh {visit.profile.birthDate} ·{' '}
                {GENDER_LABEL[visit.profile.gender] ?? visit.profile.gender} · Nhóm máu:{' '}
                <b>{visit.profile.bloodType === '?' ? 'Chưa rõ' : visit.profile.bloodType}</b>
              </p>
              <p className="context">Lý do khám: {visit.item.reason}</p>
            </div>
          </div>

          <form onSubmit={finishVisit}>
            <div className="form-grid">
              <label>
                Dị ứng (cách nhau bằng dấu phẩy, vd: Penicillin, NSAID)
                <textarea
                  rows={2}
                  maxLength={160}
                  value={allergies}
                  onChange={(e) => setAllergies(e.target.value)}
                />
              </label>
              <label>
                Bệnh nền
                <textarea
                  rows={2}
                  maxLength={160}
                  value={chronic}
                  onChange={(e) => setChronic(e.target.value)}
                />
              </label>
            </div>

            <label>
              Chẩn đoán
              <textarea
                rows={3}
                required
                value={diagnosis}
                onChange={(e) => setDiagnosis(e.target.value)}
                placeholder="Ghi chẩn đoán bệnh..."
              />
            </label>

            <h3>Đơn thuốc</h3>
            {lines.map((line, index) => {
              const med = medicines.find((m) => m.id === line.medicineId);
              const risky = isAllergyConflict(med, allergies);
              return (
                <div className="drug-item" key={index}>
                  <div className="drug-row">
                    <label>
                      Thuốc
                      <select
                        value={line.medicineId}
                        onChange={(e) => updateLine(index, { medicineId: Number(e.target.value) })}
                      >
                        {medicines.map((m) => (
                          <option key={m.id} value={m.id}>
                            {m.name} ({money(m.price)}/{m.unit})
                            {m.allergyGroup ? ` — nhóm ${m.allergyGroup}` : ''}
                          </option>
                        ))}
                      </select>
                    </label>
                    <label>
                      Số lượng (1–500)
                      <input
                        type="number"
                        min={1}
                        max={500}
                        required
                        value={line.quantity}
                        onChange={(e) => updateLine(index, { quantity: Number(e.target.value) })}
                      />
                    </label>
                    <label>
                      Cách dùng
                      <input
                        required
                        placeholder="vd: Sáng 1 viên, tối 1 viên sau ăn"
                        value={line.dosage}
                        onChange={(e) => updateLine(index, { dosage: e.target.value })}
                      />
                    </label>
                    <button
                      type="button"
                      className="secondary"
                      onClick={() => setLines((prev) => prev.filter((_, i) => i !== index))}
                    >
                      Xóa
                    </button>
                  </div>
                  {risky && (
                    <div className="error" role="alert">
                      <b>Cảnh báo dị ứng:</b> Bệnh nhân có tiền sử dị ứng nhóm <b>{med!.allergyGroup}</b>. Nếu vẫn
                      kê thuốc này, bắt buộc ghi rõ lý do:
                      <input
                        required
                        placeholder="Nhập lý do chỉ định vượt cảnh báo dị ứng..."
                        value={line.overrideReason}
                        onChange={(e) => updateLine(index, { overrideReason: e.target.value })}
                      />
                    </div>
                  )}
                </div>
              );
            })}

            <div className="actions">
              <button
                type="button"
                className="secondary"
                disabled={medicines.length === 0}
                onClick={addLine}
              >
                + Thêm thuốc
              </button>
              <span className="context">
                Tạm tính hóa đơn: <b>{money(estimatedTotal)}</b> (đã gồm {money(EXAM_FEE)} tiền khám)
              </span>
            </div>

            <div className="actions">
              <button type="submit" disabled={busy}>
                {busy ? 'Đang lưu…' : 'Hoàn tất khám & tạo hóa đơn'}
              </button>
              <button
                type="button"
                className="secondary"
                onClick={() => {
                  setVisit(null);
                  setError('');
                }}
              >
                Quay lại
              </button>
            </div>
          </form>
        </section>
      )}
    </>
  );
}
