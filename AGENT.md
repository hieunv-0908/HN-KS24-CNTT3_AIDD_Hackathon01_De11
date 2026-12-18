# AGENT.md — EventTix Orders (`eventtix-orders`)

## 1. Bối cảnh & Ngăn xếp kỹ thuật
- Dự án nội bộ quản lý đơn vé sự kiện `starter-kit/eventtix-orders` (Đề số 11, mức AI-2).
- Backend (`starter-kit/eventtix-orders/backend`): Java 17, Spring Boot 3.3.5, Spring Data JPA + MySQL 8 (cổng `8080`), build/chạy bằng Gradle Wrapper (`.\gradlew.bat` trên Windows PowerShell; không yêu cầu cài Gradle toàn cục).
- Frontend (`starter-kit/eventtix-orders/frontend`): React + Vite (cổng `5173`), kiểm tra build bằng `npm run build`.
- Môi trường người dùng: Windows PowerShell. Dùng `curl.exe` (không dùng alias `curl`).

## 2. Quy tắc bất di bất dịch (Hard Constraints)
1. **Không sửa tệp cấm:** Tuyệt đối KHÔNG chỉnh sửa `starter-kit/sample-agent.diff`, `starter-kit/eventtix-orders/database/init.sql`, hoặc giá trị `EVENTTIX_TODAY=2026-12-19` trong `starter-kit/eventtix-orders/.env`. Không in hoặc commit nội dung `.env`.
2. **Không hardcode dữ liệu mẫu:** Giảng viên chấm trên bộ dữ liệu khác `init.sql` (khác sự kiện, ngày, giá, số tiền). Mọi phép tính phải đọc từ DB và `EVENTTIX_TODAY` (`eventtix.today` trong `application.properties`), tuyệt đối KHÔNG viết cứng ID đơn, ID sự kiện, ngày, giá vé hoặc sức chứa trong mã nguồn sản phẩm.
3. **Không phá vỡ chức năng cũ:** Giữ nguyên hành vi đúng của `GET /api/events`, `POST /api/orders` (kiểm tra dữ liệu, tính `ticketAmount`, chặn vượt sức chứa), lọc theo `status` và health check `GET /api/health`.
4. **Quy ước đặt tên:** Mọi tệp, lớp, biến, hàm, endpoint, bảng, cột mới phải đặt bằng **tiếng Anh có nghĩa**, theo đúng convention hiện có của starter-kit (`com.eventtix.*`).
5. **Định dạng tiền & số học chính xác:**
   - Tiền là **số nguyên VND** (`int` / `long` khớp `INT` / `BIGINT` trong MySQL, hoặc `BigDecimal` không phần thập phân).
   - CẤM dùng `float`/`double` để tính giảm giá `15%`, `10%` hoặc làm tròn tiền/tỷ lệ. Dùng `BigDecimal` với `RoundingMode.HALF_UP`.
6. **Bảng lịch sử phải tự tạo khi khởi động:** Không được thêm DDL vào `database/init.sql` gốc. Khi Backend chạy trên `init.sql` nguyên bản, bảng lưu lịch sử thêm vé (`ticket_addition_history`) phải tự động tồn tại qua JPA (`spring.jpa.hibernate.ddl-auto=update`), không xoá dữ liệu hiện có.
7. **Định dạng lỗi API thống nhất:** Mọi lỗi nghiệp vụ hoặc đầu vào trả JSON đúng dạng (`ApiErrorResponse`):
   ```json
   { "error": "<thông điệp lỗi rõ ràng>" }
   ```
   - `400`: dữ liệu đầu vào thiếu, sai kiểu, sai giá trị hoặc sai định dạng.
   - `404`: không tìm thấy đơn/tài nguyên.
   - `409`: vi phạm trạng thái hoặc quy tắc nghiệp vụ.
   - Cấm để phát sinh lỗi `500` cho input sai từ người dùng (kể cả `page=abc`, `page=0`, JSON lỗi, `addedTickets=2.5`, `{id}` sai kiểu, ngày không tồn tại). Dùng `GlobalExceptionHandler` (`@RestControllerAdvice`).
8. **Tính toàn vẹn giao dịch (Atomicity):** Các thao tác ghi (`cancel`, `add-tickets`, `pay`) phải chạy trong `@Transactional`. Nếu kiểm tra quy tắc/sức chứa thất bại thì KHÔNG được làm thay đổi bất kỳ cột hay dòng nào trong DB.
9. **Không tự sinh bằng chứng giả:** Mọi kết quả test báo cáo lại cho người dùng phải là stdout/stderr thật từ lệnh vừa chạy. Không sửa `starter-kit/submission.md` trừ khi người dùng giao rõ và cung cấp/xác nhận log thật.

## 3. Phạm vi sửa đổi & Quy trình làm việc theo từng bước
- **Trước khi code:** Luôn đọc kỹ tệp spec tương ứng trong `specs/` và kiểm tra mã nguồn hiện có (`backend/`, `frontend/`, `database/init.sql`) để dùng đúng package, entity, repository, kiểu cột thực tế.
- **Mỗi phiên chỉ làm đúng 1 bước được giao:** Không refactor lan sang phần chưa được yêu cầu, không đổi tên biến/endpoint/file không cần thiết, không cài thêm thư viện ngoài nếu không thật sự cần và chưa hỏi người dùng.
- **Không tự ý commit/push:** Chỉ chạy lệnh xem trạng thái/diff (`git status`, `git diff --stat`) và dừng lại chờ người dùng kiểm tra, xác thực rồi mới được giao bước tiếp theo.

## 4. Tiêu chí tự kiểm bắt buộc trước khi bàn giao mỗi bước
Sau mỗi bước sửa mã, agent phải tự thực hiện và dán nguyên kết quả thật:
1. Backend: chạy `.\gradlew.bat compileJava` (và `.\gradlew.bat test` nếu có test) tại `starter-kit/eventtix-orders/backend/`.
2. Nếu bước có yêu cầu API: chạy lệnh `curl.exe` thật cho **cả ca thành công lẫn ca lỗi** (nếu server đang chạy).
3. Frontend (nếu có sửa `frontend/`): chạy `npm run build` tại `starter-kit/eventtix-orders/frontend/` không lỗi.
4. Liệt kê ngắn gọn: danh sách file đã tạo/sửa, lý do sửa từng file, các giả định (nếu có) và điểm cần người dùng tự xác thực trên trình duyệt/DB.
5. Nếu gặp hành vi mâu thuẫn giữa starter-kit và `specs/`, **dừng lại báo cáo**, không tự đoán rồi sửa bừa.

## 5. Bảo mật & Vệ sinh kho mã
- Tuyệt đối không đưa `.env`, mật khẩu DB, `backend/build/`, `backend/.gradle/`, `frontend/node_modules/`, `frontend/dist/` vào Git.
- Không thêm script chạy thẳng xoá DB tự động trong code sản phẩm.
- Khi cần nạp lại `init.sql`: nhắc người dùng **dừng Backend → chạy `init.sql` → bật lại Backend**.
