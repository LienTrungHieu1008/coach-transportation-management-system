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
| `ui/` | Ảnh giao diện và snapshot DB của các bước kiểm tay |
| `katalon/` | Report Katalon xuất từ lượt 1 (0/8, script cũ) và lượt cuối (8/8 Passed): CSV, JUnit, HTML, ảnh |
| `pa5_final_data.py`, `build_pa5_docs.py` | Dữ liệu kết quả 72 ca và script sinh bảng md + hai file Excel |
| `case_names.json` | Tên ngắn của 72 ca, dùng chung cho md và Excel |
| `run_group.sh` | Chạy một nhóm runner trên stack dùng một lần `team11-qa-final` (cổng 8092) |
| [`p11-p12-gemini-runbook.md`](p11-p12-gemini-runbook.md) | Hướng dẫn owner P11/P12 chạy 5 ca còn mở với Gemini thật |

Mỗi thư mục runner có `stack.txt` ghi commit và giờ chạy (UTC). Dòng `PASS`/`16/16 Pass` trong log là tổng kết của
runner; trạng thái QA chính thức là cột Status trong `pa5-test-cases.md`.

## Môi trường

- Docker Compose `compose.yaml`, mỗi nhóm runner một stack mới (`down -v` rồi `up --build`), fixture
  `identity_accounts.sql`, `trip_demo_runtime.sql`, `booking_availability_runtime.sql`, `pa5_trip_demo.sql`.
- VNPay bật với mã TMN và secret sinh ngẫu nhiên mỗi lượt, **chỉ dùng cho QA**; IPN ký HMAC giả lập như
  `PaymentWorkflowIT`. Không có merchant thật, không có `GEMINI_API_KEY`.
- Kiểm tay: stack `team11-qa-local` (8091) và `team11-qa-katalon` (8093), cùng commit, trình duyệt Chrome 159.
- Tài khoản thử sinh mỗi lượt với mật khẩu ngẫu nhiên; mật khẩu không nằm trong repo hay log.

## Chạy lại

Từ gốc repo, Git Bash, có Docker và Python 3:

```bash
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
