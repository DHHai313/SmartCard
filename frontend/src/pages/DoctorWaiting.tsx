import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api, getSession } from '../lib/api';

type WaitingItem = {
  id: number;
  code: string;
  fullName: string;
  reason: string;
  time: string;
  hasDraft?: boolean;
  draftSavedAt?: string | null;
};

export function DoctorWaiting() {
  const navigate = useNavigate();
  const activeKey = 'doctor-active-visit:' + (getSession()?.username ?? '');

  const [waiting, setWaiting] = useState<WaitingItem[]>([]);
  const [query, setQuery] = useState('');
  const [updatedAt, setUpdatedAt] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    setError('');
    try {
      const list = await api.get<WaitingItem[]>('/doctor/waiting');
      setWaiting(list);
      setUpdatedAt(new Date().toLocaleTimeString('vi-VN', { hour: '2-digit', minute: '2-digit', second: '2-digit' }));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
    const t = window.setInterval(load, 15_000);
    return () => clearInterval(t);
  }, [load]);

  const savedId = Number(sessionStorage.getItem(activeKey)) || 0;
  const resumeVisit =
    waiting.find((w) => w.id === savedId && w.hasDraft) ??
    waiting.find((w) => w.hasDraft) ??
    waiting.find((w) => w.id === savedId) ??
    null;

  const filtered = waiting.filter((w) => {
    const k = query.trim().toLowerCase();
    return !k || w.code.toLowerCase().includes(k) || w.fullName.toLowerCase().includes(k);
  });

  const openVisit = (item: WaitingItem) => {
    sessionStorage.setItem(activeKey, String(item.id));
    navigate(`/doctor/exam?visit=${item.id}`);
  };

  return (
    <>
      <div className="heading">
        <div>
          <h1>Hàng chờ khám</h1>
          <p>
            Tự động làm mới mỗi 15 giây.{updatedAt ? ` Cập nhật gần nhất lúc ${updatedAt}.` : ''}
          </p>
        </div>
        <button type="button" className="secondary" onClick={load}>
          Làm mới ngay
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

      {resumeVisit && (
        <div className="station-banner" role="status">
          <div className="station-banner-info">
            <div>
              <b>
                Đang có lượt khám dở: {resumeVisit.fullName} ({resumeVisit.code})
              </b>
              <span>
                Lý do: {resumeVisit.reason}
                {resumeVisit.draftSavedAt ? ` · Bản nháp lưu lúc ${resumeVisit.draftSavedAt}` : ''}
              </span>
            </div>
          </div>
          <button type="button" onClick={() => openVisit(resumeVisit)}>
            Tiếp tục khám – {resumeVisit.fullName} ({resumeVisit.code})
          </button>
        </div>
      )}

      <section className="card">
        <label>
          Tìm bệnh nhân trong hàng chờ theo tên hoặc mã bệnh nhân
          <input
            value={query}
            onChange={(e) => setQuery(e.target.value)}
            placeholder="vd: BN00000001, Nguyễn Minh Anh..."
          />
        </label>

        {loading && waiting.length === 0 ? (
          <p className="context">Đang tải hàng chờ…</p>
        ) : filtered.length === 0 ? (
          <div className="empty-state">
            <p>{query.trim() ? 'Không có bệnh nhân nào khớp từ khóa.' : 'Hàng chờ đang trống.'}</p>
          </div>
        ) : (
          <>
            <div className="scroll desktop-table">
              <table>
                <thead>
                  <tr>
                    <th>Giờ tiếp nhận</th>
                    <th>Họ tên</th>
                    <th>Mã bệnh nhân</th>
                    <th>Lý do khám</th>
                    <th>Trạng thái</th>
                    <th />
                  </tr>
                </thead>
                <tbody>
                  {filtered.map((v) => (
                    <tr key={v.id}>
                      <td>{v.time}</td>
                      <td>
                        <b>{v.fullName}</b>
                      </td>
                      <td>{v.code}</td>
                      <td>{v.reason}</td>
                      <td>
                        {v.hasDraft ? (
                          <span className="pill warn">Có bản nháp</span>
                        ) : (
                          <span className="pill">Chờ khám</span>
                        )}
                      </td>
                      <td>
                        <button type="button" onClick={() => openVisit(v)}>
                          {v.hasDraft ? 'Tiếp tục khám' : 'Mở lượt khám'}
                        </button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="mobile-list">
              {filtered.map((v) => (
                <article className="mobile-card" key={v.id}>
                  <div className="mobile-card-head">
                    <div>
                      <b>{v.fullName}</b>
                      <small>
                        {v.code} · Tiếp nhận {v.time}
                      </small>
                    </div>
                    {v.hasDraft ? (
                      <span className="pill warn">Có bản nháp</span>
                    ) : (
                      <span className="pill">Chờ khám</span>
                    )}
                  </div>
                  <p className="context">Lý do khám: {v.reason}</p>
                  <div className="actions">
                    <button type="button" onClick={() => openVisit(v)}>
                      {v.hasDraft ? 'Tiếp tục khám' : 'Mở lượt khám'}
                    </button>
                  </div>
                </article>
              ))}
            </div>
          </>
        )}
      </section>
    </>
  );
}
