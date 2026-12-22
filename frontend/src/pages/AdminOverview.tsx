import { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '../lib/api';

type Dashboard = {
  patients: number;
  activeCards: number;
  lockedCards: number;
  unpaidInvoices: number;
  pendingCards: number;
  activeStaff: number;
  failedCommands?: number;
};

type FailedCmd = {
  id: number;
  kind: string;
  status: string;
  note: string | null;
  code: string | null;
  patientCode: string | null;
  fullName: string | null;
  stationName: string;
  time: string;
};

const KIND_LABEL: Record<string, string> = {
  ISSUE: 'Cấp thẻ',
  RESET_PIN: 'Đặt lại PIN',
  CHECK_IN: 'Tiếp nhận',
  TOPUP: 'Nạp tiền',
  PAY: 'Thanh toán',
  REFUND: 'Hoàn tiền',
  TRANSFER: 'Chuyển số dư',
  VIEW: 'Đọc thẻ',
  CHANGE_PIN: 'Đổi PIN',
};

export function AdminOverview() {
  const navigate = useNavigate();
  const [summary, setSummary] = useState<Dashboard | null>(null);
  const [failed, setFailed] = useState<FailedCmd[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');

  const load = useCallback(async () => {
    setLoading(true);
    setError('');
    try {
      const [d, f] = await Promise.all([
        api.get<Dashboard>('/admin/dashboard'),
        api.get<FailedCmd[]>('/admin/failed-commands').catch(() => []),
      ]);
      setSummary(d);
      setFailed(f);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  return (
    <>
      <div className="heading">
        <div>
          <h1>Tổng quan</h1>
          <p>Các việc cần xử lý ngay, lệnh thẻ cần kiểm tra và chỉ số vận hành tổng quan.</p>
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

      {loading && !summary ? (
        <section className="card">
          <p className="context">Đang tải dữ liệu tổng quan…</p>
        </section>
      ) : (
        <>
          <section className="grid three" aria-label="Việc cần xử lý ngay">
            <article
              className="metric row-selectable"
              style={{ borderColor: '#bfe6d8', background: '#f5fbf8' }}
              onClick={() => navigate('/cards?tab=pending')}
            >
              <b>{summary?.pendingCards ?? 0}</b>
              <span>Hồ sơ chờ cấp thẻ lần đầu →</span>
            </article>
            <article
              className="metric row-selectable"
              onClick={() => navigate('/cards?tab=issued')}
            >
              <b>{summary?.lockedCards ?? 0}</b>
              <span>Thẻ đang khóa cần hỗ trợ →</span>
            </article>
            <article
              className="metric row-selectable"
              onClick={() => navigate('/audit')}
            >
              <b>{summary?.failedCommands ?? failed.length}</b>
              <span>Lệnh thẻ thất bại / hết hạn →</span>
            </article>
          </section>

          <section className="card">
            <div className="heading">
              <h2>Lệnh thẻ cần kiểm tra ({failed.length})</h2>
            </div>
            {failed.length === 0 ? (
              <p className="context">Không có lệnh thẻ thất bại hoặc hết hạn gần đây.</p>
            ) : (
              <div className="scroll">
                <table>
                  <thead>
                    <tr>
                      <th>Thời điểm</th>
                      <th>Quầy</th>
                      <th>Loại lệnh</th>
                      <th>Bệnh nhân / Mã</th>
                      <th>Trạng thái</th>
                      <th>Ghi chú</th>
                      <th />
                    </tr>
                  </thead>
                  <tbody>
                    {failed.map((c) => (
                      <tr key={c.id}>
                        <td>{c.time}</td>
                        <td>{c.stationName}</td>
                        <td>{KIND_LABEL[c.kind] ?? c.kind}</td>
                        <td>
                          {c.fullName ? (
                            <>
                              <b>{c.fullName}</b>
                              <small>{c.patientCode}</small>
                            </>
                          ) : (
                            c.code ?? '—'
                          )}
                        </td>
                        <td>
                          <span className={c.status === 'FAILED' ? 'pill danger' : 'pill warn'}>
                            {c.status === 'FAILED' ? 'Thất bại' : 'Hết hạn'}
                          </span>
                        </td>
                        <td>{c.note ?? '—'}</td>
                        <td>
                          <button
                            type="button"
                            className="secondary"
                            onClick={() =>
                              c.patientCode
                                ? navigate(`/cards?tab=issued&patient=${encodeURIComponent(c.patientCode)}`)
                                : navigate(`/audit?target=${encodeURIComponent(c.code ?? '')}`)
                            }
                          >
                            Xem chi tiết
                          </button>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            )}
          </section>

          {summary && (
            <section className="card">
              <h2>Số liệu tổng quan</h2>
              <div className="grid four" style={{ marginBottom: 0 }}>
                <div className="metric">
                  <b>{summary.patients}</b>
                  <span>Tổng bệnh nhân</span>
                </div>
                <div className="metric">
                  <b>{summary.activeCards}</b>
                  <span>Thẻ đang hoạt động</span>
                </div>
                <div className="metric">
                  <b>{summary.unpaidInvoices}</b>
                  <span>Hóa đơn chưa thu</span>
                </div>
                <div className="metric">
                  <b>{summary.activeStaff}</b>
                  <span>Nhân sự đang hoạt động</span>
                </div>
              </div>
            </section>
          )}
        </>
      )}
    </>
  );
}
