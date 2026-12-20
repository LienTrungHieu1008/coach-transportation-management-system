# CTMS-21 PA5 – dữ liệu mô phỏng du lịch

Baseline: origin/main 802b3ac. Fixture mới [pa5_tourism_demo.sql](../../src/backend/src/test/resources/fixtures/pa5_tourism_demo.sql) dành riêng cho PostgreSQL 16 cô lập có tên DB ctms21_tourism, sau Flyway V1–V12. Giữ fixture PA5 cũ phục vụ hồi quy. Không dùng dữ liệu này làm lịch khai thác thực tế.

## Trạng thái local ngày 20/12/2026

- Trên nhánh `fix/remove-tourism-demo-banner`, banner đã được gỡ khỏi code React cùng CSS và cấu hình build `VITE_TOURISM_DEMO` dành riêng cho banner.
- Riêng stack Docker project `ctms21-tourism` tại http://127.0.0.1:15173, đã kiểm tra DB `ctms21_tourism` và cập nhật tên hiển thị trong một transaction. Bỏ tiền tố `Dữ liệu mô phỏng - ` ở `route.route_name` (9 dòng) và `vehicle.vehicle_type` (27 dòng). Ví dụ `Dữ liệu mô phỏng - Limousine 16` thành `Limousine 16`. Trigger bảo vệ cấu trúc xe được tạm vô hiệu hóa trong transaction và bật lại trước khi commit; đối chiếu xác nhận các cột khác và dữ liệu chuyến, lịch, giá, ghế, booking, vé giữ nguyên.
- Tên hiển thị trên stack 15173 đã được rút gọn, nhưng toàn bộ lịch, xe, ghế và giá vẫn là dữ liệu mẫu. Seed SQL giữ nguyên và khi nạp vào DB mới vẫn tạo tên có tiền tố. Việc gỡ banner trong code và đổi tên trong DB local là hai thay đổi riêng biệt.

Kiểm thử thực tế trên stack 15173 sau khi chỉnh tên:

- `npm test -- --run src/App.tourism-live.test.tsx` (chép tạm từ `docs/test/pa5-tourism-live.test.tsx`): 2/2 ca pass với StopCombobox hiện tại, API thật, không có banner, không có tiền tố ở thẻ kết quả và mở được sơ đồ 16 ghế.
- API thật và Chrome headless xác nhận Miền Đông → Đà Lạt ngày 21/12/2026 trả 3 chuyến, lần lượt 06:00 (245.000đ), 13:00 (275.000đ), 22:30 (305.000đ). Chuyến 13:00 là Limousine 16, có đủ 16 ghế trên sơ đồ. Các thẻ đều hiển thị tên tuyến và loại xe đã bỏ tiền tố. Kiểm tra chỉ đọc; không giữ ghế hoặc tạo booking.

## Điểm đón trả và nguồn đối chiếu

Tên địa danh dùng theo cách gọi du lịch quen thuộc. Địa chỉ được chọn đủ nhận diện điểm vật lý, giữ tên địa danh ngay cả khi địa giới hành chính thay đổi. Lộ trình liên tỉnh, lịch, xe, sơ đồ ghế và giá là dữ liệu mô phỏng. Nguồn chỉ đối chiếu sự tồn tại, tên và địa chỉ điểm.

| Địa danh | Điểm, địa chỉ | Nguồn đã tra cứu 19/12/2026 |
|---|---|---|
| TP.HCM | Bến xe Miền Đông, 292 Đinh Bộ Lĩnh | [Đơn vị quản lý bến](https://benxemiendong.com.vn/public/upload/user_upload/images/TIn_tuc/CBTT%202026/Bao%20cao%20tai%20chinh%20da%20duoc%20kiem%20toan%20nam%202025.pdf#page=3) |
| Bảo Lộc | Bến xe Đức Long, 284 Trần Phú | [Bến xe Huế – bến đối lưu](https://www.benxehue.vn/ben-xe-doi-luu/ben-xe-duc-long-bao-loc) |
| Đà Lạt | Bến xe Liên tỉnh, 01 Tô Hiến Thành | [Cổng du lịch Đà Lạt](https://dalat.vn/vi/detailutilities/?child=1793&id=1761) |
| La Gi | Bến xe La Gi, 206 Thống Nhất | [Danh mục UBND Bình Thuận, trang 60](https://vanban.binhthuan.gov.vn/thongtin/filedinhkem/download?maSo=554a62f30102d7afc4623c5d9fa3be4a.pdf#page=60) |
| Phan Thiết | Bến xe phía Bắc, 01 Từ Văn Tư | [Phan Rí Plus](https://phanri.plus/ben-xe-bac-phan-thiet.html) |
| Phan Rang | Bến xe Phan Rang, 23 Thống Nhất | [VinWonders](https://vinwonders.com/vi/wonderpedia/news/ben-xe-phan-rang/) |
| Vĩnh Hy | Điểm cuối xe buýt tại thôn Vĩnh Hy | [QĐ 04/2017, tuyến 03](https://dulieuphapluat.vn/van-ban/giao-thong-van-tai-van-ban/quyet-dinh-04qd-ubnd-nam-2017-phe-duyet-hanh-trinh-diem-dung-xe-buyt-cac-tuyen-dang-hoat-dong-tren-dia-ban-tinh-ninh-thuan-111979.html), [Crystal Bay](https://crystalbaycard.vn/blogs/9-kinh-nghiem-nam-long-khi-du-lich-vinh-vinh-hy-ninh-thuan-mua-he-nay-d56.html) |
| Nha Trang | Bến xe phía Bắc, 01 đường 2 Tháng 4 | [Vexere](https://blog.vexere.com/ben-xe-phia-bac-nha-trang/) |
| Vũng Tàu | Bến xe Vũng Tàu, 192 Nam Kỳ Khởi Nghĩa | [Thông báo mặt bằng bến xe](https://dgts.moj.gov.vn/du-lieu-dau-gia-truc-tuyen/thong-bao-lua-chon/3702/tep/13609#page=2) |
| Cần Thơ | Bến xe Trung tâm, đường dẫn cầu Cần Thơ, Cái Răng | [Đơn vị quản lý bến](https://bxtp.vn/), [Địa chỉ được đối chiếu](https://dailyve.asia/ve-xe-khach/ben-xe/trung-tam-can-tho/) |
| Long Xuyên | Bến xe Long Xuyên, 392 Phạm Cự Lượng | [Danh mục kê khai giá An Giang, trang 14](https://angiang.gov.vn/sites/default/files/2025/03/tap-tin-dinh-kem/tb-1-signed-251qdban-hanh-danh-sach-chuc-thuc-hien-ke-khai-gia-tren-dia-ban-tinh.pdf#page=14) |
| Châu Đốc | Bến xe Châu Đốc, 26 Hồ Tùng Mậu | [Danh mục kê khai giá An Giang, trang 14](https://angiang.gov.vn/sites/default/files/2025/03/tap-tin-dinh-kem/tb-1-signed-251qdban-hanh-danh-sach-chuc-thuc-hien-ke-khai-gia-tren-dia-ban-tinh.pdf#page=14) |
| Đà Nẵng | Bến xe Trung tâm, 148 Tôn Đức Thắng | [Bến xe Đà Nẵng](https://benxedanang.vn/gioi-thieu) |
| Huế | Bến xe phía Nam, 97 An Dương Vương | [Bến xe Huế](https://benxehue.vn/danh-muc/ben-xe-phia-nam) |
| Tam Kỳ | Bến xe Tam Kỳ, QL1A | [Bến xe Huế – bến đối lưu](https://benxehue.vn/ben-xe-doi-luu/ben-xe-tam-ky) |

Vĩnh Hy có nguồn mô tả điểm cuối tuyến ở thôn Vĩnh Hy. Chưa xác minh được số nhà/tọa độ thực địa.

## Lịch demo và giá

D = ngày Việt Nam kế tiếp ngày nạp. Mỗi tuyến có ba slot riêng mỗi ngày D đến D+13, ứng với ba schedule và xe riêng. Ngày kiểm tra D = 20/12/2026, D+13 = 02/01/2027. Mỗi xe có một chuyến mỗi ngày, thời lượng tối đa 10 giờ.

Mốc phút tính từ giờ xuất phát tại bến đầu. Bến giữa đến sớm hơn giờ rời 10 phút. Giá từng leg của slot 13:00 tăng 15.000đ, slot 22:30 tăng 30.000đ so với slot 06:00. Giá toàn tuyến bằng tổng giá leg.

| Tuyến (điểm theo thứ tự, tên bến ở bảng trên) | Phút rời/đến cuối | Giá leg 06:00 (VND) | Giá toàn tuyến 06:00 / 13:00 / 22:30 (VND) |
|---|---|---|---|
| TP.HCM → Bảo Lộc → Đà Lạt | 0 / 240 / 390 | 150.000 + 95.000 | 245.000 / 275.000 / 305.000 |
| TP.HCM → La Gi | 0 / 180 | 150.000 | 150.000 / 165.000 / 180.000 |
| TP.HCM → Phan Rang → Vĩnh Hy | 0 / 360 / 430 | 220.000 + 60.000 | 280.000 / 310.000 / 340.000 |
| TP.HCM → Phan Thiết → Nha Trang | 0 / 230 / 570 | 160.000 + 180.000 | 340.000 / 370.000 / 400.000 |
| TP.HCM → Vũng Tàu | 0 / 150 | 120.000 | 120.000 / 135.000 / 150.000 |
| Cần Thơ → Long Xuyên → Châu Đốc | 0 / 120 / 210 | 105.000 + 70.000 | 175.000 / 205.000 / 235.000 |
| Cần Thơ → TP.HCM | 0 / 240 | 160.000 | 160.000 / 175.000 / 190.000 |
| Đà Nẵng → Huế | 0 / 150 | 110.000 | 110.000 / 125.000 / 140.000 |
| Đà Nẵng → Tam Kỳ → Nha Trang | 0 / 100 / 600 | 75.000 + 300.000 | 375.000 / 405.000 / 435.000 |

Ví dụ ngày 20/12/2026 (UTC+7), cùng bến đầu và cuối:

| Cặp | 06:00 đến | 13:00 đến | 22:30 đến |
|---|---|---|---|
| TP.HCM → Đà Lạt | 12:30 D | 19:30 D | 05:00 D+1 |
| TP.HCM → Vĩnh Hy | 13:10 D | 20:10 D | 05:40 D+1 |
| TP.HCM → La Gi | 09:00 D | 16:00 D | 01:30 D+1 |
| Cần Thơ → Châu Đốc | 09:30 D | 16:30 D | 02:00 D+1 |

Slot 06:00 và 22:30 dùng SEATED_29, slot 13:00 dùng LIMO_16. Chuyến 22:30 TP.HCM → Đà Lạt đón tại Bảo Lộc lúc 02:30 D+1, giá Bảo Lộc → Đà Lạt 125.000đ. Lượt 06:00 giá đoạn này 95.000đ, giờ đón 10:00.

## Dựng demo bằng một lệnh

Mở Docker Desktop và chạy từ thư mục gốc repo trong PowerShell:

```powershell
.\scripts\start-demo.ps1
```

Web mặc định ở http://127.0.0.1:15173. Nếu trùng cổng, truyền `-WebPort 15174`. Script dùng Compose project riêng `ctms21-tourism`, đợi backend qua kiểm tra health sau Flyway, nạp lịch vào DB `ctms21_tourism`, rồi dựng web. Mỗi lần chạy, script xóa volume PostgreSQL của project `ctms21-tourism`, tạo lại database và nạp bộ dữ liệu du lịch cho 14 ngày tính từ ngày mai. Dữ liệu phát sinh trong lần demo trước sẽ bị xóa, kể cả đơn đặt vé. Database của project Compose thông thường dùng volume riêng. Lệnh Docker Compose thông thường không tự nạp dữ liệu du lịch.

## Chạy lại trên DB cô lập từng bước

Từ worktree riêng, dùng tên container mới, không trùng container đang chạy. Ví dụ PowerShell:

```powershell
docker run -d --name ctms21-tourism-review-db --tmpfs /var/lib/postgresql/data -e POSTGRES_DB=ctms21_tourism -e POSTGRES_USER=ctms21_demo -e POSTGRES_PASSWORD=local_demo_only -p 127.0.0.1:15493:5432 postgres:16
Set-Location src/backend
$env:SPRING_DATASOURCE_URL='jdbc:postgresql://127.0.0.1:15493/ctms21_tourism'
$env:SPRING_DATASOURCE_USERNAME='ctms21_demo'
$env:SPRING_DATASOURCE_PASSWORD='local_demo_only'
$env:SERVER_PORT='18494'
$env:SERVER_ADDRESS='127.0.0.1'
# Chỉ cho smoke test thanh toán mô phỏng trong DB cô lập. Không mở URL thanh toán.
$env:VNPAY_ENABLED='true'
$env:VNPAY_TMN_CODE='DEMOCTMS'
$env:VNPAY_HASH_SECRET='ctms21-local-simulation'
$env:VNPAY_RETURN_URL='https://example.invalid/return'
$env:PAYMENT_RECOVERY_ENABLED='false'
.\mvnw.cmd -B -ntp spring-boot:run
```

Trong terminal khác tại root, sau khi health UP và Flyway hiện đủ V1–V12:

```powershell
docker exec ctms21-tourism-review-db psql -U ctms21_demo -d ctms21_tourism -c "select version,success from flyway_schema_history order by installed_rank;"
docker cp src/backend/src/test/resources/fixtures/pa5_tourism_demo.sql ctms21-tourism-review-db:/tmp/tourism.sql
docker exec ctms21-tourism-review-db psql -X -1 -v ON_ERROR_STOP=1 -U ctms21_demo -d ctms21_tourism -f /tmp/tourism.sql
# Lặp lại ngay để kiểm chứng seed không trùng.
docker exec ctms21-tourism-review-db psql -X -1 -v ON_ERROR_STOP=1 -U ctms21_demo -d ctms21_tourism -f /tmp/tourism.sql
python -X utf8 docs/test/pa5-tourism-demo-smoke.py
```

Script smoke tạo account, booking và vé mô phỏng mới qua API, dùng IPN ký với khóa chỉ dành cho test. Không gửi yêu cầu tới VNPay. Khi chạy lại ngày khác seed thêm ngày vào cuối khoảng lịch, giữ trip và booking cũ. Seed dùng khóa transaction, ID ổn định và bỏ qua hàng đã có trước khi kích hoạt guard V6/V7. Dùng DB mới để reset lịch hoặc dữ liệu đã được sửa.

Web dùng bộ lọc không dấu, bỏ khoảng trắng và dấu câu rồi chọn một tên điểm trong danh mục. Request gửi fromStopId/toStopId theo UUID của bến, cùng boardingDate. Lựa chọn mới đi qua API search → detail → seat-availability → booking. Có thể dùng backend port 8080 nếu port này còn trống và chỉ trỏ đến DB demo trên, vì Vite proxy hiện trỏ localhost:8080.

Không đổi contract HTTP, migration Flyway, dependency, cấu hình CI hay fixture hồi quy.

## Lịch sử kiểm thử trực tiếp trước khi gỡ banner

- Flyway V1–V12 trên DB mới, seed lần đầu 15 điểm, 9 tuyến, 23 route_stop, 27 xe/schedule, 666 ghế vật lý, 378 trip, 966 trip_stop và 588 leg_fare.
- Seed lần hai cùng ngày không thêm hàng nghiệp vụ. Kiểm tra khoảng thời gian xe giao nhau trả về 0.
- Smoke HTTP 196 truy vấn tìm chuyến (14 ngày × 14 cặp), ba chuyến mỗi cặp/ngày. API xác nhận giá, giờ qua đêm, hai sơ đồ ghế 29/16. Hold Bảo Lộc → Đà Lạt chặn ghế trên TP.HCM → Đà Lạt, chặng liền kề TP.HCM → Bảo Lộc còn trống. IPN mô phỏng phát hành vé Valid, booking Confirmed đúng UUID bến và ghế.
- Test UI dùng fixture HTTP kiểm tra 4 cách nhập địa danh, tiếp tục đến sơ đồ ghế và gửi đúng UUID.

- Backend: JDK 21.0.13.1, PostgreSQL 16 DB test riêng (team11_test). Lệnh thực tế .\mvnw.cmd -B -ntp verify -DfailIfNoTests=true thành công: 557 unit + 660 IT, 0 fail/error/skip. Lần đầu tên DB/user test không phù hợp guard fixture, lần thứ hai jar đang chạy khóa file đóng gói trên Windows. Đã chạy lại với DB test đặt đúng tên và dừng hai tiến trình demo dùng jar.
- Frontend: Node 24.19.0, npm 11.6.2. npm ci --offline, npm run lint, npm run typecheck, npm test, VITE_TOURISM_DEMO=true npm run build đều thành công. Vitest 23 file, 158 test. Lần thử ban đầu phát hiện trùng nhãn input với ô tìm nhanh trên header, đã sửa nhãn và chạy lại.
- Chạy thêm hai ca UI jsdom với Vite proxy thật nối backend PostgreSQL demo; nhập Da Lat/Lagi, chọn bến thật, xem ba chuyến, mở chi tiết và sơ đồ ghế S01. Kiểm tra banner cùng hai ca này, 2/2 pass. Công cụ trình duyệt và native UI không kết nối được, nên chưa kiểm chứng bằng thao tác trên trình duyệt thật.

## Lặp lại kiểm tra frontend/API trực tiếp

Sử dụng stack `ctms21-tourism` đang chạy tại http://127.0.0.1:15173, đã chỉnh tên local như trên. Kiểm tra danh mục và lịch ngày 21/12/2026 còn có thể tìm kiếm trước khi chạy ca này; nếu kiểm thử dữ liệu nạp cho ngày khác, điều chỉnh ngày lên xe của ca kiểm thử theo lịch thực tế. Không cần bật VNPay cho ca UI công khai. Từ root, dùng Node theo .nvmrc, chép ca kiểm thử trực tiếp vào thư mục source tạm để Vitest nhận đúng import, rồi xóa file tạm sau lần chạy.

```powershell
Copy-Item docs/test/pa5-tourism-live.test.tsx src/frontend/src/App.tourism-live.test.tsx
Set-Location src/frontend
npm.cmd test -- --run src/App.tourism-live.test.tsx
$liveExitCode = $LASTEXITCODE
Remove-Item -LiteralPath src/App.tourism-live.test.tsx
if ($liveExitCode -ne 0) { throw 'Live tourism UI test failed' }
```

### Truy vấn kiểm tra xe chồng thời gian

```sql
WITH times AS (
    SELECT t.trip_id, t.vehicle_id, min(ts.planned_departure_time) AS start_time,
           max(ts.planned_arrival_time) AS end_time
    FROM trip t JOIN trip_stop ts USING (trip_id)
    GROUP BY t.trip_id, t.vehicle_id
)
SELECT count(*) AS overlaps
FROM times a JOIN times b ON a.vehicle_id = b.vehicle_id AND a.trip_id < b.trip_id
    AND a.start_time < b.end_time AND b.start_time < a.end_time;
```

Kiểm tra thêm qua HTTP ngày D cho bốn cặp trọng điểm xác nhận ba mức giá khác nhau mỗi cặp, đúng bảng trên. Kiểm tra sau khi thêm guard V12/định danh user và sau khi tạo booking/vé vẫn nạp lại thành công, không thêm trip hay seat.

Phiên local để review ngày 19/12/2026: web http://127.0.0.1:15173, API http://127.0.0.1:8080, DB ctms21_tourism trong container ctms21-tourism-followup-clean ở loopback 15493. DB này có vé kiểm thử đã phát hành và các account kiểm thử. Các DB sample và test khác thuộc riêng follow-up đã dừng.
