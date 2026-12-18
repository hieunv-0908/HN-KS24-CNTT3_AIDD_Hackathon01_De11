# SPEC 00 — Tổng quan hệ thống, Quy ước nền & Phạm vi

## 1. Mục tiêu
Hoàn thiện ứng dụng nội bộ `starter-kit/eventtix-orders` gồm Backend (Java 17 + Spring Boot 3.3.5 + Spring Data JPA + MySQL 8, cổng `8080`) và Frontend (React + Vite, cổng `5173`) đáp ứng đầy đủ các mục 4.1, 4.2, 4.3 của Đề số 11, giữ nguyên các chức năng đang hoạt động đúng.

## 2. Chức năng có sẵn (bắt buộc giữ nguyên)
- `GET /api/health` — trả JSON `{"ok": true, "today": "2026-12-19"}` (theo `eventtix.today`).
- `GET /api/events` — trả `{"events": [...]}` danh sách sự kiện sắp xếp tăng dần theo `id`.
- `GET /api/orders` — nâng cấp theo `specs/01-pagination-filter-cancel.spec.md`, giữ mặc định sắp xếp tăng dần theo `id`, lọc `status`, phản hồi `{ orders, page, size, totalItems, totalPages }`.
- `POST /api/orders` — tạo đơn mới (kiểm tra dữ liệu, giới hạn tối đa 6 vé khi tạo đơn, tính `ticketAmount`, chặn vượt sức chứa).

## 3. Quy ước nền dữ liệu & nghiệp vụ (khớp `database/init.sql` & Entity JPA)
- **Ngày hệ thống (`TODAY`):** Đọc từ biến môi trường / `.env` `EVENTTIX_TODAY` qua `application.properties` (`eventtix.today=${EVENTTIX_TODAY:2026-12-19}`) và `TicketOrderService.getToday()`. Cấm dùng `LocalDate.now()` trực tiếp trong logic nghiệp vụ.
- **Sự kiện (`events` / `Event.java`):**
  - Các cột: `id` (`BIGINT`), `name` (`VARCHAR(100)`), `event_date` (`DATE` / `LocalDate eventDate`), `start_time` (`VARCHAR(5)` / `startTime`), `standard_price` (`INT`), `vip_price` (`INT`), `standard_capacity` (`INT`), `vip_capacity` (`INT`), `rescheduled` (`BOOLEAN NOT NULL DEFAULT FALSE`).
  - Mỗi sự kiện có 2 loại vé độc lập là `STANDARD` và `VIP`, mỗi loại có giá vé và sức chứa riêng.
- **Sự kiện đổi giờ:** Bản ghi sự kiện có cờ `rescheduled = true` (`1` trong MySQL).
- **Trạng thái đơn (`status` / `OrderStatus`):** `PENDING`, `PAID`, `CANCELLED`.
- **Số vé và tiền trên đơn (`ticket_orders` / `TicketOrder.java`):**
  - `id`: `BIGINT` (`Long`).
  - `quantity`: `INT` — số vé **hiện tại** của đơn (lúc tạo + tổng số vé đã thêm).
  - `ticket_amount` (`ticketAmount`): `INT` — tiền vé **lúc tạo đơn** = `số vé ban đầu × giá loại vé`. **KHÔNG** thay đổi khi thêm vé.
  - `add_count` (`addCount`): `INT NOT NULL DEFAULT 0` — số lần đã thêm vé.
  - `added_fee` (`addedFee`): `INT NOT NULL DEFAULT 0` — tổng tiền phí cộng dồn từ các lần thêm vé.
  - `discount_code` (`discountCode`): `VARCHAR(20) NULL` — mã giảm giá đã áp dụng.
  - `discount`: `INT NOT NULL DEFAULT 0` — số tiền được giảm.
  - `final_amount` (`finalAmount`): `INT NOT NULL DEFAULT 0` — số tiền thực thu sau giảm giá.
  - `paid_date` (`paidDate`): `DATE NULL` — ngày thanh toán.
  - `refund_amount` (`refundAmount`): `INT NOT NULL DEFAULT 0` — số tiền hoàn lại khi huỷ đơn `PAID` của sự kiện đổi giờ.
- **Quy tắc sức chứa (Capacity):**
  - Tính **riêng** cho từng cặp `(event_id, ticket_type)`.
  - `heldSeats = SUM(quantity)` của tất cả đơn có trạng thái `PENDING` hoặc `PAID` thuộc cùng `(event_id, ticket_type)`.
  - Đơn `CANCELLED` **không giữ chỗ** (không cộng vào `heldSeats`).
  - Ràng buộc bất biến: `heldSeats <= capacity`.
- **Quy tắc tiền & làm tròn:**
  - Tiền là số nguyên VND (`int` / `long`, khớp cột `INT` trong `ticket_orders`).
  - Mọi phép phần trăm (`15%`, `10%`, `%` tỷ lệ báo cáo) dùng `BigDecimal` với `RoundingMode.HALF_UP`, không dùng `double`/`float`.

## 4. Hợp đồng REST API
- `GET /api/orders?page=1&size=10&status=&ticketType=`
- `POST /api/orders/{id}/cancel`
- `POST /api/orders/{id}/add-tickets` (body: `{ "addedTickets": <int 1..6> }`)
- `GET /api/orders/{id}/additions` (lấy lịch sử thêm vé để bền khi `F5` hoặc mở popup xem lịch sử)
- `POST /api/orders/{id}/pay` (body tùy chọn: `{ "discountCode": "..." }`)
- `GET /api/reports/sales?from=YYYY-MM-DD&to=YYYY-MM-DD`

*(Tất cả lỗi trả `{ "error": "..." }` với đúng HTTP status `400`, `404`, `409`.)*

## 5. Phạm vi KHÔNG làm (Out of Scope)
- Không làm xác thực/đăng nhập, phân quyền người dùng (JWT/Spring Security).
- Không tích hợp cổng thanh toán thật, webhook, email hoặc SMS.
- Không thêm chức năng sửa/xoá sự kiện, không sửa thông tin khách hàng của đơn.
- Không xoá vật lý (`DELETE`) đơn vé khỏi MySQL.
- Không sửa logic tạo đơn `POST /api/orders` hiện có trừ khi phát hiện lỗi liên quan trực tiếp đến sức chứa (phải báo người dùng trước khi đụng vào).
- Không sửa tệp `starter-kit/sample-agent.diff` và `starter-kit/eventtix-orders/database/init.sql`.
- Không tự tạo/giả lập dòng lịch sử thêm vé cũ cho đơn mẫu `#9`, `#20` trong `init.sql` (vì không có ngày thêm gốc).
