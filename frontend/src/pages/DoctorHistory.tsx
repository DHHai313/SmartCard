import { useCallback, useEffect, useState } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { api, money } from '../lib/api';

type HistoryItem = {
  id: number;
  patientCode: string;
  fullName: string;
  reason: string;
  date: string;
  doctor: string | null;
  diagnosis: string;
  invoiceCode: string | null;
  total: number | null;
  invoiceStatus: string | null;
  drugs: { name: string; quantity: number; unit: string; dosage: string }[];
};

function isoDate(d: Date) {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function DoctorHistory() {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const initialPatient = searchParams.get('patient') ?? '';
  const fromVisit = Number(searchParams.get('fromVisit')) || 0;
  const fromSection = searchParams.get('section') === 'prescription' ? 'prescription' : 'record';

  const [q, setQ] = useState(initialPatient);
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [items, setItems] = useState<HistoryItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    if (initialPatient) setQ(initialPatient);
  }, [initialPatient]);

  const dateError = fromDate && toDate && toDate < fromDate ? 'Ngày kết thúc phải sau ngày bắt đầu.' : '';

  const load = useCallback(async () => {
    if (dateError) return;
    setLoading(true);
    setError('');
    try {
      const params = new URLSearchParams();
      if (q.trim()) params.set('q', q.trim());
      if (fromDate) params.set('from', fromDate);
      if (toDate) params.set('to', toDate);
      setItems(await api.get<HistoryItem[]>('/doctor/history' + (params.toString() ? '?' + params : '')));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [q, fromDate, toDate, dateError]);

  useEffect(() => {
    const t = setTimeout(load, 200);
    return () => clearTimeout(t);
  }, [load]);

  const applyPreset = (preset: 'today' | '7d' | 'month' | 'all') => {
    const now = new Date();
    if (preset === 'all') {
      setFromDate('');
      setToDate('');
    } else if (preset === 'today') {
      const t = isoDate(now);
      setFromDate(t);
      setToDate(t);
    } else if (preset === '7d') {
      const start = new Date(now);
      start.setDate(now.getDate() - 6);
      setFromDate(isoDate(start));
      setToDate(isoDate(now));
    } else {
      setFromDate(isoDate(new Date(now.getFullYear(), now.getMonth(), 1)));
      setToDate(isoDate(now));
    }
  };

  return (
    <>
      <div className="heading">
        <div>
          <h1>Lịch sử khám</h1>
          <p>
            {fromVisit
              ? `Đang lọc lịch sử của bệnh nhân ${initialPatient} (lần gần nhất trước).`
              : 'Tra cứu các lượt khám đã hoàn tất theo mã bệnh nhân, họ tên và khoảng ngày.'}
          </p>
        </div>
        <div className="actions" style={{ marginTop: 0 }}>
          {fromVisit > 0 && (
            <button
              type="button"
              onClick={() => navigate(`/doctor/exam?visit=${fromVisit}&section=${fromSection}`)}
            >
              ← Trở lại lượt đang khám
            </button>
          )}
          <button type="button" className="secondary" onClick={load}>
            Làm mới
          </button>
        </div>
      </div>

      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          <button type="button" className="secondary" onClick={load}>
            Thử lại
          </button>
        </div>
      )}

      <section className="card">
        <div className="chips">
          <span className="context">Khoảng ngày:</span>
          <button type="button" className="chip-btn" onClick={() => applyPreset('today')}>
            Hôm nay
          </button>
          <button type="button" className="chip-btn" onClick={() => applyPreset('7d')}>
            7 ngày qua
          </button>
          <button type="button" className="chip-btn" onClick={() => applyPreset('month')}>
            Tháng này
          </button>
          <button type="button" className="chip-btn" onClick={() => applyPreset('all')}>
            Toàn bộ
          </button>
        </div>

        <div className="form-grid">
          <label className="wide">
            Tìm theo mã bệnh nhân hoặc họ tên
            <input
              value={q}
              onChange={(e) => setQ(e.target.value)}
              placeholder="vd: BN00000001, Nguyễn Minh Anh..."
            />
          </label>
          <label>
            Từ ngày
            <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
          </label>
          <label>
            Đến ngày
            <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
            {dateError && <span className="field-error">{dateError}</span>}
          </label>
        </div>
      </section>

      <section className="card">
        {loading ? (
          <p className="context">Đang tải lịch sử khám…</p>
        ) : items.length === 0 ? (
          <div className="empty-state">
            <p>Chưa có lượt khám nào khớp điều kiện tìm kiếm.</p>
          </div>
        ) : (
          items.map((v) => (
            <article className="visit" key={v.id}>
              <div className="heading" style={{ marginBottom: 6 }}>
                <div>
                  <b>
                    {v.fullName} ({v.patientCode})
                  </b>
                  <small>
                    {v.date} · Bác sĩ: {v.doctor ?? '—'} · Lý do: {v.reason}
                  </small>
                </div>
                {v.invoiceCode && v.total != null && (
                  <span className={v.invoiceStatus === 'PAID' ? 'pill' : 'pill warn'}>
                    {v.invoiceCode} · {money(v.total)}
                  </span>
                )}
              </div>
              <p>
                <b>Chẩn đoán:</b> {v.diagnosis}
              </p>
              {v.drugs?.length > 0 && (
                <ul>
                  {v.drugs.map((d, idx) => (
                    <li key={idx}>
                      {d.name}: {d.quantity} {d.unit} — {d.dosage}
                    </li>
                  ))}
                </ul>
              )}
            </article>
          ))
        )}
      </section>
    </>
  );
}
