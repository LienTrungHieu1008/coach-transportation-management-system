# PA5 lượt 4 — A04 (CTMS-34), 19/12/2026

**Phạm vi:** TC5-A04-01…03. **Bản kiểm:** `main` `802b3ac` (đã gồm #59). **Môi trường:** như
`../pa5-s02-s03-ui/README.md` (stack `team11-qa-ui`). **Tester:** Đinh Đức Hiếu.

| File | Nội dung |
|---|---|
| `pa5_cases_a04.py` | Runner API: tạo Passenger/Staff/Admin, Booking 2 vé (1 check-in), Booking 1 vé hủy qua P10; so số liệu tổng quan với DB, thử ghi bằng Admin, gọi bằng Staff/Passenger/chưa đăng nhập |
| `a04-run-log.txt`, `a04-results.json` | Dòng đầu (run `458516`) là lần chạy hỏng ở bước dựng dữ liệu do runner gửi thiếu trường của yêu cầu hủy P10, không phải lỗi sản phẩm; run `3091a8` là lượt tính kết quả. `3/3 Pass` là tổng kết của runner |
| `a04-01-overview.jpg` | UI `#admin-bookings`: 6 số liệu tổng quan, khớp DB lúc chạy |
| `a04-01-detail-confirmed.jpg` | Chi tiết Booking 2 vé: 1 Hợp lệ, 1 Đã check-in, Thanh toán Thành công, không đối soát/hoàn |
| `a04-01-detail-cancelled-refund.jpg` | Chi tiết Booking hủy qua P10: yêu cầu hoàn 166.500 ₫ Đang chờ, tách khỏi Đối soát |

Ghi nhận nhỏ, không làm ca Fail: lý do hoàn hiện nguyên enum `PASSENGER_CANCELLATION`, trang chưa có style riêng.
