import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api, getSession, money } from '../lib/api';
import { photoUrl } from '../lib/photo';

type WaitingItem = { id: number; code: string; fullName: string; reason: string; time: string };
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
type DrugLine = { medicineId: number | ''; quantity: number; dosage: string; overrideReason: string };
type DraftPayload = {
  diagnosis?: string;
  allergies?: string;
  chronic?: string;
  drugs?: { medicineId: number | ''; quantity: number; dosage: string; overrideReason?: string | null }[];
};

const EXAM_FEE = 150;
const GENDER_LABEL: Record<string, string> = { NAM: 'Nam', NU: 'Nữ', KHAC: 'Khác' };

function fmtDate(iso: string | null | undefined) {
  if (!iso) return '—';
  const [y, m, d] = iso.split('-');
  return y && m && d ? `${d}/${m}/${y}` : iso;
}

function isAllergyConflict(medicine: Medicine | undefined, allergiesText: string): boolean {
  if (!medicine?.allergyGroup) return false;
  const group = medicine.allergyGroup.toLowerCase();
  return allergiesText
    .split(',')
    .map((s) => s.trim().toLowerCase())
    .some((a) => a === group);
}

export function DoctorExam() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const username = getSession()?.username ?? '';
  const activeKey = 'doctor-active-visit:' + username;

  const visitId = Number(searchParams.get('visit')) || Number(sessionStorage.getItem(activeKey)) || 0;
  const initialSection = searchParams.get('section') === 'prescription' ? 'prescription' : 'record';
  const localDraftKey = `doctor-local-draft:${username}:${visitId}`;

  const [medicines, setMedicines] = useState<Medicine[]>([]);
  const [medSearch, setMedSearch] = useState('');
  const [waitingInfo, setWaitingInfo] = useState<WaitingItem | null>(null);
  const [profile, setProfile] = useState<Profile | null>(null);

  const [section, setSection] = useState<'record' | 'prescription'>(initialSection);
  const [editingMedical, setEditingMedical] = useState(false);
  const [allergies, setAllergies] = useState('');
  const [chronic, setChronic] = useState('');
  const [diagnosis, setDiagnosis] = useState('');
  const [lines, setLines] = useState<DrugLine[]>([]);

  const [dirty, setDirty] = useState(false);
  const [savedAt, setSavedAt] = useState<string | null>(null);
  const [savingDraft, setSavingDraft] = useState(false);

  const [completedInvoice, setCompletedInvoice] = useState<string | null>(null);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    api.get<Medicine[]>('/doctor/medicines').then(setMedicines).catch(() => {});
  }, []);

  // Cảnh báo khi tải lại hoặc đóng tab lúc còn thay đổi chưa lưu
  useEffect(() => {
    if (!dirty) return;
    const onBeforeUnload = (e: BeforeUnloadEvent) => {
      e.preventDefault();
      e.returnValue = '';
    };
    window.addEventListener('beforeunload', onBeforeUnload);
    return () => window.removeEventListener('beforeunload', onBeforeUnload);
  }, [dirty]);

  const loadVisit = useCallback(async () => {
    if (!visitId) return;
    setLoading(true);
    setError('');
    setCompletedInvoice(null);
    setEditingMedical(false);
    try {
      sessionStorage.setItem(activeKey, String(visitId));
      const [p, wList, draftRes] = await Promise.all([
        api.get<Profile>(`/doctor/visits/${visitId}`),
        api.get<WaitingItem[]>('/doctor/waiting').catch(() => [] as WaitingItem[]),
        api.get<{ draft: DraftPayload | null; savedAt: string | null }>(`/doctor/visits/${visitId}/draft`).catch(() => ({
          draft: null,
          savedAt: null,
        })),
      ]);
      setProfile(p);
      setWaitingInfo(wList.find((w) => w.id === visitId) ?? null);

      // Nếu bác sĩ vừa sang xem lịch sử khám của bệnh nhân rồi quay lại, khôi phục đúng nội dung đang nhập
      let localDraft: DraftPayload | null = null;
      const rawLocal = sessionStorage.getItem(localDraftKey);
      if (rawLocal) {
        try {
          localDraft = JSON.parse(rawLocal) as DraftPayload;
        } catch {
          localDraft = null;
        }
        sessionStorage.removeItem(localDraftKey);
      }

      const d = localDraft ?? draftRes.draft;
      setAllergies(d?.allergies ?? p.allergies ?? '');
      setChronic(d?.chronic ?? p.chronic ?? '');
      setDiagnosis(d?.diagnosis ?? '');
      setLines(
        d?.drugs?.map((dr) => ({
          medicineId: dr.medicineId !== '' && Number(dr.medicineId) > 0 ? Number(dr.medicineId) : '',
          quantity: dr.quantity || 1,
          dosage: dr.dosage ?? '',
          overrideReason: dr.overrideReason ?? '',
        })) ?? [],
      );
      setSavedAt(draftRes.savedAt);
      setDirty(localDraft !== null);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [visitId, activeKey, localDraftKey]);

  useEffect(() => {
    loadVisit();
  }, [loadVisit]);

  function openPatientHistory() {
    if (!profile || !visitId) return;
    // Giữ nguyên phần đang nhập cho đúng mã lượt khi bác sĩ bấm "Trở lại lượt đang khám"
    if (dirty) {
      sessionStorage.setItem(
        localDraftKey,
        JSON.stringify({
          diagnosis,
          allergies,
          chronic,
          drugs: lines.map((l) => ({
            medicineId: l.medicineId,
            quantity: l.quantity,
            dosage: l.dosage,
            overrideReason: l.overrideReason,
          })),
        }),
      );
    }
    navigate(`/doctor/history?patient=${encodeURIComponent(profile.patientCode)}&fromVisit=${visitId}&section=${section}`);
  }

  function addLine() {
    setLines((prev) => [...prev, { medicineId: '', quantity: 1, dosage: '', overrideReason: '' }]);
    setDirty(true);
  }

  function updateLine(index: number, patch: Partial<DrugLine>) {
    setLines((prev) =>
      prev.map((row, i) => {
        if (i !== index) return row;
        const next = { ...row, ...patch };
        // Đổi thuốc -> tự xóa lý do vượt cảnh báo gắn với thuốc trước
        if ('medicineId' in patch && patch.medicineId !== row.medicineId) {
          next.overrideReason = '';
        }
        return next;
      }),
    );
    setDirty(true);
  }

  function removeLine(index: number) {
    setLines((prev) => prev.filter((_, i) => i !== index));
    setDirty(true);
  }

  async function saveDraft() {
    if (!visitId) return;
    setSavingDraft(true);
    setError('');
    try {
      const payload = {
        diagnosis,
        allergies,
        chronic,
        drugs: lines
          .filter((l) => l.medicineId !== '')
          .map((l) => ({
            medicineId: Number(l.medicineId),
            quantity: l.quantity || 1,
            dosage: l.dosage,
            overrideReason: l.overrideReason.trim() || null,
          })),
      };
      const r = await api.put<{ savedAt: string }>(`/doctor/visits/${visitId}/draft`, payload);
      setSavedAt(r.savedAt);
      setDirty(false);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setSavingDraft(false);
    }
  }

  function leaveToWaiting() {
    if (dirty && !window.confirm('Lượt khám còn thay đổi chưa lưu nháp. Bấm OK để bỏ thay đổi và về hàng chờ, hoặc Cancel để ở lại.')) {
      return;
    }
    sessionStorage.removeItem(localDraftKey);
    navigate('/doctor/waiting');
  }

  async function finishVisit(e: FormEvent) {
    e.preventDefault();
    if (!visitId || busy) return;
    if (!diagnosis.trim()) {
      setError('Vui lòng nhập chẩn đoán trước khi hoàn tất lượt khám.');
      setSection('record');
      return;
    }
    const incomplete = lines.some((l) => l.medicineId === '');
    if (incomplete) {
      setError('Có dòng thuốc chưa chọn tên thuốc. Vui lòng chọn thuốc hoặc xóa dòng trống.');
      setSection('prescription');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const r = await api.post<{ invoiceCode: string }>(`/doctor/visits/${visitId}/finish`, {
        diagnosis,
        allergies,
        chronic,
        drugs: lines.map((l) => ({
          medicineId: Number(l.medicineId),
          quantity: l.quantity,
          dosage: l.dosage,
          overrideReason: l.overrideReason.trim() || null,
        })),
      });
      sessionStorage.removeItem(activeKey);
      sessionStorage.removeItem(localDraftKey);
      setDirty(false);
      setCompletedInvoice(r.invoiceCode);
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const chosenLines = lines
    .map((l) => ({ line: l, med: medicines.find((m) => m.id === l.medicineId) }))
    .filter((x) => x.med !== undefined);

  const estimatedTotal =
    EXAM_FEE + chosenLines.reduce((sum, x) => sum + (x.med ? x.med.price * (x.line.quantity || 0) : 0), 0);

  const filteredMedicines = medicines.filter((m) =>
    !medSearch.trim() ? true : m.name.toLowerCase().includes(medSearch.trim().toLowerCase()),
  );

  if (!visitId) {
    return (
      <section className="card empty-state">
        <h2>Chưa có lượt khám đang mở</h2>
        <p>Hãy chọn một bệnh nhân từ hàng chờ để bắt đầu khám.</p>
        <button type="button" onClick={() => navigate('/doctor/waiting')}>
          Đi tới hàng chờ
        </button>
      </section>
    );
  }

  if (completedInvoice) {
    return (
      <section className="card">
        <p className="eyebrow">HOÀN TẤT LƯỢT KHÁM</p>
        <h1>Đã lập hóa đơn {completedInvoice}</h1>
        <p className="success" role="status">
          Đã lưu kết quả khám cho <b>{profile?.fullName}</b> ({profile?.patientCode}). Hóa đơn{' '}
          <b>{completedInvoice}</b> ({money(estimatedTotal)}) đã được chuyển sang quầy thu ngân.
        </p>
        <div className="actions">
          <button type="button" onClick={() => navigate('/doctor/waiting')}>
            Về hàng chờ
          </button>
          <button type="button" className="secondary" onClick={() => navigate('/doctor/history')}>
            Xem lịch sử khám
          </button>
        </div>
      </section>
    );
  }

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">LƯỢT ĐANG KHÁM · #{visitId}</p>
          <h1>{profile ? profile.fullName : 'Đang tải hồ sơ…'}</h1>
          <p>
            {savedAt ? `Đã lưu lúc ${savedAt}` : 'Chưa lưu nháp'}
            {dirty ? ' · Có thay đổi chưa lưu' : ''}
          </p>
        </div>
        <div className="actions" style={{ marginTop: 0 }}>
          <button type="button" className="secondary" disabled={savingDraft || busy} onClick={saveDraft}>
            {savingDraft ? 'Đang lưu nháp…' : 'Lưu nháp'}
          </button>
          <button type="button" className="secondary" disabled={!profile} onClick={openPatientHistory}>
            Xem lần khám trước
          </button>
          <button type="button" className="secondary" onClick={leaveToWaiting}>
            ← Về hàng chờ
          </button>
        </div>
      </div>

      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          <button type="button" className="secondary" onClick={loadVisit}>
            Thử lại
          </button>
        </div>
      )}

      {loading || !profile ? (
        <section className="card">
          <p className="context">Đang tải thông tin lượt khám…</p>
        </section>
      ) : (
        <>
          <section className="card">
            <div className="person-box" style={{ marginTop: 0, paddingTop: 0, borderTop: 0 }}>
              {profile.photo && <img className="photo" src={photoUrl(profile.photo)} alt="Ảnh bệnh nhân" />}
              <div className="person-body">
                <p>
                  <b>{profile.fullName}</b> · {profile.patientCode} · Sinh {fmtDate(profile.birthDate)} ·{' '}
                  {GENDER_LABEL[profile.gender] ?? profile.gender} · Nhóm máu:{' '}
                  <b>{profile.bloodType === '?' ? 'Chưa rõ' : profile.bloodType}</b>
                </p>
                {waitingInfo && (
                  <p className="context">
                    Lý do đến khám: <b>{waitingInfo.reason}</b> (tiếp nhận lúc {waitingInfo.time})
                  </p>
                )}
                <div className="summary-strip" style={{ marginTop: 8, marginBottom: 0 }}>
                  <div>
                    Dị ứng: <b>{allergies.trim() || 'Chưa ghi nhận'}</b> · Bệnh nền:{' '}
                    <b>{chronic.trim() || 'Chưa ghi nhận'}</b>
                  </div>
                  <button
                    type="button"
                    className="secondary"
                    onClick={() => setEditingMedical((v) => !v)}
                  >
                    {editingMedical ? 'Xong' : 'Cập nhật'}
                  </button>
                </div>
              </div>
            </div>

            {editingMedical && (
              <div className="form-grid" style={{ marginTop: 12 }}>
                <label>
                  Dị ứng (cách nhau bằng dấu phẩy, vd: Penicillin, NSAID)
                  <textarea
                    rows={2}
                    maxLength={160}
                    value={allergies}
                    onChange={(e) => {
                      setAllergies(e.target.value);
                      setDirty(true);
                    }}
                  />
                </label>
                <label>
                  Bệnh nền
                  <textarea
                    rows={2}
                    maxLength={160}
                    value={chronic}
                    onChange={(e) => {
                      setChronic(e.target.value);
                      setDirty(true);
                    }}
                  />
                </label>
              </div>
            )}
          </section>

          <form onSubmit={finishVisit}>
            <section className="card">
              <div className="tabs" role="tablist">
                <button
                  type="button"
                  role="tab"
                  aria-selected={section === 'record'}
                  className={section === 'record' ? 'tab-btn active' : 'tab-btn'}
                  onClick={() => setSection('record')}
                >
                  Ghi nhận khám
                </button>
                <button
                  type="button"
                  role="tab"
                  aria-selected={section === 'prescription'}
                  className={section === 'prescription' ? 'tab-btn active' : 'tab-btn'}
                  onClick={() => setSection('prescription')}
                >
                  Đơn thuốc ({chosenLines.length})
                </button>
              </div>

              {section === 'record' ? (
                <div>
                  <label>
                    Chẩn đoán<span className="req">*</span>
                    <textarea
                      rows={4}
                      required
                      value={diagnosis}
                      onChange={(e) => {
                        setDiagnosis(e.target.value);
                        setDirty(true);
                      }}
                      placeholder="Ghi nhận triệu chứng và chẩn đoán bệnh..."
                    />
                  </label>
                  <div className="actions">
                    <button type="button" className="secondary" onClick={() => setSection('prescription')}>
                      Sang đơn thuốc →
                    </button>
                  </div>
                </div>
              ) : (
                <div>
                  <div className="summary-strip" style={{ marginBottom: 12 }}>
                    <div>
                      Đang kê đơn cho: <b>{profile.fullName}</b> ({profile.patientCode})
                    </div>
                    <span className="context">Dị ứng: {allergies.trim() || 'Không'}</span>
                  </div>

                  <label>
                    Tìm thuốc theo tên trong danh mục
                    <input
                      value={medSearch}
                      onChange={(e) => setMedSearch(e.target.value)}
                      placeholder="Lọc nhanh tên thuốc (vd: Paracetamol, Amoxicillin...)"
                    />
                  </label>

                  {lines.length === 0 && (
                    <p className="context">Chưa có dòng thuốc nào. Có thể bấm “+ Thêm thuốc” hoặc hoàn tất khám không kê thuốc.</p>
                  )}

                  {lines.map((line, index) => {
                    const med = medicines.find((m) => m.id === line.medicineId);
                    const risky = isAllergyConflict(med, allergies);
                    const options =
                      med && !filteredMedicines.some((m) => m.id === med.id)
                        ? [med, ...filteredMedicines]
                        : filteredMedicines;

                    return (
                      <div className="drug-item" key={index}>
                        <div className="drug-row">
                          <label>
                            Thuốc<span className="req">*</span>
                            <select
                              value={line.medicineId}
                              onChange={(e) =>
                                updateLine(index, {
                                  medicineId: e.target.value ? Number(e.target.value) : '',
                                })
                              }
                            >
                              <option value="">Chọn thuốc…</option>
                              {options.map((m) => (
                                <option key={m.id} value={m.id}>
                                  {m.name} ({money(m.price)}/{m.unit})
                                  {m.allergyGroup ? ` — nhóm ${m.allergyGroup}` : ''}
                                </option>
                              ))}
                            </select>
                          </label>
                          <label>
                            Số lượng ({med ? med.unit : 'đơn vị'})
                            <input
                              type="number"
                              min={1}
                              max={500}
                              required={line.medicineId !== ''}
                              value={line.quantity}
                              onChange={(e) => updateLine(index, { quantity: Number(e.target.value) })}
                            />
                          </label>
                          <label>
                            Cách dùng<span className="req">*</span>
                            <input
                              required={line.medicineId !== ''}
                              placeholder="vd: Sáng 1 viên, tối 1 viên sau ăn"
                              value={line.dosage}
                              onChange={(e) => updateLine(index, { dosage: e.target.value })}
                            />
                          </label>
                          <button type="button" className="secondary" onClick={() => removeLine(index)}>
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
                    <button type="button" className="secondary" onClick={addLine}>
                      + Thêm thuốc
                    </button>
                  </div>
                </div>
              )}
            </section>

            <section className="card">
              <h2>Tóm tắt trước khi hoàn tất</h2>
              <div className="details" style={{ marginBottom: 12 }}>
                <p>
                  <b>Bệnh nhân</b>
                  {profile.fullName} ({profile.patientCode})
                </p>
                <p>
                  <b>Chẩn đoán</b>
                  {diagnosis.trim() || 'Chưa nhập chẩn đoán'}
                </p>
                <p>
                  <b>Danh sách thuốc</b>
                  {chosenLines.length > 0
                    ? chosenLines.map((x) => `${x.med!.name} × ${x.line.quantity} ${x.med!.unit}`).join(', ')
                    : 'Không kê thuốc'}
                </p>
                <p>
                  <b>Tổng tiền dự kiến</b>
                  {money(estimatedTotal)} (gồm {money(EXAM_FEE)} tiền khám)
                </p>
              </div>
              <div className="actions">
                <button type="submit" disabled={busy}>
                  {busy ? 'Đang hoàn tất…' : 'Hoàn tất khám & tạo hóa đơn'}
                </button>
                <button type="button" className="secondary" disabled={savingDraft || busy} onClick={saveDraft}>
                  Lưu nháp
                </button>
              </div>
            </section>
          </form>
        </>
      )}
    </>
  );
}
