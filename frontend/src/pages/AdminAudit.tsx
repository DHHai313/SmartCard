import { useCallback, useEffect, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { api } from '../lib/api';

type AuditLog = {
  id: number;
  time: string;
  actor: string;
  action: string;
  target: string | null;
  detail: string | null;
};

function isoDate(d: Date) {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function AdminAudit() {
  const [searchParams] = useSearchParams();

  const [actor, setActor] = useState(() => searchParams.get('actor') ?? '');
  const [action, setAction] = useState(() => searchParams.get('action') ?? '');
  const [target, setTarget] = useState(() => searchParams.get('target') ?? '');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');

  const [logs, setLogs] = useState<AuditLog[]>([]);
  const [expandedId, setExpandedId] = useState<number | null>(null);
  const [hasMore, setHasMore] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');

  const dateError = fromDate && toDate && toDate < fromDate ? 'Ngày kết thúc phải sau ngày bắt đầu.' : '';

  const buildParams = useCallback(
    (beforeId?: number) => {
      const p = new URLSearchParams();
      if (beforeId) p.set('before', String(beforeId));
      if (actor.trim()) p.set('actor', actor.trim());
      if (action.trim()) p.set('action', action.trim());
      if (target.trim()) p.set('target', target.trim());
      if (fromDate) p.set('from', fromDate);
      if (toDate) p.set('to', toDate);
      return p.toString();
    },
    [actor, action, target, fromDate, toDate],
  );

  const load = useCallback(async () => {
    if (dateError) return;
    setLoading(true);
    setError('');
    try {
      const qs = buildParams();
      const list = await api.get<AuditLog[]>('/admin/audit' + (qs ? '?' + qs : ''));
      setLogs(list);
      setHasMore(list.length === 100);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [buildParams, dateError]);

  useEffect(() => {
    const t = setTimeout(load, 200);
    return () => clearTimeout(t);
  }, [load]);

  async function loadMore() {
    const lastId = logs[logs.length - 1]?.id;
    if (!lastId) return;
    try {
      const more = await api.get<AuditLog[]>('/admin/audit?' + buildParams(lastId));
      setLogs((prev) => [...prev, ...more]);
      setHasMore(more.length === 100);
    } catch (e) {
      setError((e as Error).message);
    }
  }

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
      const start = new Date(now.getFullYear(), now.getMonth(), 1);
      setFromDate(isoDate(start));
      setToDate(isoDate(now));
    }
  };

  const resetAll = () => {
    setActor('');
    setAction('');
    setTarget('');
    setFromDate('');
    setToDate('');
  };

  return (
    <>
      <div className="heading">
        <div>
          <h1>Nhật ký hoạt động</h1>
          <p>Tra cứu ai đã thao tác gì, lên thẻ/tài khoản nào, vào lúc nào và vì lý do gì.</p>
        </div>
        <button type="button" className="secondary" onClick={load}>
          Làm mới
        </button>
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
          <label>
            Từ ngày
            <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
          </label>
          <label>
            Đến ngày
            <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
            {dateError && <span className="field-error">{dateError}</span>}
          </label>
          <label>
            Người thực hiện
            <input value={actor} onChange={(e) => setActor(e.target.value)} placeholder="vd: admin, staff1..." />
          </label>
          <label>
            Hành động
            <input
              value={action}
              onChange={(e) => setAction(e.target.value)}
              placeholder="vd: KHOA_THE, CAP_LAI_THE, DAT_LAI_PIN..."
            />
          </label>
          <label className="wide">
            Mã thẻ / Mã BN / Tài khoản (đối tượng)
            <input
              value={target}
              onChange={(e) => setTarget(e.target.value)}
              placeholder="vd: HC26000001, BN00000001, staff1..."
            />
          </label>
        </div>

        <div className="actions">
          <button type="button" className="secondary" onClick={resetAll}>
            Đặt lại bộ lọc
          </button>
          <span className="context">Đang hiển thị {logs.length} sự kiện (bấm vào từng dòng để xem chi tiết).</span>
        </div>
      </section>

      <section className="card">
        {loading ? (
          <p className="context">Đang tải nhật ký…</p>
        ) : logs.length === 0 ? (
          <div className="empty-state">
            <p>Không tìm thấy sự kiện nào khớp bộ lọc.</p>
            <button type="button" className="secondary" onClick={resetAll}>
              Đặt lại bộ lọc
            </button>
          </div>
        ) : (
          <div className="scroll">
            <table>
              <thead>
                <tr>
                  <th>Thời gian</th>
                  <th>Người thực hiện</th>
                  <th>Hành động</th>
                  <th>Đối tượng</th>
                </tr>
              </thead>
              <tbody>
                {logs.map((l) => (
                  <>
                    <tr
                      key={l.id}
                      className="row-selectable"
                      onClick={() => setExpandedId(expandedId === l.id ? null : l.id)}
                    >
                      <td>{l.time}</td>
                      <td>
                        <b>{l.actor}</b>
                      </td>
                      <td>{l.action}</td>
                      <td>{l.target ?? '—'}</td>
                    </tr>
                    {expandedId === l.id && (
                      <tr key={`${l.id}-detail`}>
                        <td colSpan={4} style={{ background: '#f8fbfa' }}>
                          <b>Chi tiết / Lý do:</b> {l.detail ?? 'Không có ghi chú thêm'}
                        </td>
                      </tr>
                    )}
                  </>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {hasMore && (
          <div className="actions">
            <button type="button" className="secondary" onClick={loadMore}>
              Tải thêm sự kiện cũ hơn
            </button>
          </div>
        )}
      </section>
    </>
  );
}
