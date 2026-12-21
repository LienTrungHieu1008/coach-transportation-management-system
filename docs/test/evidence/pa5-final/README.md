# Minh chứng lượt cuối PA5 trên bản nộp `main` `f12d9af` (21/12/2026)

Lượt 5 chạy lại toàn bộ 72 ca TC5, hồi quy PA4 + seed PA5 và 8 kịch bản Katalon trên đúng commit nộp. Kết quả từng ca:
[`../../pa5-test-cases.md`](../../pa5-test-cases.md) mục 4. Trang tổng kết và bug report:
[`../../pa5-test-report.md`](../../pa5-test-report.md). Tester: Đinh Đức Hiếu.

## Nội dung

| Thư mục / file | Nội dung |
|---|---|
| `regression/` | Hồi quy PA4 (P04/P05/P07) + 15 ca seed PA5: 41/41 Pass. JSON từng request, `run-log.txt` |
| `main/` | 22 ca lượt 1 (P01–P03, P07-02, P08, A01, A02) |
| `round2/` | 16 ca lượt 2 (P06, P09, P10, P11-03, S04, A03-01…03 phần Hold/giờ) |
| `round3/` | S01-01…03, P12-02, P12-04 (P12-01/03 chỉ quan sát) |
| `s02s03/` | S02-01…04, S03-01…05, C01-01 |
| `a04/` | A04-01…03 |
| `c01/` | C01-01…03 (runner `pa5_cases_c01.py`) |
| `a03/` | Phần còn mở của A03-02/03: xe trùng khung giờ, Trip có Booking Confirmed, đổi xe/giá, song song (runner `pa5_cases_a03.py`) |
| `s01-unavailable/` | S01-01: nguồn vé không đọc được → 503 `TRIP_DATA_UNAVAILABLE` (tạm đổi tên bảng `ticket` trên stack thử rồi đổi lại) |
| `ai/` | Lượt AI trên `team11-qa-ai` (8095) với Gemini thật: P11-01/02, P12-01/03 (`pa5_cases_ai.py`, `ai-run-log.txt`, `responses.json` đủ request/response, `stack.txt`) |
| `vnpay/` | P09-01 với VNPay Sandbox thật trên `team11-qa-vnp` (8096): thanh toán thẻ test NCB, VNPay tự gọi IPN qua tunnel ngrok của nhóm, log nginx, DB, UI, quan sát querydr 99 (`p09-01-sandbox-run-log.txt`, 4 ảnh) |
| `closeout/` | Lượt đóng ca trên `team11-qa-close` (8094): P04-04 và P10-02 đo mốc giờ đến từng giây, S03-02 với Booking Pending và Trip Cancelled, P11-03 với provider AI giả trả lời chậm (`gemini_stub.py`, `pa5_cases_closeout.py`, `closeout-run-log.txt`, `closeout-results.json`, payload provider nhận) |
| `ui/` | Ảnh giao diện và snapshot DB của các bước kiểm tay |
| `katalon/` | Report Katalon xuất từ lượt 1 (0/8, script cũ) và lượt cuối (8/8 Passed): CSV, JUnit, HTML, ảnh |
| `pa5_final_data.py`, `build_pa5_docs.py` | Dữ liệu kết quả 72 ca và script sinh bảng md + hai file Excel |
| `pa5_steps.py` | Dữ liệu thử cụ thể và bước đánh số của 72 ca, dùng cho cột Test step của Excel |
| `case_names.json` | Tên ngắn của 72 ca, dùng chung cho md và Excel |
| `run_group.sh` | Chạy một nhóm runner trên stack dùng một lần `team11-qa-final` (cổng 8092) |
| [`p11-p12-gemini-runbook.md`](p11-p12-gemini-runbook.md) | Hướng dẫn chạy lại P11/P12 với Gemini thật (lượt AI 21/12 đã chạy theo cách tương tự) |

Mỗi thư mục runner có `stack.txt` ghi commit và giờ chạy (UTC). Dòng `PASS`/`16/16 Pass` trong log là tổng kết của
runner; trạng thái QA chính thức là cột Status trong `pa5-test-cases.md`.

## Môi trường

- Docker Compose `compose.yaml`, mỗi nhóm runner một stack mới (`down -v` rồi `up --build`), fixture
  `identity_accounts.sql`, `trip_demo_runtime.sql`, `booking_availability_runtime.sql`, `pa5_trip_demo.sql`.
- VNPay bật với mã TMN và secret sinh ngẫu nhiên mỗi lượt, **chỉ dùng cho QA**; IPN ký HMAC giả lập như
  `PaymentWorkflowIT`. Riêng `team11-qa-vnp` dùng merchant VNPay Sandbox của nhóm và tunnel ngrok của nhóm cho P09-01
  (TMN/secret/authtoken đọc từ file cục bộ ngoài repo, không ghi vào log hay minh chứng). Chỉ `team11-qa-ai` có `GEMINI_API_KEY` thật, đọc từ file env
  cục bộ ngoài repo ngay lúc `docker compose up`; key không có trong repo, log hay minh chứng.
- Kiểm tay: stack `team11-qa-local` (8091), `team11-qa-katalon` (8093) và `team11-qa-close` (8094), cùng mã ứng
  dụng, trình duyệt Chrome 159.
- `team11-qa-close` tắt job dọn hold (`BOOKING_EXPIRY_CLEANUP_ENABLED=false`) và trỏ `GEMINI_BASE_URL` tới
  `closeout/gemini_stub.py` với key giả `qa-stub-not-a-real-key`. Stub chỉ ghi body JSON nhận được, không ghi header.
- Tài khoản thử sinh mỗi lượt với mật khẩu ngẫu nhiên; mật khẩu không nằm trong repo hay log.

## Chạy lại

Từ gốc repo, Git Bash, có Docker và Python 3:

```bash
# Lượt đóng ca: chạy stub trước, rồi runner (đối số xem docstring của pa5_cases_closeout.py)
python -I docs/test/evidence/pa5-final/closeout/gemini_stub.py 9999 <file-payload> 15
bash docs/test/evidence/pa5-final/run_group.sh regression   # hoặc main, round2, round3, s02s03, a04, c01, a03
python -I docs/test/evidence/pa5-final/build_pa5_docs.py   # sinh lại bảng md và hai file Excel
```

`run_group.sh` ghi đè thư mục của nhóm đó trong `pa5-final/` và chỉ xóa volume của project `team11-qa-final`.
`build_pa5_docs.py` dừng nếu 72 ID không khớp giữa thiết kế, kết quả và tên ca, hoặc nếu một file minh chứng không tồn tại.

## Ghi chú

- Lần đầu chạy runner A03 nhận `SEAT_NOT_IN_LAYOUT` vì runner dùng ghế của fixture cho xe mới tạo (lỗi runner). Đã
  sửa để lấy ghế của xe mới, xóa kết quả hỏng và chạy lại; `a03/` là lần chạy đúng.
- P06-03: khi dừng DB của stack thử, thông báo lỗi hiện sau khoảng 60 giây (backend chờ kết nối, nginx 504). Sau đó
  bật lại DB bằng `docker compose -p team11-qa-local start db`.
- Ảnh `a02-01-route-created-form-not-reset.jpg`, `a02-dup-route-english-message.jpg`, `a04-01-db-check.txt` là minh
  chứng của lỗi B5-01…B5-04.
- Lượt đóng ca: lần gọi runner đầu tiên dừng ngay vì truyền đường dẫn repo dạng POSIX cho Python trên Windows
  (`NotADirectoryError`, chưa chạy ca nào; log chỉ còn dòng tiêu đề). Lần hai S03-02 nhận `SEAT_NOT_IN_LAYOUT` vì
  runner chọn ghế 80 không thuộc sơ đồ xe Trip 503 (lỗi dữ liệu của runner). Đã đổi sang ghế 77/96 và chạy lại riêng
  S03-02; `closeout-results.json` là kết quả cuối, log giữ cả ba lần.
- P02-04 và P07-03 trên giao diện: thời điểm hoạt động của phiên được lùi trong DB của stack thử (`spring_session`)
  để mô phỏng rảnh 29:55 và 30:01; P07-03 giữ ghế thật rồi chờ đủ 10 phút, không sửa DB.
- Lượt AI: lần chạy runner đầu dừng sau TC5-P11-02 vì câu SQL đếm Booking của runner sai tên cột (lỗi runner). Lần 2
  chạy lại cả 4 ca, dùng lại 4 Trip đã thêm; lần 3 chạy riêng P11-01 với câu "sau 2 giờ chiều" để chuyến 20:00 đã hủy
  nằm trong 5 chuyến đầu theo giờ. `responses.json` là kết quả cuối, `ai-run-log.txt` giữ cả ba lần.
