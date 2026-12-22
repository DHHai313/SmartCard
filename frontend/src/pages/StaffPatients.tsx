import { FormEvent, useCallback, useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api } from '../lib/api';
import { CopyButton, onlyInsurance, onlyPhone } from '../lib/fields';
import { photoUrl, toCardPhoto } from '../lib/photo';

type Row = {
  code: string;
  fullName: string;
  birthDate: string;
  phone: string;
  cardCode: string | null;
  cardStatus: string | null;
};

type PatientForm = {
  fullName: string;
  birthDate: string;
  gender: string;
  hometown: string;
  insuranceNo: string;
  phone: string;
  address: string;
  bloodType: string;
  photo: string | null;
};

const EMPTY: PatientForm = {
  fullName: '',
  birthDate: '',
  gender: 'NU',
  hometown: '',
  insuranceNo: '',
  phone: '',
  address: '',
  bloodType: '?',
  photo: null,
};

const BLOOD_TYPES = ['?', 'A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'];
const GENDER_LABEL: Record<string, string> = { NAM: 'Nam', NU: 'Nữ', KHAC: 'Khác' };

function fmtDate(iso: string | null | undefined) {
  if (!iso) return '—';
  const [y, m, d] = iso.split('-');
  return y && m && d ? `${d}/${m}/${y}` : iso;
}

export function StaffPatients() {
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();
  const returnTo = searchParams.get('returnTo');

  const [query, setQuery] = useState('');
  const [rows, setRows] = useState<Row[]>([]);
  const [loading, setLoading] = useState(false);

  // mode: 'list' | 'view' | 'create' | 'edit'
  const [mode, setMode] = useState<'list' | 'view' | 'create' | 'edit'>(() =>
    searchParams.get('create') === '1' ? 'create' : 'list',
  );
  const [selectedCode, setSelectedCode] = useState<string | null>(null);
  const [form, setForm] = useState<PatientForm>(EMPTY);
  const [fieldErrors, setFieldErrors] = useState<Partial<Record<keyof PatientForm, string>>>({});

  const [message, setMessage] = useState('');
  const [tempSecret, setTempSecret] = useState<string | null>(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (searchParams.get('create') === '1') {
      setMode('create');
      setSelectedCode(null);
      setForm(EMPTY);
      setFieldErrors({});
    }
  }, [searchParams]);

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      setRows(await api.get<Row[]>('/desk/patients?q=' + encodeURIComponent(query.trim())));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [query]);

  useEffect(() => {
    const t = setTimeout(load, 250);
    return () => clearTimeout(t);
  }, [load]);

  async function openView(code: string) {
    setError('');
    setMessage('');
    setTempSecret(null);
    setFieldErrors({});
    try {
      const p = await api.get<Partial<PatientForm>>('/desk/patients/' + code);
      setForm({
        fullName: p.fullName ?? '',
        birthDate: p.birthDate ?? '',
        gender: p.gender ?? 'NU',
        hometown: p.hometown ?? '',
        insuranceNo: p.insuranceNo ?? '',
        phone: p.phone ?? '',
        address: p.address ?? '',
        bloodType: p.bloodType ?? '?',
        photo: p.photo ?? null,
      });
      setSelectedCode(code);
      setMode('view');
    } catch (e) {
      setError((e as Error).message);
    }
  }

  function validateForm(): boolean {
    const errs: Partial<Record<keyof PatientForm, string>> = {};
    if (form.fullName.trim().length < 2) errs.fullName = 'Họ tên cần ít nhất 2 ký tự.';
    if (!form.birthDate) errs.birthDate = 'Vui lòng chọn ngày sinh.';
    if (!form.hometown.trim()) errs.hometown = 'Vui lòng nhập quê quán.';
    if (!/^0\d{9}$/.test(form.phone)) errs.phone = 'Số điện thoại phải gồm 10 chữ số, bắt đầu bằng 0.';
    if (form.insuranceNo && !/^([A-Z]{2}\d{13}|\d{10})$/.test(form.insuranceNo)) {
      errs.insuranceNo = 'Mã BHYT gồm 2 chữ + 13 số hoặc 10 chữ số.';
    }
    setFieldErrors(errs);
    return Object.keys(errs).length === 0;
  }

  async function save(e: FormEvent) {
    e.preventDefault();
    if (!validateForm()) return;
    setError('');
    setMessage('');
    setTempSecret(null);
    setBusy(true);
    try {
      const payload = {
        ...form,
        insuranceNo: form.insuranceNo.trim() || null,
      };
      if (mode === 'edit' && selectedCode) {
        await api.put(`/staff/patients/${selectedCode}`, payload);
        setMessage(
          `Đã cập nhật hồ sơ ${selectedCode}. Thông tin trên thẻ sẽ tự đồng bộ ở lần bệnh nhân bấm PIN trả tiền.`,
        );
        setMode('view');
        await load();
      } else {
        const r = await api.post<{ code: string; tempPassword: string }>('/staff/patients', payload);
        if (returnTo) {
          navigate(`${returnTo}?patient=${encodeURIComponent(r.code)}`, { replace: true });
          return;
        }
        setMessage(
          `Đã tạo hồ sơ ${r.code}. Mật khẩu tạm: ${r.tempPassword} (chỉ hiện một lần, hãy giao cho bệnh nhân).`,
        );
        setTempSecret(r.tempPassword);
        setSelectedCode(r.code);
        setMode('view');
        setSearchParams({}, { replace: true });
        await load();
      }
    } catch (err) {
      setError((err as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function resetPassword() {
    if (!selectedCode) return;
    const ok = window.confirm(
      `Cấp lại mật khẩu tạm cho bệnh nhân?\n\nHọ tên: ${form.fullName}\nMã bệnh nhân: ${selectedCode}`,
    );
    if (!ok) return;
    setError('');
    setMessage('');
    setTempSecret(null);
    try {
      const r = await api.post<{ tempPassword: string }>(`/staff/patients/${selectedCode}/password`);
      setMessage(`Mật khẩu tạm mới của ${selectedCode}: ${r.tempPassword} (chỉ hiện một lần).`);
      setTempSecret(r.tempPassword);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  const closeDetail = () => {
    setMode('list');
    setSelectedCode(null);
    setFieldErrors({});
    if (searchParams.get('create')) setSearchParams({}, { replace: true });
  };

  return (
    <>
      <div className="heading">
        <div>
          <h1>Hồ sơ bệnh nhân</h1>
          <p>Tra cứu, xem chi tiết, chỉnh sửa thông tin hành chính và tiếp nhận nhanh.</p>
        </div>
        <button
          type="button"
          onClick={() => {
            setForm(EMPTY);
            setSelectedCode(null);
            setFieldErrors({});
            setError('');
            setMode('create');
          }}
        >
          + Tạo hồ sơ
        </button>
      </div>

      {message && (
        <div className="success inline" role="status">
          <span>{message}</span>
          {tempSecret && <CopyButton value={tempSecret} label="Sao chép mật khẩu tạm" />}
        </div>
      )}
      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          <button type="button" className="secondary" onClick={load}>
            Thử lại
          </button>
        </div>
      )}

      {mode === 'view' && selectedCode && (
        <section className="card">
          <div className="heading">
            <div>
              <h2>
                Hồ sơ {form.fullName} ({selectedCode})
              </h2>
            </div>
            <div className="actions" style={{ marginTop: 0 }}>
              <button type="button" onClick={() => setMode('edit')}>
                Chỉnh sửa
              </button>
              <button
                type="button"
                className="secondary"
                onClick={() => navigate(`/reception?patient=${encodeURIComponent(selectedCode)}`)}
              >
                Tiếp nhận người này
              </button>
              <button type="button" className="secondary" onClick={closeDetail}>
                Đóng
              </button>
            </div>
          </div>

          <div className="person-box" style={{ marginTop: 0, paddingTop: 0, borderTop: 0 }}>
            {form.photo && <img className="photo" src={photoUrl(form.photo)} alt="Ảnh bệnh nhân" />}
            <div className="person-body">
              <h3>Thông tin định danh</h3>
              <div className="details">
                <p>
                  <b>Họ tên</b>
                  {form.fullName}
                </p>
                <p>
                  <b>Mã bệnh nhân</b>
                  {selectedCode}
                </p>
                <p>
                  <b>Ngày sinh</b>
                  {fmtDate(form.birthDate)}
                </p>
                <p>
                  <b>Giới tính</b>
                  {GENDER_LABEL[form.gender] ?? form.gender}
                </p>
                <p>
                  <b>Quê quán</b>
                  {form.hometown}
                </p>
                <p>
                  <b>Nhóm máu</b>
                  {form.bloodType === '?' ? 'Chưa rõ' : form.bloodType}
                </p>
                <p>
                  <b>Mã thẻ BHYT</b>
                  {form.insuranceNo || 'Chưa cập nhật'}
                </p>
              </div>

              <h3>Thông tin liên hệ</h3>
              <div className="details">
                <p>
                  <b>Số điện thoại</b>
                  {form.phone}
                </p>
                <p>
                  <b>Địa chỉ</b>
                  {form.address || 'Chưa cập nhật'}
                </p>
              </div>
            </div>
          </div>

          <details className="collapsible" style={{ marginTop: 16, marginBottom: 0 }}>
            <summary>
              <span>Thao tác khác</span>
              <span className="context">Mở rộng</span>
            </summary>
            <div className="actions" style={{ marginTop: 0 }}>
              <button type="button" className="secondary" onClick={resetPassword}>
                Cấp lại mật khẩu
              </button>
            </div>
          </details>
        </section>
      )}

      {(mode === 'create' || mode === 'edit') && (
        <section className="card">
          <div className="heading">
            <h2>{mode === 'edit' ? `Chỉnh sửa hồ sơ ${selectedCode}` : 'Tạo hồ sơ bệnh nhân mới'}</h2>
            <button
              type="button"
              className="secondary"
              onClick={() => (mode === 'edit' ? setMode('view') : closeDetail())}
            >
              Hủy
            </button>
          </div>
          <form className="form-grid" onSubmit={save} noValidate>
            <label>
              Họ tên<span className="req">*</span>
              <input
                required
                maxLength={64}
                value={form.fullName}
                onChange={(e) => setForm({ ...form, fullName: e.target.value })}
              />
              {fieldErrors.fullName && <span className="field-error">{fieldErrors.fullName}</span>}
            </label>
            <label>
              Ngày sinh<span className="req">*</span>
              <input
                required
                type="date"
                value={form.birthDate}
                onChange={(e) => setForm({ ...form, birthDate: e.target.value })}
              />
              {fieldErrors.birthDate && <span className="field-error">{fieldErrors.birthDate}</span>}
            </label>
            <label>
              Giới tính<span className="req">*</span>
              <select value={form.gender} onChange={(e) => setForm({ ...form, gender: e.target.value })}>
                <option value="NAM">Nam</option>
                <option value="NU">Nữ</option>
                <option value="KHAC">Khác</option>
              </select>
            </label>
            <label>
              Nhóm máu
              <select value={form.bloodType} onChange={(e) => setForm({ ...form, bloodType: e.target.value })}>
                {BLOOD_TYPES.map((b) => (
                  <option key={b} value={b}>
                    {b === '?' ? 'Chưa rõ' : b}
                  </option>
                ))}
              </select>
            </label>
            <label>
              Quê quán<span className="req">*</span>
              <input
                required
                maxLength={96}
                value={form.hometown}
                onChange={(e) => setForm({ ...form, hometown: e.target.value })}
              />
              {fieldErrors.hometown && <span className="field-error">{fieldErrors.hometown}</span>}
            </label>
            <label>
              Số điện thoại (10 số)<span className="req">*</span>
              <input
                required
                inputMode="tel"
                value={form.phone}
                onChange={(e) => setForm({ ...form, phone: onlyPhone(e.target.value) })}
                placeholder="0912345678"
              />
              {fieldErrors.phone && <span className="field-error">{fieldErrors.phone}</span>}
            </label>
            <label>
              Mã thẻ BHYT
              <input
                maxLength={15}
                value={form.insuranceNo}
                onChange={(e) => setForm({ ...form, insuranceNo: onlyInsurance(e.target.value) })}
                placeholder="vd: DN4012345678901"
              />
              {fieldErrors.insuranceNo && <span className="field-error">{fieldErrors.insuranceNo}</span>}
            </label>
            <label>
              Ảnh đại diện (tự cắt vuông ≤ 6 KB)
              <input
                type="file"
                accept="image/*"
                onChange={async (e) => {
                  const file = e.target.files?.[0];
                  if (!file) return;
                  setError('');
                  try {
                    const photo = await toCardPhoto(file);
                    setForm((old) => ({ ...old, photo }));
                  } catch (err) {
                    setError((err as Error).message);
                  }
                }}
              />
            </label>
            <label className="wide">
              Địa chỉ
              <input
                maxLength={128}
                value={form.address}
                onChange={(e) => setForm({ ...form, address: e.target.value })}
              />
            </label>

            {form.photo && (
              <div className="wide inline">
                <img className="photo" src={photoUrl(form.photo)} alt="Ảnh xem trước" />
                <button
                  type="button"
                  className="secondary"
                  onClick={() => setForm((old) => ({ ...old, photo: null }))}
                >
                  Bỏ ảnh
                </button>
              </div>
            )}

            <div className="wide actions">
              <button type="submit" disabled={busy}>
                {busy ? 'Đang lưu…' : mode === 'edit' ? 'Lưu thay đổi' : 'Tạo hồ sơ'}
              </button>
              <button
                type="button"
                className="secondary"
                onClick={() => (mode === 'edit' ? setMode('view') : closeDetail())}
              >
                Hủy
              </button>
            </div>
          </form>
        </section>
      )}

      <section className="card">
        <label>
          Tìm bệnh nhân theo mã, họ tên hoặc số điện thoại
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="Nhập từ khóa tìm kiếm..."
          />
        </label>

        {loading ? (
          <p className="context">Đang tải danh sách…</p>
        ) : rows.length === 0 ? (
          <div className="empty-state">
            <p>Không tìm thấy bệnh nhân phù hợp.</p>
          </div>
        ) : (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Họ tên &amp; Mã BN</th>
                  <th>Ngày sinh</th>
                  <th>Trạng thái thẻ</th>
                  <th>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.code}>
                    <td>
                      <b>{r.fullName}</b>
                      <small>{r.code}</small>
                    </td>
                    <td>{fmtDate(r.birthDate)}</td>
                    <td>
                      {r.cardCode ? (
                        <span className={r.cardStatus === 'ACTIVE' ? 'pill' : 'pill danger'}>
                          {r.cardCode} · {r.cardStatus === 'ACTIVE' ? 'Hoạt động' : 'Đang khóa'}
                        </span>
                      ) : (
                        <span className="pill warn">Chưa cấp thẻ</span>
                      )}
                    </td>
                    <td>
                      <div className="actions" style={{ marginTop: 0 }}>
                        <button type="button" className="secondary" onClick={() => openView(r.code)}>
                          Xem hồ sơ
                        </button>
                        <button
                          type="button"
                          onClick={() => navigate(`/reception?patient=${encodeURIComponent(r.code)}`)}
                        >
                          Tiếp nhận người này
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </>
  );
}
