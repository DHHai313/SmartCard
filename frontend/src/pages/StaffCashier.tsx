import { useCallback, useEffect, useState } from 'react';
import { api, getSession, money } from '../lib/api';
import { CommandBox } from '../lib/CommandBox';
import { useStation } from '../lib/StationPicker';
import { CommandStatus } from '../lib/useCommand';

type Tab = 'unpaid' | 'paid';
type DateMode = 'all' | 'day' | 'month' | 'year' | 'range';

type InvoiceItem = {
  code: string;
  total: number;
  status: 'UNPAID' | 'PROCESSING' | 'PAID';
  paidMethod: 'CARD' | 'CASH' | null;
  patientCode: string;
  fullName: string;
  createdDate: string | null;
  createdAt: string | null;
  paidDate: string | null;
  paidAt: string | null;
  commandId: number | null;
};

type SearchResult = {
  count: number;
  totalAmount: number;
  items: InvoiceItem[];
};

type InvoiceDetail = InvoiceItem & {
  birthDate: string;
  phone: string;
  items: { name: string; quantity: number; price: number }[];
};

function todayIso() {
  const now = new Date();
  const y = now.getFullYear();
  const m = String(now.getMonth() + 1).padStart(2, '0');
  const d = String(now.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function fmtVi(iso: string) {
  const [y, m, d] = iso.split('-');
  return y && m && d ? `${d}/${m}/${y}` : iso;
}

function lastDayOfMonth(year: number, month: number) {
  const d = new Date(year, month, 0).getDate();
  return `${year}-${String(month).padStart(2, '0')}-${String(d).padStart(2, '0')}`;
}

function computeRange(mode: DateMode, day: string, month: number, year: number, from: string, to: string) {
  if (mode === 'all') return { from: '', to: '', label: 'Toàn bộ thời gian', error: '' };
  if (mode === 'day') {
    return { from: day, to: day, label: `Ngày ${fmtVi(day)}`, error: '' };
  }
  if (mode === 'month') {
    const f = `${year}-${String(month).padStart(2, '0')}-01`;
    const t = lastDayOfMonth(year, month);
    return { from: f, to: t, label: `Tháng ${String(month).padStart(2, '0')}/${year}`, error: '' };
  }
  if (mode === 'year') {
    return { from: `${year}-01-01`, to: `${year}-12-31`, label: `Năm ${year}`, error: '' };
  }
  if (from && to && to < from) {
    return { from, to, label: '', error: 'Ngày kết thúc không được sớm hơn ngày bắt đầu.' };
  }
  const label =
    from && to
      ? `Từ ${fmtVi(from)} đến ${fmtVi(to)}`
      : from
        ? `Từ ${fmtVi(from)}`
        : to
          ? `Đến ${fmtVi(to)}`
          : 'Khoảng tùy chọn';
  return { from, to, label, error: '' };
}

export function StaffCashier() {
  const { stationId, stationName } = useStation();
  const storageKey = 'cashier-command:' + (getSession()?.username ?? '');

  const now = new Date();
  const today = todayIso();

  const [tab, setTab] = useState<Tab>('unpaid');
  const [q, setQ] = useState('');
  const [dateMode, setDateMode] = useState<DateMode>('all'); // Cần thu mặc định Toàn bộ thời gian
  const [day, setDay] = useState(today);
  const [month, setMonth] = useState(now.getMonth() + 1);
  const [year, setYear] = useState(now.getFullYear());
  const [fromDate, setFromDate] = useState(today);
  const [toDate, setToDate] = useState(today);
  const [statusFilter, setStatusFilter] = useState('');
  const [methodFilter, setMethodFilter] = useState('');
  const [mobileFilterOpen, setMobileFilterOpen] = useState(false);

  const [data, setData] = useState<SearchResult>({ count: 0, totalAmount: 0, items: [] });
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState('');
  const [message, setMessage] = useState('');
  const [busy, setBusy] = useState(false);

  const [selectedCode, setSelectedCode] = useState<string | null>(null);
  const [detail, setDetail] = useState<InvoiceDetail | null>(null);
  const [loadingDetail, setLoadingDetail] = useState(false);

  const [commandId, setCommandId] = useState<number | null>(() => {
    const saved = Number(sessionStorage.getItem(storageKey));
    return saved > 0 ? saved : null;
  });

  const range = computeRange(dateMode, day, month, year, fromDate, toDate);

  const switchTab = (next: Tab) => {
    setTab(next);
    setSelectedCode(null);
    setDetail(null);
    setStatusFilter('');
    setMethodFilter('');
    if (next === 'unpaid') {
      setDateMode('all');
    } else {
      setDateMode('day');
      setDay(todayIso());
    }
  };

  const resetFilters = () => {
    setQ('');
    setStatusFilter('');
    setMethodFilter('');
    const t = todayIso();
    const d = new Date();
    setDay(t);
    setMonth(d.getMonth() + 1);
    setYear(d.getFullYear());
    setFromDate(t);
    setToDate(t);
    setDateMode(tab === 'unpaid' ? 'all' : 'day');
  };

  const loadList = useCallback(async () => {
    if (range.error) return;
    setLoading(true);
    setError('');
    try {
      const params = new URLSearchParams({ tab, q: q.trim() });
      if (tab === 'unpaid' && statusFilter) params.set('status', statusFilter);
      if (tab === 'paid' && methodFilter) params.set('method', methodFilter);
      if (range.from) params.set('from', range.from);
      if (range.to) params.set('to', range.to);
      const res = await api.get<SearchResult>('/staff/invoices/search?' + params.toString());
      setData(res);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoading(false);
    }
  }, [tab, q, statusFilter, methodFilter, range.from, range.to, range.error]);

  useEffect(() => {
    const t = setTimeout(loadList, 200);
    return () => clearTimeout(t);
  }, [loadList]);

  const loadDetail = useCallback(async (code: string) => {
    setLoadingDetail(true);
    setError('');
    try {
      setDetail(await api.get<InvoiceDetail>('/staff/invoices/' + code));
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setLoadingDetail(false);
    }
  }, []);

  const openDetail = (code: string) => {
    setSelectedCode(code);
    setMessage('');
    loadDetail(code);
  };

  const trackCommand = (id: number) => {
    sessionStorage.setItem(storageKey, String(id));
    setCommandId(id);
  };

  const handleCommandDone = useCallback(
    (c: CommandStatus) => {
      sessionStorage.removeItem(storageKey);
      setMessage(`Đã thanh toán hóa đơn ${c.code ?? ''} bằng thẻ.`);
      loadList();
      if (selectedCode) loadDetail(selectedCode);
    },
    [loadList, loadDetail, selectedCode, storageKey],
  );

  const handleCommandSettled = useCallback(() => {
    sessionStorage.removeItem(storageKey);
    loadList();
    if (selectedCode) loadDetail(selectedCode);
  }, [loadList, loadDetail, selectedCode, storageKey]);

  async function payByCard(code: string) {
    if (!stationId) {
      setError('Chưa chọn quầy làm việc.');
      return;
    }
    setBusy(true);
    setError('');
    setMessage('');
    try {
      const r = await api.post<{ commandId: number }>('/staff/pay-card', { code, stationId });
      trackCommand(r.commandId);
      await loadList();
      await loadDetail(code);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  async function payByCash(inv: InvoiceDetail) {
    if (!window.confirm(`Xác nhận đã nhận đủ ${money(inv.total)} tiền mặt cho hóa đơn ${inv.code}?`)) return;
    setBusy(true);
    setError('');
    setMessage('');
    try {
      await api.post('/staff/pay-cash/' + inv.code);
      setMessage(`Đã thu tiền mặt hóa đơn ${inv.code} (${money(inv.total)}).`);
      await loadList();
      await loadDetail(inv.code);
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }

  const dateLabel = tab === 'unpaid' ? 'Ngày lập hóa đơn' : 'Ngày thanh toán';

  if (selectedCode) {
    return (
      <>
        <div className="heading">
          <div>
            <p className="eyebrow">THU NGÂN · {stationName.toUpperCase()}</p>
            <h1>Chi tiết hóa đơn {selectedCode}</h1>
          </div>
          <button
            type="button"
            className="secondary"
            onClick={() => {
              setSelectedCode(null);
              setDetail(null);
            }}
          >
            ← Quay lại danh sách
          </button>
        </div>

        {message && (
          <p className="success" role="status">
            {message}
          </p>
        )}
        {error && (
          <div className="error inline" role="alert">
            <span>{error}</span>
            <button type="button" className="secondary" onClick={() => loadDetail(selectedCode)}>
              Thử lại
            </button>
          </div>
        )}

        <CommandBox id={commandId} onDone={handleCommandDone} onSettled={handleCommandSettled} />

        {loadingDetail || !detail ? (
          <section className="card">
            <p className="context">Đang tải chi tiết hóa đơn…</p>
          </section>
        ) : (
          <section className="card">
            <div className="heading">
              <div>
                <h2>{detail.fullName}</h2>
                <p className="context">
                  Mã BN: <b>{detail.patientCode}</b> · Sinh {fmtVi(detail.birthDate)} · SĐT {detail.phone}
                </p>
                <p className="context">Ngày lập: {detail.createdAt ?? 'Chưa rõ ngày lập'}</p>
              </div>
              <div>
                {detail.status === 'PAID' ? (
                  <span className="pill">Đã thu</span>
                ) : detail.status === 'PROCESSING' ? (
                  <span className="pill warn">Đang chờ xác nhận</span>
                ) : (
                  <span className="pill warn">Chưa thu</span>
                )}
              </div>
            </div>

            <h3>Các khoản phí</h3>
            <div className="scroll">
              <table>
                <thead>
                  <tr>
                    <th>Khoản mục</th>
                    <th>SL</th>
                    <th>Đơn giá</th>
                    <th>Thành tiền</th>
                  </tr>
                </thead>
                <tbody>
                  {detail.items.map((it, idx) => (
                    <tr key={idx}>
                      <td>{it.name}</td>
                      <td>{it.quantity}</td>
                      <td>{money(it.price)}</td>
                      <td>{money(it.price * it.quantity)}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="summary-strip" style={{ marginTop: 14 }}>
              <span>Tổng tiền hóa đơn</span>
              <b style={{ fontSize: 18 }}>{money(detail.total)}</b>
            </div>

            {detail.status === 'UNPAID' && (
              <div className="actions">
                <button type="button" disabled={!stationId || busy} onClick={() => payByCard(detail.code)}>
                  Thu bằng thẻ
                </button>
                <button type="button" className="secondary" disabled={busy} onClick={() => payByCash(detail)}>
                  Thu tiền mặt
                </button>
              </div>
            )}

            {detail.status === 'PROCESSING' && (
              <div className="pin-request" role="status">
                <b>Đang chờ xác nhận từ thẻ</b> (khóa thu tiền mặt để tránh thu hai lần).
                {detail.commandId && (
                  <div className="actions">
                    <button type="button" onClick={() => trackCommand(detail.commandId!)}>
                      Theo dõi giao dịch #{detail.commandId}
                    </button>
                  </div>
                )}
              </div>
            )}

            {detail.status === 'PAID' && (
              <div className="success" role="status">
                Đã thu lúc <b>{detail.paidAt ?? '—'}</b> · Phương thức:{' '}
                <b>{detail.paidMethod === 'CARD' ? 'Thẻ bệnh nhân' : 'Tiền mặt'}</b>.
              </div>
            )}
          </section>
        )}
      </>
    );
  }

  return (
    <>
      <div className="heading">
        <div>
          <p className="eyebrow">NHÂN VIÊN · {stationName.toUpperCase()}</p>
          <h1>Thu ngân</h1>
          <p>Theo dõi hóa đơn cần thu và đối chiếu lịch sử hóa đơn đã thanh toán.</p>
        </div>
        <button type="button" className="secondary" onClick={loadList}>
          Làm mới
        </button>
      </div>

      {message && (
        <p className="success" role="status">
          {message}
        </p>
      )}
      {error && (
        <div className="error inline" role="alert">
          <span>{error}</span>
          <button type="button" className="secondary" onClick={loadList}>
            Thử lại
          </button>
        </div>
      )}

      <CommandBox id={commandId} onDone={handleCommandDone} onSettled={handleCommandSettled} />

      <section className="card">
        <div className="tabs" role="tablist">
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'unpaid'}
            className={tab === 'unpaid' ? 'tab-btn active' : 'tab-btn'}
            onClick={() => switchTab('unpaid')}
          >
            Cần thu
          </button>
          <button
            type="button"
            role="tab"
            aria-selected={tab === 'paid'}
            className={tab === 'paid' ? 'tab-btn active' : 'tab-btn'}
            onClick={() => switchTab('paid')}
          >
            Đã thu
          </button>
        </div>

        <label>
          Tìm mã hóa đơn, mã bệnh nhân hoặc họ tên
          <input
            value={q}
            onChange={(e) => setQ(e.target.value)}
            placeholder="vd: HD000001, BN00000001, Nguyễn Minh Anh..."
          />
        </label>

        <div className="inline" style={{ marginBottom: 8 }}>
          <button
            type="button"
            className="secondary filter-toggle"
            onClick={() => setMobileFilterOpen((o) => !o)}
          >
            {mobileFilterOpen ? 'Đóng bộ lọc' : 'Bộ lọc'}
          </button>
          <span className="active-filter-summary">
            {dateLabel}: {range.error ? 'Chưa hợp lệ' : range.label}
          </span>
        </div>

        <div className={mobileFilterOpen ? 'filter-panel' : 'filter-panel mobile-hidden'}>
          <div className="chips" aria-label="Chọn nhanh thời gian">
            <span className="context">{dateLabel}:</span>
            <button
              type="button"
              className={dateMode === 'day' && day === today ? 'chip-btn active' : 'chip-btn'}
              onClick={() => {
                setDateMode('day');
                setDay(todayIso());
              }}
            >
              Hôm nay
            </button>
            <button
              type="button"
              className={
                dateMode === 'month' && month === now.getMonth() + 1 && year === now.getFullYear()
                  ? 'chip-btn active'
                  : 'chip-btn'
              }
              onClick={() => {
                setDateMode('month');
                setMonth(now.getMonth() + 1);
                setYear(now.getFullYear());
              }}
            >
              Tháng này
            </button>
            <button
              type="button"
              className={dateMode === 'all' ? 'chip-btn active' : 'chip-btn'}
              onClick={() => setDateMode('all')}
            >
              Toàn bộ thời gian
            </button>
          </div>

          <div className="form-grid">
            <label>
              Kiểu lọc thời gian
              <select value={dateMode} onChange={(e) => setDateMode(e.target.value as DateMode)}>
                <option value="all">Toàn bộ thời gian</option>
                <option value="day">Theo ngày</option>
                <option value="month">Theo tháng</option>
                <option value="year">Theo năm</option>
                <option value="range">Khoảng tùy chọn</option>
              </select>
            </label>

            {tab === 'unpaid' ? (
              <label>
                Trạng thái
                <select value={statusFilter} onChange={(e) => setStatusFilter(e.target.value)}>
                  <option value="">Tất cả trạng thái</option>
                  <option value="UNPAID">Chưa thu</option>
                  <option value="PROCESSING">Đang chờ xác nhận</option>
                </select>
              </label>
            ) : (
              <label>
                Phương thức thanh toán
                <select value={methodFilter} onChange={(e) => setMethodFilter(e.target.value)}>
                  <option value="">Tất cả phương thức</option>
                  <option value="CARD">Thẻ</option>
                  <option value="CASH">Tiền mặt</option>
                </select>
              </label>
            )}

            {dateMode === 'day' && (
              <label>
                Chọn ngày
                <input type="date" value={day} onChange={(e) => setDay(e.target.value)} />
              </label>
            )}

            {dateMode === 'month' && (
              <>
                <label>
                  Tháng
                  <select value={month} onChange={(e) => setMonth(Number(e.target.value))}>
                    {Array.from({ length: 12 }, (_, i) => i + 1).map((m) => (
                      <option key={m} value={m}>
                        Tháng {m}
                      </option>
                    ))}
                  </select>
                </label>
                <label>
                  Năm
                  <input
                    type="number"
                    min={2020}
                    max={2100}
                    value={year}
                    onChange={(e) => setYear(Number(e.target.value))}
                  />
                </label>
              </>
            )}

            {dateMode === 'year' && (
              <label>
                Năm
                <input
                  type="number"
                  min={2020}
                  max={2100}
                  value={year}
                  onChange={(e) => setYear(Number(e.target.value))}
                />
              </label>
            )}

            {dateMode === 'range' && (
              <>
                <label>
                  Từ ngày
                  <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
                </label>
                <label>
                  Đến ngày
                  <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
                  {range.error && <span className="field-error">{range.error}</span>}
                </label>
              </>
            )}
          </div>

          <div className="actions">
            <button type="button" className="secondary" onClick={resetFilters}>
              Đặt lại
            </button>
          </div>
        </div>

        <div className="summary-strip">
          <span>
            Số hóa đơn khớp bộ lọc: <b>{data.count}</b>
          </span>
          <span>
            Tổng tiền: <b>{money(data.totalAmount)}</b>
          </span>
        </div>

        {loading ? (
          <p className="context">Đang tải danh sách hóa đơn…</p>
        ) : data.items.length === 0 ? (
          <div className="empty-state">
            <p>
              Không có hóa đơn nào trong phạm vi <b>{range.label || 'đã chọn'}</b>.
            </p>
            <button type="button" className="secondary" onClick={resetFilters}>
              Đặt lại bộ lọc
            </button>
          </div>
        ) : (
          <>
            <div className="scroll desktop-table">
              <table>
                <thead>
                  <tr>
                    <th>Bệnh nhân</th>
                    <th>Mã hóa đơn</th>
                    <th>{dateLabel}</th>
                    <th>Số tiền</th>
                    <th>Trạng thái</th>
                  </tr>
                </thead>
                <tbody>
                  {data.items.map((inv) => (
                    <tr key={inv.code} className="row-selectable" onClick={() => openDetail(inv.code)}>
                      <td>
                        <b>{inv.fullName}</b>
                        <small>{inv.patientCode}</small>
                      </td>
                      <td>{inv.code}</td>
                      <td>
                        {tab === 'unpaid'
                          ? (inv.createdDate ?? 'Chưa rõ ngày lập')
                          : (inv.paidDate ?? '—')}
                      </td>
                      <td>
                        <b>{money(inv.total)}</b>
                      </td>
                      <td>
                        {inv.status === 'PAID' ? (
                          <span className="pill">
                            Đã thu ({inv.paidMethod === 'CARD' ? 'Thẻ' : 'Tiền mặt'})
                          </span>
                        ) : inv.status === 'PROCESSING' ? (
                          <span className="pill warn">Đang chờ xác nhận</span>
                        ) : (
                          <span className="pill warn">Chưa thu</span>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <div className="mobile-list">
              {data.items.map((inv) => (
                <article
                  key={inv.code}
                  className="mobile-item row-selectable"
                  onClick={() => openDetail(inv.code)}
                >
                  <div className="mobile-item-head">
                    <b>{inv.fullName}</b>
                    <b>{money(inv.total)}</b>
                  </div>
                  <div className="context">
                    {inv.patientCode} · {inv.code} ·{' '}
                    {tab === 'unpaid' ? (inv.createdDate ?? 'Chưa rõ ngày lập') : (inv.paidDate ?? '—')}
                  </div>
                  <div>
                    {inv.status === 'PAID' ? (
                      <span className="pill">
                        Đã thu ({inv.paidMethod === 'CARD' ? 'Thẻ' : 'Tiền mặt'})
                      </span>
                    ) : inv.status === 'PROCESSING' ? (
                      <span className="pill warn">Đang chờ xác nhận</span>
                    ) : (
                      <span className="pill warn">Chưa thu</span>
                    )}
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
