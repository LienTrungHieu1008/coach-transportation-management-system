# PA5 lượt 4 — S02/S03/C01 (CTMS-30/31), 19/12/2026

**Phạm vi:** 10 ca TC5-S02-01…04, TC5-S03-01…05, TC5-C01-01 của `docs/test/pa5-test-cases.md`.
**Bản kiểm:** backend `main` `802b3ac` (đã gồm #27); giao diện `#staff-checkin` ở nhánh `CTMS-30-31-s02-s03-ui`
(`3fdc5a0` lúc chạy runner, `7f83bf8` sau khi sửa CSS và nhãn). Hai commit này chỉ đổi `src/frontend/`.
**Môi trường:** Compose dùng một lần `team11-qa-ui`, cổng 8091, fixture `identity_accounts`, `trip_demo_runtime`,
`booking_availability_runtime`, `pa5_trip_demo`. `VNPAY_ENABLED=true` với mã TMN/secret tự sinh chỉ cho QA; IPN được
giả lập bằng chữ ký HMAC; vé do code P09 thật phát. **Tester:** Đinh Đức Hiếu.

| File | Nội dung |
|---|---|
| `pa5_cases_s02s03.py` | Runner API 10 ca. Bản trong repo đã đổi mật khẩu thử sang ngẫu nhiên mỗi lượt (bản chạy ngày 19/12 dùng mật khẩu suy ra từ mã run; tài khoản nằm trong DB dùng một lần, đã xóa cùng stack) |
| `s02s03-run-log.txt`, `s02s03-results.json` | Log và kết quả runner, run `cb152a`. Dòng `10/10 Pass` là tổng kết của runner, không phải kết quả QA |
| `pa5_ui_setup.py` | Tạo Staff + Passenger (mật khẩu ngẫu nhiên, ghi ra file ngoài repo) và 2 Booking đã thanh toán cùng SĐT cho phần chạy tay |
| `s02-01-booking-detail.jpg`, `s02-01-ticket-table.jpg` | S02-01: tra mã đặt chỗ chữ thường, chi tiết Booking và bảng vé |
| `s02-02-phone-two-bookings.jpg` | S02-02: SĐT có dấu cách/gạch → 2 Booking, không tự chọn |
| `s03-01-review.jpg`, `s03-01-checked-in.jpg` | S03-01: thẻ xem lại trước khi xác nhận, kết quả "Đã check-in" |
| `s03-02-already-checked-in.jpg` | S03-02: check-in lại vé đã dùng |
| `ui-s03-01-db-before.txt`, `ui-s03-01-db-after.txt` | Vé/audit trước và sau S03-01 qua UI: chỉ vé 1 CheckedIn, 1 audit |
| `ui-s03-after-decline-db.txt` | Sau A7 + A5 (chọn vé từ mã đặt chỗ rồi "Không xác nhận"): vé không đổi |

Ảnh chụp trong lúc chạy tay, một số chụp trước `7f83bf8`: ví dụ chip chuyến còn ghi "Chờ khởi hành", sau đổi thành
"Đã lên lịch" cho khớp S01. `7f83bf8` chỉ sửa màu nhãn, kích thước icon và chữ hiển thị; đã chạy lại các bước UI sau khi
build lại, hành vi giống nhau. Kết quả theo ca: bảng mục 4 của `pa5-test-cases.md`.
