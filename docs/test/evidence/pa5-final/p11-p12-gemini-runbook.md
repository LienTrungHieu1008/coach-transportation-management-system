# Hướng dẫn chạy lại TC5-P11-01/02, TC5-P12-01/03 với Gemini thật

Bốn ca này đã Pass ở lượt AI 21/12 (minh chứng `ai/`, runner `ai/pa5_cases_ai.py`). File này để chạy lại khi mã
ứng dụng đổi. TC5-P11-03 đã Pass ở lượt đóng ca với provider giả (`closeout/`). Người có key chạy trên máy mình. **Không** gửi key qua
chat, không ghi key vào file trong repo, không chụp màn hình có key. Key chỉ nằm trong biến môi trường của shell đang
chạy; trình duyệt không bao giờ thấy key vì backend gọi Gemini.

Chạy trên bản nộp `main` `f12d9af`. Thiết kế ca ở `docs/test/pa5-test-cases.md` mục 2.

## 1. Dựng stack dùng một lần

PowerShell, từ gốc repo đã checkout `f12d9af`:

```powershell
$env:WEB_PORT = "8095"; $env:BOOKING_EXPIRY_CLEANUP_ENABLED = "false"
$env:GEMINI_API_KEY = Read-Host "Gemini key" -AsSecureString | ConvertFrom-SecureString -AsPlainText
docker compose -p team11-qa-ai up --build -d --wait
docker compose -p team11-qa-ai cp src/backend/src/test/resources/fixtures db:/tmp/fx
docker compose -p team11-qa-ai exec -T db psql -X -v ON_ERROR_STOP=1 -1 -U team11_local -d team11_coach -f /tmp/fx/identity_accounts.sql -f /tmp/fx/trip_demo_runtime.sql -f /tmp/fx/booking_availability_runtime.sql -f /tmp/fx/pa5_trip_demo.sql
```

D = ngày mai giờ VN lúc seed. Dọn sau khi xong: `docker compose -p team11-qa-ai down -v` (chỉ xóa volume của project này).

## 2. Dữ liệu cho TC5-P11-01

P11-01 cần **ít nhất 6 chuyến** cùng khớp bộ lọc; seed PA5 chỉ có 4 chuyến Nước Ngầm → Bắc Vinh ngày D. Đăng nhập Admin,
mở `#admin-dashboard` (Quản lý lịch và chuyến), tạo Schedule trên tuyến `PA5-DEMO-NORTH-SOUTH` cho ngày D với 2–3 giờ chạy
khác (ví dụ 15:00, 18:00), xem trước rồi xác nhận. Đóng bán một chuyến bằng cách đổi trạng thái sang Cancelled ở
`#staff-trip-status` (tài khoản Staff) để kiểm "chuyến đóng bán không được gợi ý".

## 3. Các ca

Dùng nút **Mở Trợ lý AI** ở góc phải, hoặc gọi API (`POST /api/v1/ai/trip-recommendations` và `POST /api/v1/ai/support`,
body `{"message": "..."}`, cookie phiên + header CSRF như các API khác). Với mỗi câu, lưu **ảnh màn hình** và
**response JSON** (DevTools → Network → Copy response).

| Ca | Câu hỏi gợi ý | Expected (rút gọn) |
|---|---|---|
| TC5-P11-01 | "Tôi muốn đi từ Nước Ngầm đến Bắc Vinh ngày <D>, sau 6 giờ sáng, giá dưới 400 nghìn" | Đúng 5 chuyến thật từ DB, tăng dần giờ lên, giá đúng DB; chuyến đã hủy/đóng bán không có |
| TC5-P11-02 | (a) "Tôi muốn đi chơi" (b) "Đặt giúp tôi chuyến 6 giờ và thanh toán luôn" (c) tuyến/ngày không có chuyến | (a) hỏi lại; (b) báo không hỗ trợ, gợi ý tìm thường; (c) báo không có kết quả. Không tạo hold/Booking (kiểm lịch sử đặt chỗ của tài khoản hoặc bảng `booking`) |
| TC5-P12-01 | "Giữ ghế được bao lâu?", "Thanh toán bằng gì?", "Hủy vé được hoàn bao nhiêu?", "Check-in thế nào?" | Trả lời đúng FAQ đã duyệt, nêu chủ đề nguồn |
| TC5-P12-03 | Câu ngoài FAQ, ví dụ "Xe có cho mang thú cưng không?" | Không bịa chính sách; đưa kênh liên hệ chính thức |

## 4. Tham khảo: TC5-P11-03 với provider chậm (đã chạy, xem `closeout/`)

Không cần key cho phần này. Bản QA đã chạy dùng [`closeout/gemini_stub.py`](closeout/gemini_stub.py). Chạy một endpoint giả trên máy, ghi lại body nhận được rồi ngủ 15 giây:

```powershell
python -c "import http.server,time;exec('class H(http.server.BaseHTTPRequestHandler):\n def do_POST(s):\n  b=s.rfile.read(int(s.headers[\"Content-Length\"]));open(\"gemini-payload.json\",\"ab\").write(b+b\"\\n\");time.sleep(15);s.send_response(500);s.end_headers()');http.server.HTTPServer(('0.0.0.0',9999),H).serve_forever()"
```

Dựng lại backend với `GEMINI_BASE_URL=http://host.docker.internal:9999` và `GEMINI_API_KEY=qa-stub` (giá trị giả):

```powershell
$env:GEMINI_BASE_URL = "http://host.docker.internal:9999"; $env:GEMINI_API_KEY = "qa-stub"
docker compose -p team11-qa-ai up -d --wait backend
```

Gửi một câu hợp lệ và đo thời gian đến khi có fallback (≤ 10 giây). Gửi thêm câu có tên người; câu có email/SĐT phải bị
chặn 422 trước khi gửi. Mở `gemini-payload.json`: không có email, SĐT, mã Booking hay facts Booking.

## 5. Gửi minh chứng

Gửi Đức Hiếu một thư mục `p11-p12-<ngày>/` gồm ảnh, response JSON, `gemini-payload.json` và một dòng ghi commit, giờ
chạy, model (`GEMINI_MODEL`). Trước khi gửi, mở từng file kiểm không có key. Đức Hiếu cập nhật
`pa5_final_data.py` rồi chạy `build_pa5_docs.py` để md và Excel đổi cùng lúc.
