# SPEC 00 — Tổng quan hệ thống, Quy ước nền & Phạm vi

## 1. Mục tiêu
Hoàn thiện ứng dụng nội bộ `eventtix-orders` gồm Backend (Java 17 + Spring Boot 3 + MySQL 8, cổng `8080`) và Frontend (React + Vite, cổng `5173`) đáp ứng đầy đủ các mục 4.1, 4.2, 4.3 của Đề số 11, giữ nguyên các chức năng đang hoạt động đúng.

## 2. Chức năng có sẵn (bắt buộc giữ nguyên)
- `GET /api/health` — trả JSON có `"today":"2026-12-19"`.
- `GET /api/events` — danh sách sự kiện.
- `GET /api/orders` — nâng cấp theo `specs/01`, giữ mặc định sắp xếp tăng dần theo `id`, lọc `status`, phản hồi `{ orders, page, size, totalItems, totalPages }`.
- `POST /api/orders` — tạo đơn mới (kiểm tra dữ liệu, giới hạn tối đa 6 vé khi tạo đơn, tính `ticketAmount`, chặn vượt sức chứa).

## 3. Quy ước nền dữ liệu & nghiệp vụ
- **Ngày hệ thống (`TODAY`):** Đọc từ biến môi trường / `.env` `EVENTTIX_TODAY` (mặc định khi thi là `2026-12-19`). Cấm dùng `LocalDate.now()` trực tiếp trong logic nghiệp vụ.
- **Sự kiện (`events`):** Mỗi sự kiện diễn ra trong 1 ngày `eventDate` (`LocalDate`), có 2 loại vé độc lập là `STANDARD` và `VIP`, mỗi loại có giá vé và sức chứa riêng.
- **Sự kiện đổi giờ:** Bản ghi sự kiện có cờ `rescheduled = 1` (true).
- **Trạng thái đơn (`status`):** `PENDING`, `PAID`, `CANCELLED`.
- **Số vé và tiền trên đơn (`ticket_orders`):**
  - `quantity`: số vé **hiện tại** của đơn (lúc tạo + tổng số vé đã thêm).
  - `ticketAmount`: tiền vé **lúc tạo đơn** = `số vé ban đầu × giá loại vé`. **KHÔNG** thay đổi khi thêm vé.
  - `addedFee`: tổng tiền phí cộng dồn từ các lần thêm vé.
  - Các cột đã có sẵn trong `ticket_orders`: `add_count`, `added_fee`, `discount_code`, `discount`, `final_amount`, `paid_date`, `refund_amount` (agent phải đối chiếu tên và kiểu dữ liệu chính xác trong `database/init.sql` ở Bước 0).
- **Quy tắc sức chứa (Capacity):**
  - Tính **riêng** cho từng cặp `(event, ticketType)`.
  - `heldSeats = SUM(quantity)` của tất cả đơn có trạng thái `PENDING` hoặc `PAID` thuộc cùng `(event, ticketType)`.
  - Đơn `CANCELLED` **không giữ chỗ** (không cộng vào `heldSeats`).
  - Ràng buộc bất biến: `heldSeats <= capacity`.
- **Quy tắc tiền & làm tròn:**
  - Tiền là số nguyên VND (`long`).
  - Mọi phép phần trăm (`15%`, `10%`, `%` tỷ lệ báo cáo) dùng `BigDecimal` với `RoundingMode.HALF_UP`, không dùng `double`/`float`.

## 4. Hợp đồng REST API đề xuất
*(Agent giữ nguyên endpoint cũ nếu starter-kit đã định nghĩa khác, hoặc dùng đúng danh sách sau nếu chưa có.)*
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
- Không xoá vật lý (DELETE) đơn vé khỏi MySQL.
- Không sửa logic tạo đơn `POST /api/orders` hiện có trừ khi phát hiện lỗi liên quan trực tiếp đến sức chứa (phải báo người dùng trước khi đụng vào).
- Không sửa tệp `sample-agent.diff` và `database/init.sql`.
- Không tự tạo/giả lập dòng lịch sử thêm vé cũ cho đơn mẫu `#9`, `#20` trong `init.sql` (vì không có ngày thêm gốc).