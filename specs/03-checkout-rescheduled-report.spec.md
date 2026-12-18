# SPEC 03 — Thanh toán có mã giảm giá, Quy tắc đổi giờ & Báo cáo bán vé (Mục 4.3)

## 1. Thanh toán đơn (`POST /api/orders/{id}/pay`)

### 1.1. Request body (có thể bỏ trống hoặc `{}`)
```json
{ "discountCode": "TIX10" }
```

### 1.2. Thứ tự kiểm tra & mã lỗi
1. **`{id}` không tồn tại:** → `404` (`{id}` không phải số nguyên dương → `400`).
2. **Trạng thái đơn:** Chỉ `PENDING` được thanh toán; `PAID` hoặc `CANCELLED` → `409`.
3. **Ngày sự kiện:** Nếu `eventDate < TODAY` → `409`. (**Đúng ngày `eventDate == TODAY` vẫn thanh toán được.**)
4. **Kiểm tra `discountCode`:**
   - Nếu không gửi body, không có field `discountCode`, giá trị `null`, `""`, hoặc toàn khoảng trắng (`isBlank()`) → coi như **không dùng mã** (`discountCode = null`, `discount = 0`).
   - Nếu có ký tự khác khoảng trắng: **so sánh phân biệt hoa thường**, không tự `.toUpperCase()` hay `.trim()`.
   - Nếu mã khác chính xác `"TIX10"` (ví dụ `"tix10"`, `"SAVE10"`, `"TIX10 "`) → `400`.
   - Nếu mã là `"TIX10"` nhưng số vé **hiện tại** `quantity < 2` → `400`.

### 1.3. Công thức tính tiền
1. `subtotal = ticketAmount + addedFee`.
2. Nếu không dùng mã: `discount = 0`, `savedCode = null`.
3. Nếu dùng mã `"TIX10"` (với `quantity >= 2`):
   - `rawDiscount = BigDecimal.valueOf(subtotal).multiply(BigDecimal.valueOf(10)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).intValueExact()`.
   - `discount = Math.min(rawDiscount, 150_000)`.
   - `savedCode = "TIX10"`.
4. `finalAmount = subtotal - discount`.

### 1.4. Cập nhật dữ liệu (trong `@Transactional`)
- `discount_code = savedCode` (`discountCode`)
- `discount = discount`
- `final_amount = finalAmount` (`finalAmount`)
- `status = 'PAID'`
- `paid_date = TODAY` (`paidDate`)
- Trả về `200 OK` gồm `{"order": <đơn đã cập nhật>}`.
- Sau khi `PAID`: không cho thêm vé (`409`), không cho thanh toán lần hai (`409`), không cho huỷ (`409`, **ngoại trừ** quy tắc sự kiện đổi giờ bên dưới).

## 2. Quy tắc tự quyết — Huỷ đơn `PAID` của sự kiện đổi giờ (`rescheduled = true`)

- **Câu hỏi nghiệp vụ:** Khách hàng đã thanh toán (`PAID`) vé của sự kiện đã bị ban tổ chức đổi giờ (`rescheduled = 1`, ví dụ Sự kiện 2 — *Jazz by the Lake*) có được huỷ và hoàn tiền không?
- **Quyết định:**
  1. **Có cho huỷ đơn `PAID`** của sự kiện có `rescheduled = true` (`1`).
  2. **Giữ nguyên điều kiện thời gian `eventDate - TODAY >= 3`.** Nếu còn dưới 3 ngày → trả `409`.
  3. **Mức hoàn tiền:** Hoàn **100% số tiền thực thu (`finalAmount`)** ghi vào cột `refund_amount` (`refundAmount`) — không hoàn theo `ticketAmount` vì khách có thể đã thêm vé hoặc hưởng mã giảm giá.
  4. **Trạng thái & tác động:** Đổi `status = 'CANCELLED'` (không xoá dòng), giữ nguyên `paid_date`, `discount_code`, `discount`, `final_amount` để đối soát. Đơn chuyển sang `CANCELLED` nên **giải phóng chỗ** và **không còn tính trong báo cáo bán vé** (`status = 'PAID'`).
  5. **Thao tác khác:** Vẫn chặn thêm vé (`409`) và chặn thanh toán lại (`409`) với đơn `PAID` kể cả khi sự kiện đổi giờ. Đơn `PAID` của sự kiện chưa đổi giờ (`rescheduled = false`) vẫn chặn huỷ (`409`).
- **Lý do:** Việc đổi giờ phát sinh từ phía ban tổ chức nên khách hàng cần được bảo vệ quyền lợi bằng cách hoàn đủ số tiền thực trả (`finalAmount`). Tuy nhiên, vẫn giữ mốc tối thiểu 3 ngày trước sự kiện để ban tổ chức chốt danh sách chỗ ngồi và vận hành soát vé ổn định.
- **Ca kiểm chứng (trên `init.sql` gốc):**
  - Đơn **`#3`** (Sự kiện 2 *Jazz by the Lake*, `2026-12-26`, `rescheduled = true`, `PAID`, `paid_date = 2026-12-15`, `finalAmount = 800.000đ`, còn `7` ngày `>= 3`).
  - Gọi `POST /api/orders/3/cancel` → `200 OK`, `status = CANCELLED`, `refundAmount = 800000`.
  - Gọi lại báo cáo `from=2026-12-12&to=2026-12-15` → giảm từ `3` đơn (`2.285.000đ`) còn `2` đơn (`1.485.000đ`).
  - Gọi lại `POST /api/orders/3/cancel` lần 2 → `409`.

## 3. Báo cáo bán vé (`GET /api/reports/sales?from=YYYY-MM-DD&to=YYYY-MM-DD`)

### 3.1. Kiểm tra tham số (`400` nếu sai)
- Bắt buộc có cả `from` và `to` (thiếu hoặc rỗng → `400`).
- Parse ngày nghiêm ngặt với `DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT)` (ngày không có thật như `2026-02-30` → `400`).
- Nếu `from.isAfter(to)` → `400`.

### 3.2. Logic tổng hợp
- Chỉ lấy các đơn có **`status = 'PAID'`** và **`paid_date BETWEEN from AND to`** (gồm cả 2 ngày đầu mút). Bỏ qua đơn `CANCELLED` và `PENDING`.
- `paidOrderCount`: số đơn thoả điều kiện.
- `discountedOrderCount`: số đơn thoả điều kiện có `discount > 0`.
- `discountRatePercent`:
  - Nếu `paidOrderCount == 0` → `0`.
  - Ngược lại → `BigDecimal.valueOf(discountedOrderCount).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(paidOrderCount), 0, RoundingMode.HALF_UP).intValueExact()` (ví dụ `2/3` → `67`).
- `totalRevenue`: `SUM(finalAmount)` (trả `0` nếu không có đơn).

### 3.3. Phản hồi JSON (`200 OK`)
```json
{
  "from": "2026-12-12",
  "to": "2026-12-15",
  "paidOrderCount": 3,
  "discountedOrderCount": 2,
  "discountRatePercent": 67,
  "totalRevenue": 2285000
}
```

## 4. Giao diện React (Mục 4.3)
- Mỗi dòng đơn `PENDING` (hoặc hiện nút với xử lý lỗi từ BE) có nút **Thanh toán** mở modal nhập mã giảm giá (tùy chọn), hiển thị rõ tạm tính, mã giảm, số tiền giảm và thực thu trả về từ API.
- Bổ sung khu vực **Báo cáo bán vé** gồm 2 ô chọn ngày `from`, `to` và nút **Xem báo cáo**, hiển thị đủ 4 chỉ số: số đơn đã thanh toán, số đơn dùng mã, tỷ lệ dùng mã (`%`), doanh thu (VND). Hiện rõ thông báo lỗi nếu khoảng ngày sai (`400`).
- Nút **Huỷ** trên UI cũng phải hoạt động cho đơn `PAID` của sự kiện đổi giờ (nhãn rõ hoặc hiện sẵn trạng thái sự kiện "Đổi giờ" để nhân viên nhận biết).

## 5. Ca kiểm bắt buộc (trên `init.sql` gốc)
- **Báo cáo trên dữ liệu gốc (chạy trước khi pay/cancel):**
  - `from=2026-12-12&to=2026-12-15` (`#6`, `#10`, `#3`) → `3` đơn, `2` dùng mã, `67%`, doanh thu `2.285.000đ`.
  - `from=2026-12-09&to=2026-12-18` (8 đơn `PAID` gốc) → `8` đơn, `4` dùng mã, `50%`, doanh thu `9.385.000đ`.
  - `from=2026-11-01&to=2026-11-30` → `0`, `0`, `0%`, `0đ`.
  - Thiếu `from`/`to`, `from=2026-02-30`, `from=2026-12-20&to=2026-12-10` → đều `400`.
- **Thanh toán:**
  - `#19` (Sự kiện 3, đúng `TODAY`, `qty=2`, không mã) → `200`, `discount=0`, `finalAmount=300000`, `paidDate=2026-12-19`.
  - `#20` (`400.000 + 400.000 = 800.000`, `qty=4`, `TIX10`) → `200`, `discount=80000`, `finalAmount=720000`.
  - `#7` (`3.000.000`, `qty=6`, `TIX10`) → `200`, `discount=150000` (chạm trần), `finalAmount=2850000`.
  - `#13` (`qty=1`, `TIX10`) → `400`.
  - `#1` với `"tix10"` (sai hoa thường) hoặc `"ABC"` → `400`.
  - `#11` (Sự kiện 6, `2026-12-17` đã qua) → `409`.
  - `#6` (`PAID`, chưa đổi giờ) thanh toán lại / thêm vé / huỷ → `409`.
  - `#999` → `404`.
  - `#3` (`PAID`, sự kiện 2 `rescheduled=true`) huỷ → `200`, `refundAmount=800000`, `CANCELLED`.
