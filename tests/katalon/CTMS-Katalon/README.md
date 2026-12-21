# CTMS-33/34 — Katalon cho UC-P04, UC-P07 và UC-S03

Project Katalon Studio (WebUI, Groovy) chạy trên giao diện công khai `src/frontend` qua Nginx. Locator dùng
`id`, `role`, `aria-label` và chữ tiếng Việt đang hiển thị; không thêm thuộc tính riêng cho test vào app.

| Test case | UC | Loại | Kiểm tra |
|---|---|---|---|
| `KAT-P04-01` | P04 | Luồng chính | A → C ngày D: 2 chuyến (09:00, 22:30), mỗi chuyến 250.000đ |
| `KAT-P04-02` | P04 | Lỗi nhập | Điểm đón = điểm trả: form báo "Điểm đón và điểm trả phải khác nhau.", không sang trang kết quả |
| `KAT-P04-03` | P04 | Lỗi nghiệp vụ | C → A: hiện "Đoạn đường chưa hợp lệ" (422 `INVALID_SEGMENT`), không hiện "0 chuyến" |
| `KAT-P07-01` | P07 | Luồng chính | Trip ngày A → B: 6 ghế; A1, B2, C1, C2 còn trống; A2, B1 không khả dụng; "4 ghế còn trống" |
| `KAT-P07-02` | P07 | Biên Segment | Trip ngày B → C: A2 (Confirmed A–B) còn trống, B1 (Confirmed A–C) không khả dụng |
| `KAT-S03-01` | S03 + C01 | Luồng chính | Staff đăng nhập, chọn Trip, nhập mã vé hợp lệ → thẻ xem lại đúng hành khách, ghế, Điểm lên → Xác nhận → "Đã check-in" |
| `KAT-S03-02` | S03 | A3 | Mã vé đã check-in (gõ chữ thường) → "Vé đã được check-in", "Vé này đã check-in lúc …", không có nút xác nhận |
| `KAT-S03-03` | S03 | A2/A4 | Vé đã hủy qua P10 → "Vé đã bị hủy"; mã không tồn tại → "Không tìm thấy vé"; không có nút xác nhận |

Suite:

- `Test Suites/TS_CTMS33_P04_P07`: 5 kịch bản P04/P07, profile `default`, dữ liệu fixture PA4 A/B/C
  (`docs/test/p1-trip-demo-manifest.md`, `src/backend/src/main/java/vn/edu/team11/coach/booking/README.md`).
- `Test Suites/TS_PA5_P04_P07_S03`: 8 kịch bản (5 kịch bản trên + 3 S03) chạy trên **một** commit. Cần profile
  `local` do `setup/s03_setup.py` sinh (mục Chuẩn bị cho S03). Mỗi lượt chạy làm đổi dữ liệu (KAT-S03-01 check-in
  vé hợp lệ), nên trước mỗi lượt chạy lại script setup để có vé mới.

Keyword: `Keywords/ctms/JourneyUi.groovy` (P04/P07), `Keywords/ctms/StaffUi.groovy` (đăng nhập Staff, soát vé).
Mật khẩu Staff gõ qua WebDriver nên không hiện trong log của Katalon.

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

## Chuẩn bị cho S03 (suite `TS_PA5_P04_P07_S03`)

Stack dùng một lần, có fixture PA4 và PA5, bật VNPay với mã TMN và secret **chỉ dùng cho QA** (tự sinh, không phải
merchant thật, không commit, không dán vào chat). IPN được giả lập bằng chữ ký HMAC như `PaymentWorkflowIT`.

```powershell
$env:WEB_PORT = "8091"; $env:BOOKING_EXPIRY_CLEANUP_ENABLED = "false"
$env:VNPAY_ENABLED = "true"; $env:VNPAY_TMN_CODE = "<mã TMN thử>"; $env:VNPAY_HASH_SECRET = "<secret thử>"
$env:VNPAY_RETURN_URL = "https://qa.example.invalid/payment/return"
docker compose -p team11-qa-katalon up --build -d --wait
docker compose -p team11-qa-katalon cp src/backend/src/test/resources/fixtures db:/tmp/fx
docker compose -p team11-qa-katalon exec -T db psql -X -v ON_ERROR_STOP=1 -1 -U team11_local -d team11_coach -f /tmp/fx/identity_accounts.sql -f /tmp/fx/trip_demo_runtime.sql -f /tmp/fx/booking_availability_runtime.sql -f /tmp/fx/pa5_trip_demo.sql
python -I tests/katalon/CTMS-Katalon/setup/s03_setup.py --base-url http://127.0.0.1:8091 --project team11-qa-katalon --tmn-code "<mã TMN thử>" --hash-secret "<secret thử>"
```

Trip PA5 cũng chạy ngày D = ngày mai lúc seed. Chạy suite trong ngày seed, hoặc đặt `boardingDate` trong profile
`default` bằng D. Bộ chọn chuyến của S03 và tìm chuyến P04/P07 đều lọc theo D.

Script tạo Passenger + Staff với mật khẩu ngẫu nhiên, một Booking 2 vé đã thanh toán trên Trip PA5 T504 (vé 2
check-in qua API), một Booking 1 vé đã thanh toán rồi hủy qua P10, rồi ghi `Profiles/local.glbl` (bị gitignore).
Trong Katalon chọn profile `local` ở góc phải thanh công cụ trước khi Run. Dọn: `docker compose -p team11-qa-katalon down -v`.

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

Lượt 16/12/2026 trên `main` `1b72532`: 5/5 Passed, minh chứng `docs/test/evidence/pa5-ctms33-main/`.

| Lượt `TS_PA5_P04_P07_S03` | Commit app | Môi trường | Kết quả |
|---|---|---|---|
| 19/12/2026 18:11:35 (giờ VN) | `7f83bf8` (backend = `main` `802b3ac`) | Katalon Studio 11.7.0, Chrome 159.0.8154.108, Windows 11; stack `team11-qa-ui` | 7 Passed, 1 Failed: KAT-P07-01 locator `//aside//p` cũ sau #37 (UI vẫn hiện đúng "4 ghế còn trống"); đã sửa script |
| 19/12/2026 22:25:09 (giờ VN), tester Đinh Đức Hiếu | như trên | như trên, dữ liệu S03 sinh mới | **8/8 Passed**, 1 phút 56 giây |
| 19/12/2026 23:32:16 (giờ VN), tester Đinh Đức Hiếu | `f90e0d5` giao diện S02/S03 làm lại (backend = `main` `802b3ac`) | như trên, dữ liệu S03 sinh mới | **8/8 Passed**, 1 phút 57 giây, không sửa script |
| 21/12/2026 14:12:51 (giờ VN), tester Đinh Đức Hiếu | **bản nộp `main` `f12d9af`** | Katalon Studio 11.7.0, Chrome 159.0.8154.108, Windows 11; stack `team11-qa-katalon` (cổng 8093), fixture PA4 + PA5 seed 21/12, D = 22/12/2026 | 0/8 Passed: script cũ. P04/P07 gọi `selectOptionByLabel` trên `#from-stop` nhưng từ #79/#80 ô điểm đi/đến là combobox `<input>`. S03 tìm `#s03-trip` (ô chọn Trip thủ công) đã bỏ ở #78. UI vẫn đúng khi kiểm tay. Đã sửa keyword |
| 21/12/2026 14:18:40 (giờ VN), tester Đinh Đức Hiếu | **bản nộp `main` `f12d9af`** | như trên, dữ liệu S03 sinh mới (`s03_setup.py`) | **8/8 Passed**, 2 phút 16 giây (lượt cuối, dùng cho hồ sơ nộp) |

Minh chứng lượt cuối trên bản nộp: `docs/test/evidence/pa5-final/katalon/`. Gồm CSV, JUnit và HTML do Katalon xuất,
tên máy, IP và đường dẫn cá nhân đã thay bằng `REDACTED`/`<repo>`. Thêm ảnh Job Progress/Log Viewer và ảnh lỗi
của lượt 0/8. Các lượt trước bản nộp: `docs/test/evidence/pa5-katalon-8/`.

Sửa ngày 21/12 (chỉ script test, không đổi app):

- `JourneyUi.search`: gõ tên điểm vào combobox rồi bấm `li[role=option]` có tên trùng trong listbox
  `aria-label="Điểm xuất phát"`/`"Điểm trả"`. Sau đó kiểm `value` của ô.
- `JourneyUi.verifyResultCount`: dòng "N chuyến phù hợp" nay là `div[role=status]`, không còn là `p`.
- `StaffUi.openCheckInForTrip`: đặt "Từ ngày"/"Đến ngày" = D trong bộ chọn chuyến nhúng ở tab Check-in. Bấm
  "Áp dụng bộ lọc", rồi bấm "Chọn chuyến" ở dòng có `data-trip-id` = Trip của profile. Cuối cùng chờ nút đổi thành
  "✓ Đã chọn".

Minh chứng lượt 01/12: `docs/test/evidence/pa5-ctms33/` gồm CSV và JUnit do Katalon xuất (tên máy, IP và đường dẫn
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
3. Mở `Test Suites/TS_CTMS33_P04_P07` (profile `default`) hoặc `Test Suites/TS_PA5_P04_P07_S03` (profile `local`)
   → chọn Chrome → Run. Báo cáo nằm ở `Reports/` (bị gitignore). Trước khi commit minh chứng, thay tên máy, IP và
   đường dẫn cá nhân trong JUnit/CSV bằng `REDACTED`/`<repo>`.
