# CTMS-33 — Katalon cho UC-P04 và UC-P07

Project Katalon Studio (WebUI, Groovy) chạy trên giao diện công khai `src/frontend` qua Nginx. Locator dùng
`id`, `role`, `aria-label` và chữ tiếng Việt đang hiển thị; không thêm thuộc tính riêng cho test vào app.

| Test case | UC | Loại | Kiểm tra |
|---|---|---|---|
| `KAT-P04-01` | P04 | Luồng chính | A → C ngày D: 2 chuyến (09:00, 22:30), mỗi chuyến 250.000đ |
| `KAT-P04-02` | P04 | Lỗi nhập | Điểm đón = điểm trả: form báo "Điểm đón và điểm trả phải khác nhau.", không sang trang kết quả |
| `KAT-P04-03` | P04 | Lỗi nghiệp vụ | C → A: hiện "Đoạn đường chưa hợp lệ" (422 `INVALID_SEGMENT`), không hiện "0 chuyến" |
| `KAT-P07-01` | P07 | Luồng chính | Trip ngày A → B: 6 ghế; A1, B2, C1, C2 còn trống; A2, B1 không khả dụng; "4 ghế còn trống" |
| `KAT-P07-02` | P07 | Biên Segment | Trip ngày B → C: A2 (Confirmed A–B) còn trống, B1 (Confirmed A–C) không khả dụng |

Suite: `Test Suites/TS_CTMS33_P04_P07`. Dữ liệu: fixture PA4 A/B/C (`docs/test/p1-trip-demo-manifest.md`,
`src/backend/src/main/java/vn/edu/team11/coach/booking/README.md`).

## Chuẩn bị môi trường

Từ gốc repo, PowerShell. Dùng project Compose riêng để không đụng DB dev; cổng web 8089.

```powershell
$env:WEB_PORT = "8089"; $env:BOOKING_EXPIRY_CLEANUP_ENABLED = "false"
docker compose -p team11-katalon up --build -d --wait
docker compose -p team11-katalon cp src/backend/src/test/resources/fixtures db:/tmp/fx
docker compose -p team11-katalon exec -T db psql -X -v ON_ERROR_STOP=1 -1 -U team11_local -d team11_coach -f /tmp/fx/identity_accounts.sql -f /tmp/fx/trip_demo_runtime.sql -f /tmp/fx/booking_availability_runtime.sql
```

- D = ngày mai giờ Việt Nam **tại lúc seed**. Chạy suite trong cùng ngày seed và trước 08:30 ngày D (cutoff
  Trip ngày). Chạy ngày khác thì đặt `boardingDate` trong profile `default` bằng D của lần seed.
- Seed không chạy lại được trên cùng DB. Reset: `docker compose -p team11-katalon down -v` (chỉ xóa volume
  của project `team11-katalon`), rồi chạy lại ba lệnh trên.

## Kết quả đã chạy

| Lượt | Commit app | Môi trường | Kết quả |
|---|---|---|---|
| 01/12/2026 10:21:45 (giờ VN), tester Đinh Đức Hiếu | `main` `f0252e6` | Katalon Studio 11.7.0, Chrome 158.0.8127.88, Windows 11; fixture PA4 seed sáng 01/12, D = 02/12/2026 | **5/5 Passed**, 40,3 giây |

| Test case | Status | Thời gian |
|---|---|---|
| KAT-P04-01 | Passed | 9,454 s |
| KAT-P04-02 | Passed | 6,152 s |
| KAT-P04-03 | Passed | 5,905 s |
| KAT-P07-01 | Passed | 9,378 s |
| KAT-P07-02 | Passed | 8,878 s |

Minh chứng: `docs/test/evidence/pa5-ctms33/` gồm CSV và JUnit do Katalon xuất (tên máy, IP và đường dẫn
cá nhân trong JUnit đã thay bằng `REDACTED`/`<repo>`) và ảnh Log Viewer. Hai lượt trước đó cùng ngày (10:08,
10:11) Fail 5/5 do lỗi môi trường, không phải lỗi app: JVM không tạo được loopback socket, rồi ChromeDriver
đi kèm cũ hơn Chrome. Xem mục Sự cố môi trường.

## Sự cố môi trường trên Windows

- *Invalid Redirect Uri* khi đăng nhập hoặc `IOException: Unable to establish loopback connection` khi chạy:
  thêm `-Djdk.net.unixdomain.tmpdir=C:\Apps\Katalon\uds-tmp` vào cuối `katalon.ini` và mở Katalon từ shell có
  `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:\Apps\Katalon\uds-tmp` (thư mục phải tồn tại).
- *Chrome WebDriver is not up to date*: *Tools > Update WebDrivers > Chrome*.
- Đăng nhập Katalon từ chối email cá nhân (`error-business-email`); dùng email trường.

## Chạy

1. Katalon Studio 11.7.0 → *File > Open Project* → thư mục này. Đăng nhập tài khoản Katalon khi được hỏi.
2. *Tools > Update WebDrivers > Chrome* nếu Chrome mới hơn driver đi kèm.
3. Mở `Test Suites/TS_CTMS33_P04_P07` → chọn Chrome → Run. Báo cáo nằm ở `Reports/` (bị gitignore; đính kèm
   bản xuất HTML/PDF vào CTMS-33 làm minh chứng).
