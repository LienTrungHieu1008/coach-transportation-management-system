# CTMS-11 — Kiểm thử đăng nhập P02

[Jira CTMS-11](https://student-team-s1azck50.atlassian.net/browse/CTMS-11) · [PR backend #31](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/31) · [PR frontend #30](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/30)

Ngày kiểm thử 08/12/2026 (giờ Việt Nam). Tester: Codex chạy Maven tự động trong Docker với Java 21 và PostgreSQL 16. `LoginIT` tạo tài khoản test `p02.passenger@example.invalid` và tự dọn dữ liệu sau mỗi ca.

| Ca | Dữ liệu và bước chạy | Kết quả thực tế | Trạng thái |
|---|---|---|---|
| Đăng nhập và khôi phục phiên | Tài khoản Passenger ACTIVE. Lấy CSRF và cookie phiên khách, gửi email viết hoa với mật khẩu đúng, gọi `GET /api/v1/auth/session` bằng cookie mới. | Login và khôi phục trả `200` với cùng `accountId`, `fullName`, `role`. Cookie khách cũ bị từ chối với `401`. | Pass |
| Sai thông tin hoặc tài khoản bị vô hiệu | Thử sai mật khẩu, email chưa tồn tại và tài khoản DISABLED với mật khẩu đúng. | Cả ba trả cùng mã `401 LOGIN_FAILED`; phiên khách vẫn trả `401` khi khôi phục. | Pass |
| Giới hạn đăng nhập | Gửi đồng thời 5 lần sai cho cùng tài khoản từ các phiên khách riêng. Thử lại bằng mật khẩu đúng trong thời gian hạn chế rồi thử lại ở mốc 5 phút. | Bốn lần đầu trả `401`, lần thứ năm trả `429`. Trong thời gian hạn chế trả `Retry-After`; tại mốc 5 phút đăng nhập thành công. | Pass |
| Timeout theo vai trò và lỗi 403 | Đăng nhập từng vai trò, kiểm tra thời hạn lưu trong DB rồi mô phỏng hết hạn. Gọi API dành cho Staff và thử login với CSRF thiếu hoặc sai. | Passenger 1.800 giây, Staff/Admin 900 giây. Cookie hết phiên trả `401`, sai quyền trả `403 ACCESS_DENIED`, CSRF thiếu hoặc sai trả `403 CSRF_INVALID`. | Pass |

Chạy lại từ gốc repo bằng Docker Compose và DB test riêng:

```powershell
docker compose -f compose.test.yaml run --rm backend-test sh ./mvnw -B -ntp verify '-Dit.test=LoginIT' '-DfailIfNoTests=true'
docker compose -f compose.test.yaml down
```

Maven `verify` toàn backend đạt 331 unit test và 315 integration test. Kiểm tra ghép thật sử dụng giao diện #30 tại `846516d`, Vitest/jsdom và Vite proxy nối đến API #31 cùng PostgreSQL test. Phiên khách trả `401`, form đăng nhập nhận `200`, client lấy lại CSRF và khi dựng lại ứng dụng, `GET /api/v1/auth/session` trả `200` cho đúng Passenger.
