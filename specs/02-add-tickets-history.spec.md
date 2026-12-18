# SPEC 02 — Thêm vé có tính phí & Lưu lịch sử (Mục 4.2)

## 1. Thiết kế bảng lịch sử MySQL (`ticket_addition_history`)
*(Tự động tạo khi Backend khởi động qua JPA `ddl-auto=update` — không sửa `database/init.sql`.)*

| Cột | Kiểu MySQL | Ràng buộc | Ý nghĩa |
|---|---|---|---|
| `id` | `BIGINT` | PK, AUTO_INCREMENT | Mã dòng lịch sử |
| `order_id` | `BIGINT` (khớp `ticket_orders.id`) | NOT NULL, FK → `ticket_orders(id)` | Mã đơn vé |
| `previous_quantity` | `INT` | NOT NULL | Số vé trước khi thêm |
| `new_quantity` | `INT` | NOT NULL | Số vé sau khi thêm |
| `added_tickets` | `INT` | NOT NULL | Số vé thêm lần này (`1..6`) |
| `fee` | `INT` (khớp kiểu tiền `ticket_orders`) | NOT NULL | Phí riêng của lần thêm này (VND) |
| `added_date` | `DATE` | NOT NULL | Ngày thêm (`TODAY`) |

*Ghi chú dữ liệu cũ:* Các đơn mẫu `#9` (`add_count=2`) và `#20` (`add_count=1`) trong `init.sql` không có bản ghi lịch sử chi tiết cũ. KHÔNG tự chèn bản ghi giả. Chỉ các lần thêm mới qua API mới ghi dòng vào `ticket_addition_history`.

## 2. API thêm vé (`POST /api/orders/{id}/add-tickets`)

### 2.1. Request body
```json
{ "addedTickets": 4 }
```

### 2.2. Thứ tự kiểm tra & mã lỗi
1. **`{id}` không tồn tại:** → `404` (`{id}` không phải số nguyên dương → `400`).
2. **Kiểm tra `addedTickets`:**
   - Phải tồn tại trong JSON body, không `null`, là **số nguyên** thuần (từ chối `"4"`, `2.5`, `true`, `null`), nằm trong đoạn `1..6`.
   - Sai/thiếu → `400 { "error": "..." }`.
   - *Lưu ý:* Giới hạn tối đa 6 vé chỉ áp dụng cho mỗi lần tạo đơn (và mỗi lần thêm `1..6`); tổng `quantity` sau khi thêm vé có thể lớn hơn `6`, chỉ bị chặn bởi sức chứa.
3. **Trạng thái đơn:** Chỉ `PENDING` được thêm vé; `PAID` hoặc `CANCELLED` → `409`.
4. **Ngày sự kiện:** Nếu `eventDate <= TODAY` (hôm nay hoặc đã qua) → `409`.
5. **Số lần thêm vé:** Nếu `addCount >= 2` (đã thêm đủ 2 lần) → `409`.
6. **Sức chứa (cùng sự kiện, cùng loại vé):**
   - Tính `heldSeats = SUM(quantity)` của mọi đơn `PENDING` + `PAID` cùng `(event_id, ticket_type)` (**bao gồm cả vé hiện tại của chính đơn này**; đơn `CANCELLED` không giữ chỗ).
   - Nếu `heldSeats + addedTickets > capacity` → `409`, giữ nguyên toàn bộ DB.
   - Nếu `heldSeats + addedTickets == capacity` → **cho phép**.
   - Dùng cơ chế khoá bi quan (`SELECT ... FOR UPDATE` / `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên bản ghi `Event` trong `@Transactional`) để tránh sai lệch nếu gọi đồng thời.

### 2.3. Công thức tính phí (mỗi lần thêm tính độc lập)
Gọi `unitPrice` là giá vé của loại vé thuộc đơn (`standardPrice` hoặc `vipPrice`):
- `fullPriceCount = Math.min(addedTickets, 2)` (2 vé thêm đầu tiên trả 100%).
- `discountedCount = Math.max(0, addedTickets - 2)` (từ vé thứ 3 trở đi giảm **15%**).
- `discountedUnitPrice = BigDecimal.valueOf(unitPrice).multiply(BigDecimal.valueOf(85)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).intValueExact()`.
- `fee = fullPriceCount * unitPrice + discountedCount * discountedUnitPrice`.

*Kiểm chứng nhanh:* `#7` (`STANDARD`, giá `500.000đ`) thêm `4` vé → `2 × 500.000 + 2 × 425.000 = 1.850.000đ`.

### 2.4. Cập nhật dữ liệu (trong cùng `@Transactional`)
1. `quantity = quantity + addedTickets`
2. `add_count = add_count + 1` (`addCount`)
3. `added_fee = added_fee + fee` (`addedFee`)
4. **KHÔNG sửa `ticket_amount` (`ticketAmount`).**
5. Ghi 1 dòng vào `ticket_addition_history` (`order_id`, `previous_quantity`, `new_quantity`, `added_tickets`, `fee`, `added_date = TODAY`).

### 2.5. Phản hồi JSON (`200 OK`)
Trả về:
- `order`: đơn sau khi cập nhật.
- `fee`: phí của lần thêm này.
- `history`: toàn bộ danh sách lịch sử thêm vé của đơn (sắp xếp tăng dần theo `id`).

### 2.6. API đọc lịch sử (`GET /api/orders/{id}/additions`)
- Nếu `{id}` không phải số nguyên dương → `400`; nếu đơn không tồn tại → `404`.
- Trả danh sách lịch sử thêm vé (`history`) của đơn đó (mảng rỗng `[]` nếu chưa có bản ghi).

## 3. Giao diện React (Mục 4.2)
- Mỗi dòng đơn có nút **Thêm vé** (mở modal/panel nhập số vé `1..6`, gửi API, hiện rõ kết quả gồm `fee` lần thêm mới hoặc thông báo lỗi từ server).
- Mỗi dòng đơn có nút/khu vực **Xem lịch sử** (gọi `GET /api/orders/{id}/additions`), hiển thị đầy đủ: số vé trước → sau, số vé thêm, phí (định dạng VND), ngày thêm.
- Khi nhấn **`F5` tải lại trang**, mở lại lịch sử vẫn thấy đủ dữ liệu lấy từ MySQL.
- Nếu đơn có `addCount > 0` nhưng `history` rỗng (dữ liệu mẫu cũ `#9`, `#20`), hiển thị thông báo rõ: *"Đã có N lần thêm trước đó (chưa có bản ghi chi tiết)"*.

## 4. Trường hợp biên & Ca kiểm bắt buộc (trên `init.sql` gốc)
- `#7` (Sự kiện 5, `STANDARD` `500.000đ`, `qty=6`, `PENDING`) thêm `4` vé → `200`, `fee=1850000`, `quantity=10`, `ticketAmount=3000000` (giữ nguyên), `addedFee=1850000`, `addCount=1`, `history` có 1 dòng (`6 -> 10`, `added=4`, `fee=1850000`, `addedDate=2026-12-19`).
- `#8` (Sự kiện 5, `VIP` sức chứa `6`, `#8` giữ `3` + `#14` giữ `2` = `5`) thêm `2` vé → `409` (DB giữ nguyên). Thêm `1` vé → `200` (vừa đủ `6/6`).
- `#9` (`add_count=2`) thêm `1` vé → `409`.
- `#13` (Sự kiện 3, `2026-12-19` = `TODAY`) thêm `1` vé → `409`.
- `#11` (Sự kiện 6, `2026-12-17` đã qua) thêm `1` vé → `409`.
- `#3` (`PAID`), `#12` (`CANCELLED`) thêm `1` vé → `409`.
- `#999` → `404`.
- `addedTickets` = `0`, `7`, `-1`, `2.5`, `"2"`, hoặc thiếu body `{}` → `400`.
- Kiểm chứng đơn `CANCELLED` không giữ chỗ: sự kiện 5 loại `STANDARD` (sức chứa `25`, `#7`=6, `#21`=3, `#12`=4 `CANCELLED`) có `heldSeats = 9`, không phải `13`.
