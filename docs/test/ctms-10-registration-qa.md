# CTMS-10 — Kiểm thử đăng ký P01

[Jira CTMS-10](https://student-team-s1azck50.atlassian.net/browse/CTMS-10)

Ngày kiểm thử 10/12/2026 (giờ Việt Nam). Tester: Codex. Backend dùng Java 21 và PostgreSQL 16 trong Docker. Tài khoản trong các ca kiểm thử dùng email `p01.passenger@example.invalid` và được dọn sau mỗi ca.

| Ca | Dữ liệu và bước chạy | Kết quả thực tế | Trạng thái |
|---|---|---|---|
| Đăng ký và đăng nhập | Gửi dữ liệu hợp lệ và CSRF khách, thử gửi thêm role Administrator, đọc phiên rồi đăng nhập bằng mật khẩu vừa đăng ký. | Đăng ký trả `201`, DB lưu Passenger ACTIVE có hash BCrypt. Phiên khách trả `401`. Đăng nhập trả `200` và cookie mới. | Pass |
| Email trùng khác hoa thường | Đăng ký một lần rồi gửi lại với email viết hoa và mật khẩu khác. | API trả `409 EMAIL_ALREADY_REGISTERED`. ID, hash và thông tin của tài khoản cũ giữ nguyên. | Pass |
| Xác nhận mật khẩu sai | Gửi bản đăng ký có `confirmPassword` khác `password`. | API trả `400 INVALID_REGISTRATION_INPUT`, báo lỗi ở `confirmPassword`. DB không tạo tài khoản. | Pass |
| Lỗi lúc lưu tài khoản | Giả lập lỗi ghi tại adapter PostgreSQL, gửi dữ liệu đăng ký hợp lệ và kiểm tra lại DB. | API trả `503 REGISTRATION_UNAVAILABLE`. Không tạo tài khoản và response không chứa thông tin lỗi nội bộ. | Pass |
| Giao diện gọi API thật | Dùng Vitest/jsdom nối backend và PostgreSQL test, gửi form đăng ký rồi điền lại email và mật khẩu ở form đăng nhập. | UI chuyển từ đăng ký về đăng nhập sau `201`. Kiểm tra phiên trước lúc đăng nhập trả `401`, sau khi đăng nhập trả `200` và role Passenger. | Pass |

Hai test giao diện tự động kiểm tra request có CSRF, chuyển về đăng nhập khi thành công, và lỗi trùng email hiển thị ngay ở ô Email.

Kiểm tra hồi quy: Maven `verify` đạt 355 unit test và 374 integration test. Frontend đạt 86 test, `lint`, `typecheck` và `build`.
