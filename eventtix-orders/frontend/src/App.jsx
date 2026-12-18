import { useEffect, useState } from "react";
import {
  addTickets,
  cancelOrder,
  createOrder,
  fetchEvents,
  fetchHealth,
  fetchOrderAdditions,
  fetchOrders,
  fetchSalesReport,
  payOrder,
} from "./api/ordersApi";

const INITIAL_FORM = {
  eventId: "1",
  customerName: "",
  ticketType: "STANDARD",
  quantity: "1",
};

const STATUS_LABELS = {
  PENDING: "Chờ thanh toán",
  PAID: "Đã thanh toán",
  CANCELLED: "Đã huỷ",
};

const money = (value) => `${Number(value || 0).toLocaleString("vi-VN")} VND`;

export default function App() {
  const [today, setToday] = useState("...");
  const [events, setEvents] = useState([]);
  const [orders, setOrders] = useState([]);
  const [paging, setPaging] = useState({ page: 1, totalPages: 0, totalItems: 0 });
  const [form, setForm] = useState(INITIAL_FORM);
  const [filters, setFilters] = useState({ status: "", ticketType: "", page: 1, size: 10 });
  const [banner, setBanner] = useState(null);
  const [addModal, setAddModal] = useState(null);
  const [historyModal, setHistoryModal] = useState(null);
  const [payModal, setPayModal] = useState(null);
  const [reportFilter, setReportFilter] = useState({ from: "", to: "" });
  const [reportData, setReportData] = useState(null);

  async function refreshList(nextFilters = filters) {
    try {
      const [healthData, ordersData] = await Promise.all([fetchHealth(), fetchOrders(nextFilters)]);
      setToday(healthData.today);
      setOrders(ordersData.orders);
      setPaging({ page: ordersData.page, totalPages: ordersData.totalPages, totalItems: ordersData.totalItems });
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  useEffect(() => {
    refreshList();
    fetchEvents()
      .then((data) => setEvents(data.events))
      .catch((err) => setBanner({ type: "err", text: err.message }));
  }, []);

  async function handleCreate(event) {
    event.preventDefault();
    try {
      const data = await createOrder({ ...form, eventId: Number(form.eventId), quantity: Number(form.quantity) });
      setBanner({ type: "ok", text: `Đã tạo đơn #${data.order.id}` });
      setForm(INITIAL_FORM);
      await refreshList();
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  function changeFilter(field, value) {
    const next = { ...filters, [field]: value, page: field === "page" ? value : 1 };
    setFilters(next);
    refreshList(next);
  }

  async function handleCancel(orderId) {
    try {
      const data = await cancelOrder(orderId);
      const refundText = data.order?.refundAmount > 0 ? ` · Hoàn tiền ${money(data.order.refundAmount)}` : "";
      setBanner({ type: "ok", text: `Đã huỷ đơn #${orderId}${refundText}` });
      await refreshList(filters);
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handleAddTicketsSubmit(event) {
    event.preventDefault();
    if (!addModal) return;
    try {
      const count = Number(addModal.addedTickets);
      const data = await addTickets(addModal.order.id, count);
      setBanner({
        type: "ok",
        text: `Đã thêm ${count} vé cho đơn #${addModal.order.id} · Phí thêm: ${money(data.fee)}`,
      });
      setAddModal(null);
      await refreshList(filters);
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function openHistory(order) {
    try {
      const data = await fetchOrderAdditions(order.id);
      setHistoryModal({ order, history: data.history || [] });
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handlePaySubmit(event) {
    event.preventDefault();
    if (!payModal) return;
    try {
      const data = await payOrder(payModal.order.id, payModal.discountCode);
      const paid = data.order;
      setBanner({
        type: "ok",
        text: `Đã thanh toán đơn #${paid.id} · Giảm: ${money(paid.discount)} · Thực thu: ${money(paid.finalAmount)}`,
      });
      setPayModal(null);
      await refreshList(filters);
    } catch (err) {
      setBanner({ type: "err", text: err.message });
    }
  }

  async function handleFetchReport(event) {
    event.preventDefault();
    try {
      const data = await fetchSalesReport(reportFilter.from, reportFilter.to);
      setReportData(data);
    } catch (err) {
      setReportData(null);
      setBanner({ type: "err", text: err.message });
    }
  }

  return (
    <div>
      <h1>EventTix</h1>
      <div className="meta">Quản lý đơn vé sự kiện · Ngày hệ thống: {today}</div>

      {banner && <div className={`banner ${banner.type}`}>{banner.text}</div>}

      <div className="card">
        <h3>Tạo đơn vé</h3>
        <form className="form-grid" onSubmit={handleCreate}>
          <select value={form.eventId} onChange={(e) => setForm({ ...form, eventId: e.target.value })}>
            {events.map((item) => (
              <option key={item.id} value={item.id}>
                {item.name} ({item.eventDate})
              </option>
            ))}
          </select>
          <input
            placeholder="Tên khách"
            value={form.customerName}
            onChange={(e) => setForm({ ...form, customerName: e.target.value })}
          />
          <span />
          <select value={form.ticketType} onChange={(e) => setForm({ ...form, ticketType: e.target.value })}>
            <option value="STANDARD">STANDARD</option>
            <option value="VIP">VIP</option>
          </select>
          <label>
            Số vé <input type="number" min="1" max="6" value={form.quantity} onChange={(e) => setForm({ ...form, quantity: e.target.value })} />
          </label>
          <button type="submit">Tạo đơn</button>
        </form>
      </div>

      <div className="card">
        <div className="filter-row">
          <select value={filters.status} onChange={(e) => changeFilter("status", e.target.value)}>
            <option value="">Tất cả trạng thái</option>
            {Object.entries(STATUS_LABELS).map(([value, label]) => (
              <option key={value} value={value}>{label}</option>
            ))}
          </select>
          <select value={filters.ticketType} onChange={(e) => changeFilter("ticketType", e.target.value)}>
            <option value="">Tất cả loại vé</option>
            <option value="STANDARD">STANDARD</option>
            <option value="VIP">VIP</option>
          </select>
          <label>
            Số đơn mỗi trang{" "}
            <select value={filters.size} onChange={(e) => changeFilter("size", Number(e.target.value))}>
              <option value={5}>5</option>
              <option value={10}>10</option>
              <option value={20}>20</option>
            </select>
          </label>
        </div>
        <table>
          <thead>
            <tr>
              <th>ID</th><th>Sự kiện</th><th>Ngày</th><th>Khách</th><th>Loại vé</th><th>Số vé</th><th>Tạm tính</th><th>Trạng thái</th><th>Thao tác</th>
            </tr>
          </thead>
          <tbody>
            {orders.map((order) => (
              <tr key={order.id}>
                <td>{order.id}</td>
                <td>
                  {order.event?.name}
                  {order.event?.rescheduled && <span className="badge warn">Đổi giờ</span>}
                </td>
                <td>{order.event?.eventDate}</td>
                <td>{order.customerName}</td>
                <td>{order.ticketType}</td>
                <td>{order.quantity}</td>
                <td>
                  {money(order.ticketAmount + order.addedFee)}
                  {order.status === "PAID" && (
                    <div className="subtext">
                      Thực thu: {money(order.finalAmount)}
                      {order.discountCode ? ` (${order.discountCode}: -${money(order.discount)})` : ""}
                    </div>
                  )}
                </td>
                <td>
                  {STATUS_LABELS[order.status] || order.status}
                  {order.refundAmount > 0 && <div className="subtext">Hoàn: {money(order.refundAmount)}</div>}
                </td>
                <td className="actions">
                  {order.status === "PENDING" && (
                    <button type="button" className="small" onClick={() => setPayModal({ order, discountCode: "" })}>
                      Thanh toán
                    </button>
                  )}
                  <button
                    type="button"
                    className="secondary small"
                    onClick={() => setAddModal({ order, addedTickets: "1" })}
                  >
                    Thêm vé
                  </button>
                  <button type="button" className="secondary small" onClick={() => openHistory(order)}>
                    Lịch sử
                  </button>
                  <button type="button" className="danger small" onClick={() => handleCancel(order.id)}>
                    Huỷ
                  </button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
        <div className="filter-row pager">
          <button className="secondary" disabled={paging.page <= 1} onClick={() => changeFilter("page", paging.page - 1)}>
            Trang trước
          </button>
          <span>
            Trang {paging.page}/{paging.totalPages} · {paging.totalItems} đơn
          </span>
          <button className="secondary" disabled={paging.page >= paging.totalPages} onClick={() => changeFilter("page", paging.page + 1)}>
            Trang sau
          </button>
        </div>
      </div>

      <div className="card">
        <h3>Báo cáo bán vé</h3>
        <form className="filter-row" onSubmit={handleFetchReport}>
          <label>
            Từ ngày{" "}
            <input
              type="date"
              value={reportFilter.from}
              onChange={(e) => setReportFilter({ ...reportFilter, from: e.target.value })}
            />
          </label>
          <label>
            Đến ngày{" "}
            <input
              type="date"
              value={reportFilter.to}
              onChange={(e) => setReportFilter({ ...reportFilter, to: e.target.value })}
            />
          </label>
          <button type="submit">Xem báo cáo</button>
        </form>
        {reportData && (
          <div className="report-grid">
            <div className="stat-box">
              <div className="subtext">Đơn đã thanh toán</div>
              <strong>{reportData.paidOrderCount}</strong>
            </div>
            <div className="stat-box">
              <div className="subtext">Đơn dùng mã giảm</div>
              <strong>{reportData.discountedOrderCount}</strong>
            </div>
            <div className="stat-box">
              <div className="subtext">Tỷ lệ dùng mã</div>
              <strong>{reportData.discountRatePercent}%</strong>
            </div>
            <div className="stat-box">
              <div className="subtext">Doanh thu</div>
              <strong>{money(reportData.totalRevenue)}</strong>
            </div>
          </div>
        )}
      </div>

      {payModal && (
        <div className="modal-backdrop" onClick={() => setPayModal(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <h3>Thanh toán đơn #{payModal.order.id}</h3>
            <p className="subtext">
              {payModal.order.event?.name} · {payModal.order.quantity} vé {payModal.order.ticketType} · Tạm tính:{" "}
              {money(payModal.order.ticketAmount + payModal.order.addedFee)}
            </p>
            <form onSubmit={handlePaySubmit} className="modal-form">
              <label>
                Mã giảm giá (tuỳ chọn, VD: TIX10){" "}
                <input
                  placeholder="Để trống nếu không có mã"
                  value={payModal.discountCode}
                  onChange={(e) => setPayModal({ ...payModal, discountCode: e.target.value })}
                />
              </label>
              <div className="actions">
                <button type="submit">Xác nhận thanh toán</button>
                <button type="button" className="secondary" onClick={() => setPayModal(null)}>
                  Đóng
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {addModal && (
        <div className="modal-backdrop" onClick={() => setAddModal(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <h3>Thêm vé cho đơn #{addModal.order.id}</h3>
            <p className="subtext">
              {addModal.order.event?.name} · {addModal.order.ticketType} · Hiện tại: {addModal.order.quantity} vé (đã thêm {addModal.order.addCount}/2 lần)
            </p>
            <form onSubmit={handleAddTicketsSubmit} className="modal-form">
              <label>
                Số vé thêm (1–6){" "}
                <input
                  type="number"
                  min="1"
                  max="6"
                  value={addModal.addedTickets}
                  onChange={(e) => setAddModal({ ...addModal, addedTickets: e.target.value })}
                />
              </label>
              <div className="actions">
                <button type="submit">Xác nhận thêm</button>
                <button type="button" className="secondary" onClick={() => setAddModal(null)}>
                  Đóng
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {historyModal && (
        <div className="modal-backdrop" onClick={() => setHistoryModal(null)}>
          <div className="modal" onClick={(e) => e.stopPropagation()}>
            <h3>Lịch sử thêm vé — Đơn #{historyModal.order.id}</h3>
            {historyModal.history.length === 0 ? (
              <p className="subtext">
                {historyModal.order.addCount > 0
                  ? `Đã có ${historyModal.order.addCount} lần thêm trước đó (chưa có bản ghi chi tiết)`
                  : "Chưa có lần thêm vé nào."}
              </p>
            ) : (
              <table>
                <thead>
                  <tr>
                    <th>Trước → Sau</th>
                    <th>Số vé thêm</th>
                    <th>Phí</th>
                    <th>Ngày thêm</th>
                  </tr>
                </thead>
                <tbody>
                  {historyModal.history.map((item) => (
                    <tr key={item.id}>
                      <td>{item.previousQuantity} → {item.newQuantity}</td>
                      <td>{item.addedTickets}</td>
                      <td>{money(item.fee)}</td>
                      <td>{item.addedDate}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
            <div className="actions" style={{ marginTop: 12 }}>
              <button type="button" className="secondary" onClick={() => setHistoryModal(null)}>
                Đóng
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
