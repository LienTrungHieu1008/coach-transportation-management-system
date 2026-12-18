# Minh chứng TC5 lượt 2 (`main` `4a5a067`, 17/12/2026)

`round2-run-log.txt` và `round2-results.json` là **đầu ra gốc của runner** `pa5_cases_round2.py`, giữ nguyên không sửa.
Dòng `== summary: 16/16 Pass` trong log là tổng kết của runner: mỗi ca không có bước kiểm tra nào sai so với Expected
**trong phạm vi runner đã chạy**. Đây không phải kết quả QA cuối cùng.

Kết quả QA của lượt 2 nằm ở bảng theo dõi `docs/test/pa5-test-cases.md` mục 4. Trong 16 ca:

- 11 ca đạt trong phạm vi đã chạy, gồm 6 Pass và 5 Pass (API).
- 5 ca Pass (một phần): phần đã chạy đạt, phần ghi **Chưa chạy** vẫn mở.

Hai ca runner ghi `Pass` nhưng bảng theo dõi ghi `Pass (một phần)`, vì runner không chạy hết phạm vi của Expected:

| Ca | Runner (JSON/log) | Bảng theo dõi | Phần chưa chạy |
|---|---|---|---|
| TC5-P06-03 | Pass | Pass (một phần) | Trạng thái lỗi khi đọc dữ liệu và phần giao diện |
| TC5-A03-02 | Pass | Pass (một phần) | Hai Schedule khác nhau dùng cùng xe trùng khung giờ (runner chỉ thử tạo trùng chuyến theo cùng lịch) |
| TC5-P10-02 | Pass (một phần) | Pass (một phần) | Đúng mốc 12:00:00 và 11:59:59 |
| TC5-P11-03 | Pass (một phần) | Pass (một phần) | Timeout >10 giây với provider thật, payload thật gửi Gemini |
| TC5-A03-03 | Pass (một phần) | Pass (một phần) | Đổi xe/Route/giá riêng, Booking Confirmed, khóa song song |

Nếu runner và bảng theo dõi khác nhau, lấy bảng theo dõi.

Các file khác:

- `regression-run-log.txt`, `regression-results.json`: chạy lại hồi quy 41/41 trên `4a5a067`.
- `cases-run-log.txt`, `cases-results.json`: chạy lại 22 ca lượt 1 trên `4a5a067`.
- `runner-attempts/`: 4 lần chạy hỏng do lỗi của chính runner, không phải lỗi sản phẩm.
