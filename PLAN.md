# PLAN.md — Kế hoạch triển khai EventTix Orders

> **Nguyên tắc chung:** Tuân thủ nghiêm ngặt `AGENT.md` và các spec trong `specs/`. Mỗi bước làm xong phải biên dịch, chạy kiểm chứng thực tế (lưu output thật), kiểm tra `git status` / `git diff --stat`, rồi mới chuyển sang bước tiếp theo. Không sửa `starter-kit/sample-agent.diff`, `starter-kit/eventtix-orders/database/init.sql`, hoặc `.env`.

---

## Bước 1 — Mục 4.1: Sửa lỗi phân trang, lọc `ticketType` & Huỷ đơn
**Spec tham chiếu:** `specs/01-pagination-filter-cancel.spec.md`

### File dự kiến sửa
- **Backend (`starter-kit/eventtix-orders/backend/src/main/java/com/eventtix/`):**
  - `controller/TicketOrderController.java` — nhận `page`, `size` dạng `String` để validate chặt (tránh lỗi 400/500 mặc định của Spring), thêm param `ticketType`; thêm `POST /api/orders/{id}/cancel`.
  - `service/TicketOrderService.java` — sửa `listOrders(...)` (tính `totalPages` làm tròn lên, xử lý `page > totalPages` trả `orders: []`, lọc kết hợp `status` + `ticketType`, sắp xếp tăng dần theo `id`); thêm `cancelOrder(...)` (kiểm tra `id`, trạng thái `PENDING` hoặc `PAID` + `rescheduled == true`, điều kiện `daysBeforeEvent >= 3`, cập nhật `status = CANCELLED`, `refundAmount` tương ứng trong `@Transactional`).
  - `exception/GlobalExceptionHandler.java` — đảm bảo mọi lỗi validate/kiểu tham số trả JSON `{"error": "..."}` đúng mã `400`/`404`/`409`.
- **Frontend (`starter-kit/eventtix-orders/frontend/src/`):**
  - `api/ordersApi.js` — truyền `ticketType` trong `fetchOrders(...)`, thêm `cancelOrder(id)`.
  - `App.jsx` — thêm `<select>` lọc `ticketType` (`Tất cả`, `STANDARD`, `VIP`), reset `page = 1` khi đổi bộ lọc/size, hiển thị nút **Huỷ** trên từng dòng đơn và thông báo lỗi/thành công từ API.
  - `styles.css` — bổ sung style cho nút hành động / badge nếu cần.

### Lệnh kiểm chứng
```powershell
# 1. Compile Backend
cd starter-kit\eventtix-orders\backend
.\gradlew.bat compileJava

# 2. Build Frontend
cd ..\frontend
npm run build

# 3. Kiểm thử API (khi backend đang chạy trên cổng 8080)
curl.exe -s "http://localhost:8080/api/orders?page=5&size=5"
curl.exe -s "http://localhost:8080/api/orders?page=6&size=5"
curl.exe -i -s "http://localhost:8080/api/orders?page=0"
curl.exe -i -s "http://localhost:8080/api/orders?page=abc"
curl.exe -i -s "http://localhost:8080/api/orders?ticketType=GOLD"
curl.exe -s "http://localhost:8080/api/orders?ticketType=VIP&status=PAID"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/1/cancel"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/1/cancel"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/5/cancel"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/6/cancel"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/999/cancel"
```

---

## Bước 2 — Mục 4.2: Thêm vé có tính phí & Lưu lịch sử (`ticket_addition_history`)
**Spec tham chiếu:** `specs/02-add-tickets-history.spec.md`

### File dự kiến tạo mới / sửa
- **Backend (`starter-kit/eventtix-orders/backend/src/main/java/com/eventtix/`):**
  - *Tạo mới:* `model/TicketAdditionHistory.java` (entity ánh xạ bảng `ticket_addition_history`, tự tạo bảng qua JPA `ddl-auto=update`).
  - *Tạo mới:* `repository/TicketAdditionHistoryRepository.java` (truy vấn lịch sử theo `orderId` sắp xếp tăng dần theo `id`).
  - *Tạo mới:* `dto/AddTicketsRequest.java` (hoặc parse JSON/Map/JsonNode chặt để từ chối `"2"`, `2.5`, `true`, `null`, thiếu field).
  - *Sửa:* `repository/EventRepository.java` — thêm method lấy `Event` với `@Lock(LockModeType.PESSIMISTIC_WRITE)` để khoá bi quan khi kiểm tra sức chứa.
  - *Sửa:* `service/TicketOrderService.java` — thêm `addTickets(...)` (validate `addedTickets` `1..6`, kiểm tra `PENDING`, `eventDate > TODAY`, `addCount < 2`, `heldSeats + addedTickets <= capacity`, tính phí 2 vé đầu 100% + từ vé thứ 3 giảm 15% bằng `BigDecimal` `HALF_UP`, cập nhật `quantity`, `addCount`, `addedFee`, giữ nguyên `ticketAmount`, ghi `ticket_addition_history` trong `@Transactional`) và `getOrderAdditions(...)`.
  - *Sửa:* `controller/TicketOrderController.java` — thêm `POST /api/orders/{id}/add-tickets` và `GET /api/orders/{id}/additions`.
- **Frontend (`starter-kit/eventtix-orders/frontend/src/`):**
  - *Sửa:* `api/ordersApi.js` — thêm `addTickets(id, addedTickets)` và `fetchOrderAdditions(id)`.
  - *Sửa / tạo mới:* `App.jsx` (và modal component nếu tách) + `styles.css` — thêm nút **Thêm vé** (modal nhập `1..6`, hiển thị `fee` hoặc lỗi) và nút **Xem lịch sử** (gọi `GET /api/orders/{id}/additions`, xử lý case `#9`/`#20` có `addCount > 0` nhưng `history` rỗng).

### Lệnh kiểm chứng
```powershell
# 1. Compile Backend & Build Frontend
cd starter-kit\eventtix-orders\backend
.\gradlew.bat compileJava
cd ..\frontend
npm run build

# 2. Kiểm thử API (nạp lại init.sql sạch nếu cần, khi backend đang chạy)
curl.exe -i -s -X POST "http://localhost:8080/api/orders/7/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":4}"
curl.exe -s "http://localhost:8080/api/orders/7/additions"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/8/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":2}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/8/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":1}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/9/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":1}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/13/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":1}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/11/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":1}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/7/add-tickets" -H "Content-Type: application/json" -d "{""addedTickets"":2.5}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/7/add-tickets" -H "Content-Type: application/json" -d "{}"
```

---

## Bước 3 — Mục 4.3: Thanh toán có mã giảm giá, Quy tắc đổi giờ & Báo cáo bán vé
**Spec tham chiếu:** `specs/03-checkout-rescheduled-report.spec.md`

### File dự kiến tạo mới / sửa
- **Backend (`starter-kit/eventtix-orders/backend/src/main/java/com/eventtix/`):**
  - *Tạo mới:* `dto/PayOrderRequest.java` (chứa `discountCode`), `controller/ReportController.java` (endpoint `GET /api/reports/sales`).
  - *Sửa:* `repository/TicketOrderRepository.java` — thêm query lấy đơn `PAID` có `paidDate` trong khoảng `[from, to]`.
  - *Sửa:* `service/TicketOrderService.java` — thêm `payOrder(...)` (kiểm tra `PENDING`, `eventDate >= TODAY`, validate `discountCode` phân biệt hoa thường `"TIX10"` và `quantity >= 2`, tính `10%` tối đa `150000` bằng `BigDecimal` `HALF_UP`, cập nhật `discountCode`, `discount`, `finalAmount`, `status = PAID`, `paidDate = TODAY` trong `@Transactional`) và `getSalesReport(from, to)` (parse ngày `ResolverStyle.STRICT`, kiểm tra `from <= to`, tính 4 chỉ số).
  - *Sửa:* `controller/TicketOrderController.java` — thêm `POST /api/orders/{id}/pay` (cho phép body rỗng hoặc `{}`).
- **Frontend (`starter-kit/eventtix-orders/frontend/src/`):**
  - *Sửa:* `api/ordersApi.js` — thêm `payOrder(id, discountCode)` và `fetchSalesReport(from, to)`.
  - *Sửa / tạo mới:* `App.jsx` + `styles.css` — thêm nút **Thanh toán** (modal nhập mã giảm giá tùy chọn, hiện rõ tạm tính/giảm giá/thực thu), hiển thị badge "Đổi giờ" cho sự kiện `rescheduled = true`, và khu vực **Báo cáo bán vé** (`from`, `to`, nút **Xem báo cáo**, hiển thị 4 chỉ số + lỗi `400`).

### Lệnh kiểm chứng
```powershell
# 1. Compile Backend & Build Frontend
cd starter-kit\eventtix-orders\backend
.\gradlew.bat compileJava
cd ..\frontend
npm run build

# 2. Kiểm thử Báo cáo (trên init.sql gốc)
curl.exe -s "http://localhost:8080/api/reports/sales?from=2026-12-12&to=2026-12-15"
curl.exe -s "http://localhost:8080/api/reports/sales?from=2026-12-09&to=2026-12-18"
curl.exe -s "http://localhost:8080/api/reports/sales?from=2026-11-01&to=2026-11-30"
curl.exe -i -s "http://localhost:8080/api/reports/sales?from=2026-02-30&to=2026-12-15"
curl.exe -i -s "http://localhost:8080/api/reports/sales?from=2026-12-20&to=2026-12-10"

# 3. Kiểm thử Thanh toán & Huỷ đơn PAID sự kiện đổi giờ
curl.exe -i -s -X POST "http://localhost:8080/api/orders/19/pay" -H "Content-Type: application/json" -d "{}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/20/pay" -H "Content-Type: application/json" -d "{""discountCode"":""TIX10""}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/7/pay" -H "Content-Type: application/json" -d "{""discountCode"":""TIX10""}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/13/pay" -H "Content-Type: application/json" -d "{""discountCode"":""TIX10""}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/1/pay" -H "Content-Type: application/json" -d "{""discountCode"":""tix10""}"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/11/pay"
curl.exe -i -s -X POST "http://localhost:8080/api/orders/3/cancel"
curl.exe -s "http://localhost:8080/api/reports/sales?from=2026-12-12&to=2026-12-15"
```

---

## Bước 4 — Kiểm thử ghép nối toàn luồng (Integration & E2E)
- Reset lại DB bằng `starter-kit/eventtix-orders/database/init.sql` (dừng Backend → chạy `init.sql` → bật lại Backend).
- Chạy lại toàn bộ test/compile:
  ```powershell
  cd starter-kit\eventtix-orders\backend
  .\gradlew.bat test
  cd ..\frontend
  npm run build
  ```
- Kiểm tra end-to-end trên trình duyệt (`http://localhost:5173`):
  1. Lọc `ticketType` + `status` + chuyển trang 5/5 với `size=5`.
  2. Thêm vé cho đơn `#7`, nhấn `F5` tải lại trang, mở lại **Xem lịch sử** để xác nhận dữ liệu bền trong MySQL (`ticket_addition_history`).
  3. Thanh toán đơn có/không mã `TIX10`, kiểm tra số tiền giảm & thực thu.
  4. Huỷ đơn `#3` (`PAID`, sự kiện đổi giờ) và kiểm tra lại **Báo cáo bán vé** cập nhật đúng doanh thu.

---

## Bước 5 — Rà soát `sample-agent.diff` & Kiểm tra vệ sinh kho mã
- Đọc/đối chiếu `starter-kit/sample-agent.diff` để rà soát các điểm dễ sai hoặc thiếu sót (không chỉnh sửa `sample-agent.diff`).
- Kiểm tra trạng thái Git:
  ```powershell
  git status
  git diff --stat
  ```
- Xác nhận không sửa `starter-kit/sample-agent.diff`, `starter-kit/eventtix-orders/database/init.sql`, `.env` và không để lọt file build/node_modules.

---

## Bước 6 — Bàn giao
- Tổng hợp kết quả chạy lệnh thật (`compileJava`, `test`, `npm run build`, `curl.exe`) và danh sách file đã tạo/sửa để người dùng kiểm tra, nghiệm thu.
