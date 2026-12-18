# PHIẾU NỘP BÀI – HACKATHON 01

- **Mã đề:** 11
- **Họ và tên:**
- **Lớp:**
- **Link repository GitHub:**
- **Hệ điều hành:** (Windows / macOS)
- **Phiên bản Java, Node.js:**

---

## 1. Tài liệu chuẩn bị trước khi giao việc cho agent (mục 4.5)

Ghi đường dẫn các tệp quy ước dự án, đặc tả và kế hoạch trong repository (giảng viên chấm trực tiếp trên các tệp này). Ghi rõ tệp và mục chứa quyết định của bạn về hoàn vé khi sự kiện đổi giờ (mục 4.3):

```text
(Ghi tại đây)
```

---

## 2. Bằng chứng chạy thật – mục 4.1 (Phân trang, lọc loại vé, huỷ đơn)

Ghi đầu vào và kết quả chạy thật: ca thành công và ca lỗi (VD: trang cuối với `size=5`, `page=0`, loại vé sai, huỷ đơn còn dưới 3 ngày, huỷ đơn không tồn tại).

```shell
(Lệnh hoặc thao tác đã chạy)
```

```text
(Kết quả)
```

---

## 3. Bằng chứng chạy thật – mục 4.2 (Thêm vé và lịch sử)

Ghi các ca: thêm 1–2 vé, thêm từ 3 vé, vượt sức chứa, vừa đủ sức chứa, thêm vé lần 3, số vé thêm sai, sự kiện diễn ra hôm nay, xem lịch sử.

```shell
(Lệnh hoặc thao tác đã chạy)
```

```text
(Kết quả)
```

---

## 4. Bằng chứng chạy thật – mục 4.3 (Thanh toán và báo cáo)

Ghi các ca: thanh toán không mã, dùng `TIX10`, giảm chạm mức tối đa, mã sai, `TIX10` cho đơn 1 vé, thanh toán đơn đã huỷ, huỷ đơn của sự kiện đổi giờ (theo quyết định của bạn), báo cáo một khoảng ngày, báo cáo sai tham số.

```shell
(Lệnh hoặc thao tác đã chạy)
```

```text
(Kết quả)
```

---

## 5. Phản biện mã agent – mục 4.4 (`sample-agent.diff`)

| STT | Đoạn mã lỗi | Hậu quả khi chạy thật (ví dụ bằng dữ liệu mẫu) | Cách sửa đúng |
|---|---|---|---|
| 1 | `TicketOrderService.java` (diff dòng 245): `int totalPages = (int) Math.ceil(totalItems / size);` | `totalItems` và `size` đều là `int` nên `totalItems / size` chia nguyên trước khi `Math.ceil`. Với `init.sql` có `22` đơn và `size = 5`, `22 / 5 = 4` → `totalPages = 4` (sai, lẽ ra `5`), khiến không chuyển được tới trang 5 để xem đơn `#21`, `#22`. | Dùng `totalItems == 0 ? 0 : (totalItems + size - 1) / size` (hoặc ép kiểu `(double) totalItems / size` trước khi `Math.ceil`). |
| 2 | `TicketOrderService.java` (diff dòng 282): `TicketOrder order = orderRepository.findById(orderId).get();` | Gọi `.get()` trực tiếp trên `Optional` mà không kiểm tra tồn tại. Khi gọi `POST /api/orders/999/cancel`, hệ thống ném `NoSuchElementException` và trả HTTP `500` thay vì `404 { "error": "..." }`. | Dùng `findOrder(orderId)` (`.orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found"))`). |
| 3 | `TicketOrderService.java` (diff dòng 317–320): `int fee = ticketPrice * addedTickets; if (addedTickets > FULL_PRICE_ADDED_TICKETS) { fee -= ticketPrice * ADDED_TICKET_DISCOUNT_PERCENT / 100; }` | Chỉ trừ giảm `15%` đúng **1 lần** thay vì áp dụng cho **từng vé từ vé thứ 3 trở đi**, đồng thời dùng phép chia nguyên `int` thay vì `BigDecimal` `HALF_UP`. Ví dụ đơn `#7` (`STANDARD`, giá `500.000đ`) thêm `4` vé: code lỗi tính `2.000.000 - 75.000 = 1.925.000đ`, sai so với công thức đúng `2 × 500.000 + 2 × 425.000 = 1.850.000đ` (thu thừa `75.000đ`). | Tính `discountedUnitPrice` bằng `BigDecimal.valueOf(ticketPrice).multiply(BigDecimal.valueOf(85)).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).intValueExact()`, rồi `fee = Math.min(addedTickets, 2) * ticketPrice + Math.max(0, addedTickets - 2) * discountedUnitPrice`. |

---

## 6. Git, phạm vi sửa và build (mục 4.5)

Dán kết quả `git log --oneline`, `git diff --stat <commit đầu> HEAD`, `git status` và `npm run build` (trong `frontend/`). Ghi 1–2 câu nhận xét: có tệp nào bị sửa ngoài phạm vi không.

```text
(Dán kết quả tại đây)
```
