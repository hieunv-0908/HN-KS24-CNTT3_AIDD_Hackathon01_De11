# SPEC 01 — Phân trang, Lọc loại vé & Huỷ đơn (Mục 4.1)

## 1. Sửa lỗi phân trang & lọc theo `ticketType` (`GET /api/orders`)

### 1.1. Tham số query
| Tham số | Bắt buộc | Mặc định | Quy tắc kiểm tra |
|---|---|---|---|
| `page` | Không | `1` | Nếu truyền phải là chuỗi số nguyên thuần (không chữ, không số thực, không rỗng) và `page >= 1`. Sai → `400`. |
| `size` | Không | `10` | Nếu truyền phải là chuỗi số nguyên thuần và `1 <= size <= 50`. Sai → `400`. |
| `status` | Không | bỏ trống | Nếu không truyền hoặc rỗng thì không lọc. Nếu có giá trị thì chỉ nhận `PENDING`, `PAID`, `CANCELLED` (sai → `400`). |
| `ticketType` | Không | bỏ trống | Nếu không truyền hoặc rỗng thì không lọc. Nếu có giá trị thì chỉ nhận `STANDARD`, `VIP` (sai → `400`). |

*Lưu ý:* Parse `page` và `size` nghiêm ngặt (vd `"1.5"`, `"abc"`, `"0"`, `"-1"`, `""` khi có key `?page=` → `400`). Không để Spring ném lỗi mặc định hoặc `500`.

### 1.2. Thuật toán lọc & phân trang
1. Lọc danh sách theo đồng thời `status` (nếu có) và `ticketType` (nếu có), sắp xếp **tăng dần theo `id`**.
2. `totalItems` = tổng số đơn **sau khi lọc**.
3. `totalPages`:
   - Nếu `totalItems == 0`: `totalPages = 0`.
   - Nếu `totalItems > 0`: `totalPages = (totalItems + size - 1) / size` (làm tròn **lên**, ví dụ `22` đơn, `size = 5` → `5` trang; `size = 10` → `3` trang).
4. Với trang `p`, lấy các phần tử từ vị trí thứ `(p - 1) * size + 1` đến `p * size` (chỉ số 0-based: `offset = (p - 1) * size`, `limit = size`).
   - Ví dụ trên dữ liệu mẫu `22` đơn: `?page=5&size=5` trả đơn `#21` và `#22`.
5. Nếu `page > totalPages` (kể cả khi `totalItems == 0` và `page = 1`): trả HTTP **`200`** với `orders: []`, giữ nguyên `page`, `size`, `totalItems`, `totalPages`.

### 1.3. Phản hồi JSON (`200 OK`)
```json
{
  "orders": [ ... ],
  "page": 5,
  "size": 5,
  "totalItems": 22,
  "totalPages": 5
}
```
*(Mỗi phần tử `TicketOrder` giữ nguyên cấu trúc trả về của starter-kit gồm: `id`, `event` (`id`, `name`, `eventDate`, `startTime`, `standardPrice`, `vipPrice`, `standardCapacity`, `vipCapacity`, `rescheduled`), `customerName`, `ticketType`, `quantity`, `ticketAmount`, `status`, `addCount`, `addedFee`, `discountCode`, `discount`, `finalAmount`, `paidDate`, `refundAmount`.)*

## 2. Huỷ đơn (`POST /api/orders/{id}/cancel`)

### 2.1. Thứ tự kiểm tra & mã lỗi
*(Đọc kèm quy tắc tự quyết sự kiện đổi giờ tại `specs/03-checkout-rescheduled-report.spec.md`.)*
1. **Không tìm thấy đơn `id`:** → `404 { "error": "..." }`. (Nếu `{id}` không phải số nguyên dương → `400`).
2. **Kiểm tra trạng thái:**
   - Nếu `status == CANCELLED`: → `409` (không huỷ lần hai).
   - Nếu `status == PAID` **và** sự kiện có `rescheduled == false` (`0` trong DB): → `409`.
   - Nếu `status == PAID` **và** sự kiện có `rescheduled == true` (`1` trong DB): chuyển sang kiểm tra mục 3 dưới quy tắc hoàn tiền ở `specs/03-checkout-rescheduled-report.spec.md`.
   - Nếu `status == PENDING`: chuyển sang kiểm tra mục 3.
3. **Kiểm tra điều kiện ngày:**
   - Tính `daysBeforeEvent = ChronoUnit.DAYS.between(TODAY, eventDate)`.
   - Nếu `daysBeforeEvent < 3` → `409`. (Đúng `3` ngày vẫn huỷ được.)

### 2.2. Hiệu ứng khi huỷ thành công (`200 OK`, trong `@Transactional`)
- **KHÔNG xoá dòng trong MySQL.**
- Cập nhật `status = CANCELLED`.
- Nếu trước đó đơn là `PENDING`: giữ nguyên `refund_amount = 0` (khớp `INT NOT NULL DEFAULT 0` trong `init.sql`).
- Nếu trước đó đơn là `PAID` và sự kiện `rescheduled == true`: gán `refund_amount = finalAmount` (xem `specs/03-checkout-rescheduled-report.spec.md`).
- Đơn sau khi `CANCELLED` không còn được tính vào sức chứa đang giữ của sự kiện/loại vé đó.
- Trả về `{"order": <đơn sau khi cập nhật>}` (hoặc JSON đơn đã cập nhật nhất quán với API của starter-kit).

## 3. Giao diện React (Mục 4.1)
- Bổ sung ô `<select>` lọc loại vé (`Tất cả`, `STANDARD`, `VIP`) cạnh bộ lọc trạng thái và số đơn/trang.
- Khi đổi `ticketType`, `status` hoặc `size`, **reset `page` về `1`** để tránh đứng ở trang rỗng.
- Nút chuyển trang và hiển thị số trang khớp chính xác `totalPages` (ví dụ `22` đơn, `size=5` phải hiển thị và bấm được tới trang `5`).
- Mỗi dòng đơn có nút **Huỷ** (gọi API huỷ, nếu lỗi `400`/`404`/`409` hiển thị rõ message `error` từ Backend; nếu thành công tải lại danh sách để giữ nguyên filter/pagination).

## 4. Trường hợp biên & Ca kiểm bắt buộc (trên `init.sql` gốc)
- `GET /api/orders?page=5&size=5` → `200`, `totalItems=22`, `totalPages=5`, trả `#21, #22`.
- `GET /api/orders?page=6&size=5` → `200`, `orders=[]`, `totalItems=22`, `totalPages=5`.
- `GET /api/orders?page=0`, `?page=abc`, `?page=1.5`, `?size=0`, `?size=51`, `?ticketType=GOLD` → đều `400`.
- `GET /api/orders?ticketType=VIP&status=PAID` → `200`, trả đúng 4 đơn: `#10, #14, #15, #17`, `totalItems=4`, `totalPages=1`.
- Huỷ `#1` (Sự kiện 1, `2026-12-22`, còn `3` ngày, `PENDING`) → `200`, DB còn dòng `#1` với `status='CANCELLED'`, `refund_amount=0`.
- Huỷ lại `#1` (`CANCELLED`) → `409`.
- Huỷ `#5` (Sự kiện 4, `2026-12-21`, còn `2` ngày, `PENDING`) → `409`.
- Huỷ `#6` (Sự kiện 3, `PAID`, `rescheduled=false`) → `409`.
- Huỷ `#999` → `404`.
