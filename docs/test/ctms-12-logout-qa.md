# CTMS-12 — Kiểm thử đăng xuất P03

[Jira CTMS-12](https://student-team-s1azck50.atlassian.net/browse/CTMS-12) · [Backend P02 #31](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/31) · [Frontend dùng chung #30](https://github.com/LienTrungHieu1008/coach-transportation-management-system/pull/30)

Ngày kiểm thử 09/12/2026 (giờ Việt Nam). Tester: Codex. Backend dùng Java 21 và PostgreSQL 16 trong Docker. `LoginIT` tạo tài khoản Passenger ACTIVE trong DB test.

| Ca | Dữ liệu và bước chạy | Kết quả thực tế | Trạng thái |
|---|---|---|---|
| Đăng xuất khỏi phiên đang hoạt động | Đăng nhập, lấy CSRF của phiên đăng nhập, gọi logout rồi dùng lại cookie cũ để đọc phiên. | Logout trả `204`. Cookie cũ trả `401` khi đọc phiên. | Pass |
| CSRF thiếu hoặc sai | Đăng nhập rồi gọi logout hai lần với cookie hợp lệ, một lần thiếu CSRF và một lần token sai. Kiểm tra phiên sau từng lần. | Cả hai lần trả `403 CSRF_INVALID`. Cookie vẫn đọc được phiên với `200`. | Pass |
| Phiên đã hết hạn | Mô phỏng hết hạn trong PostgreSQL, thử logout bằng token cũ, sau đó lấy CSRF khách và thử lại. | Token cũ trả `403`, đọc phiên trả `401`. Logout với CSRF khách hợp lệ trả `204`. | Pass |
| Nút logout ở trang giữ ghế | Dựng frontend #30 tại `5ce766c` cùng bản sửa P03. Với Vitest/jsdom, đăng nhập qua HTTP đến backend thật, vào `#booking-hold`, bấm Đăng xuất rồi kiểm tra cookie cũ bằng API. | Logout trả `204`, UI bỏ tên tài khoản và về `#home`, client lấy CSRF khách mới. Cookie cũ và cookie khách đều không truy cập được API phiên. | Pass |
| Dữ liệu riêng của tài khoản A | Chạy ca frontend giả lập A đã giữ ghế, logout rồi B đăng nhập lại và mở trang giữ ghế. | B thấy trạng thái chưa chọn ghế và không thấy mã đặt chỗ của A. | Pass |

Kiểm tra hồi quy sau khi ghép P03 lên `main` tại `c408807`: Maven `verify` đạt, gồm 373 integration test. Frontend đạt 84 test, `lint`, `typecheck` và `build`. Ca ghép HTTP ở bảng trên đã chạy với bản ghép trước đó của #31 và #30. Ca giao diện về dữ liệu giữ ghế dùng API giả lập.
