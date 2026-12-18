# Minh chứng TC5 lượt 3 (`main` `f2850f9`, 18/12/2026)

Chạy các ca S01 (#35) và P12 (#47) vừa merge. Stack Compose dùng một lần, bật `VNPAY_ENABLED=true` với mã TMN và
secret chỉ dùng cho QA, không có `GEMINI_API_KEY`. Nạp fixture `identity_accounts`, `trip_demo_runtime`,
`booking_availability_runtime`, `pa5_trip_demo`.

`s01p12-run-log.txt` và `s01p12-results.json` là **đầu ra gốc của runner** `pa5_cases_s01p12.py`, giữ nguyên.
Dòng `== summary: 5/5 đạt` là tổng kết của runner trong phạm vi đã chạy. Kết quả QA cuối cùng nằm ở bảng theo dõi
`docs/test/pa5-test-cases.md` mục 4:

| Ca | Bảng theo dõi | Phần chưa chạy |
|---|---|---|
| TC5-S01-01 | Pass (một phần) | Nguồn vé không đọc được (`ticketStatisticsAvailable=false`), giao diện, chuyển `tripId` sang S03 |
| TC5-S01-02 | Pass | |
| TC5-S01-03 | Pass | |
| TC5-P12-02 | Pass | |
| TC5-P12-04 | Pass (API) | Giao diện |
| TC5-P12-01, TC5-P12-03 | Blocked | Cần provider phân loại câu hỏi tự do; stack không có `GEMINI_API_KEY` (log ghi phản hồi quan sát được: 503 AI_SERVICE_UNAVAILABLE) |

Dữ liệu đặt trực tiếp trong DB thử, đã ghi trong Actual:

- Giờ chạy của T501, T502, T503.
- Một vé chuyển sang CheckedIn, vì S03 chưa có trên `main`.

Vé đều do P09 phát sau IPN ký HMAC giả lập. Vé Cancelled đi qua P10 thật. Trạng thái Completed của T503 đi qua S04 thật.

`runner-attempts/attempt1-*`: lần chạy hỏng vì file mã/secret thử có ký tự xuống dòng Windows. Mã TMN thành 9 ký tự,
nên tạo lượt thanh toán trả 503 `PAYMENT_UNAVAILABLE`. Đây là lỗi môi trường của runner, không phải lỗi sản phẩm.
Sau đó đã dựng lại stack sạch rồi chạy lại.
