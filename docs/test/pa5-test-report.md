# PA5 — Báo cáo kiểm thử và trang tổng kết (CTMS-35)

**Người lập:** Đinh Đức Hiếu · **Ngày chạy/lập:** 21/12/2026 · **Phiên bản:** 1.0. Bản final cho Issue #81: chạy lại
toàn bộ trên bản nộp `main` `f12d9af`. Bản 0.6 (lượt 1–4, 16–19/12) xem lịch sử git của file này.

**Bản nộp được kiểm thử: `main` `f12d9af`** ("Fix Booking UI và luồng quay về từ VNPay (#77)"). Mọi kết quả trong báo
cáo này, trong [`pa5-test-cases.md`](pa5-test-cases.md) và trong hai file Excel áp dụng cho commit đó.

| Tài liệu | Nội dung |
|---|---|
| [`pa5-test-cases.md`](pa5-test-cases.md) | 72 ca: thiết kế (mục 2), kết quả lượt cuối (mục 4), ca cần duyệt (mục 5) |
| [`PA5-Group11-test-cases.xlsx`](PA5-Group11-test-cases.xlsx) | Cùng 72 ca theo mẫu PA4 (sheet Features, Test cases) |
| [`PA5-Group11-test-report.xlsx`](PA5-Group11-test-report.xlsx) | Mẫu PA4: Test summary report, Bug report; thêm sheet Approval và Katalon |
| [`evidence/pa5-final/`](evidence/pa5-final/) | Log runner, JSON, ảnh UI, snapshot DB, report Katalon của lượt cuối |
| [`tests/katalon/CTMS-Katalon/`](../../tests/katalon/CTMS-Katalon/) | Project Katalon, script, suite, hướng dẫn chạy (`README.md`) |

## 1. Bản nộp và môi trường

| Mục | Giá trị |
|---|---|
| Commit | `main` `f12d9af` (21/12/2026). Mã ứng dụng của nhánh bàn giao này giống hệt `f12d9af`; nhánh chỉ thêm tài liệu, script kiểm thử và Katalon |
| Môi trường | Windows 11, Docker Compose `compose.yaml` (nginx web, backend Spring Boot, PostgreSQL 16, Flyway). Ba project dùng một lần: `team11-qa-final` (8092, runner API), `team11-qa-local` (8091, kiểm tay), `team11-qa-katalon` (8093, Katalon và kiểm tay) |
| Dữ liệu | `identity_accounts.sql`, `trip_demo_runtime.sql`, `booking_availability_runtime.sql`, `pa5_trip_demo.sql`; D = ngày mai giờ VN lúc seed = 22/12/2026. Tài khoản thử sinh mỗi lượt, mật khẩu không commit |
| VNPay | Bật với mã TMN và secret **chỉ dùng cho QA**; IPN và return được giả lập bằng chữ ký HMAC như `PaymentWorkflowIT` |
| Công cụ | Runner Python gọi API thật; Chrome 159 cho bước UI; Katalon Studio 11.7.0 |
| Tester | Đinh Đức Hiếu |

Tiền điều kiện khó tạo bằng luồng thật được đặt trong DB của stack thử, gồm: lùi giờ chuyến, vé CheckedIn trước S03,
giá 100.005, Hold hết hạn, tạm đổi tên bảng `ticket`. Mỗi lần như vậy đều ghi ở Actual hoặc log của ca. Không đụng DB dev.

## 2. Trang tổng kết

<!-- PA5-FINAL-SUMMARY:BEGIN -->

Bản nộp `main` `f12d9af`, chạy lại toàn bộ ngày 21/12/2026, tester Đinh Đức Hiếu.

- Số mục kiểm thử: **21** (20 UC + UC-C01 tính độc lập). Số ca: **72**.
- Pass **61**, Pass (API) **3**, Pass (test tự động) **3**, Pass (một phần) **1**, Blocked **4**, Fail **0**.
- Lỗi mới: 4 (đều Low, Open), không gắn ca Fail nào.
- Katalon: 8/8 Passed (21/12/2026 14:18:40, 2 phút 15,7 giây).

Số liệu sinh từ cùng nguồn với bảng mục 4 của `pa5-test-cases.md` và hai file Excel; đối chiếu: tổng từng cột của bảng dưới bằng số đếm Status của 72 dòng.

| Mục | Tên | Owner | Tổng | Pass | Pass (API) | Pass (test tự động) | Pass (một phần) | Blocked | Fail |
|---|---|---|---|---|---|---|---|---|---|
| UC-P01 | Register Account — Đăng ký tài khoản Passenger | Trung Hiếu | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-P02 | Log In — Đăng nhập, khôi phục và hết hạn phiên | Trung Hiếu | 4 | 3 | 1 | 0 | 0 | 0 | 0 |
| UC-P03 | Log Out — Đăng xuất, vô hiệu phiên và CSRF | Trung Hiếu | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-P04 | Search Trips — Tìm chuyến theo Stop lên/xuống và ngày | Phương | 4 | 3 | 0 | 1 | 0 | 0 | 0 |
| UC-P05 | View Trip Details — Xem chi tiết chuyến, giá chặng, điều kiện đặt | Phương | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| UC-P06 | View Electronic Ticket and Booking History — Lịch sử Booking và vé điện tử | Huy | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-P07 | View Seat Availability — Tình trạng ghế theo Segment | Huy | 3 | 2 | 1 | 0 | 0 | 0 | 0 |
| UC-P08 | Create Temporary Booking — Giữ chỗ 10 phút, tạo Booking Pending | Huy | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| UC-P09 | Make Test Payment — Thanh toán VNPay Sandbox, IPN, phát vé | Huy | 3 | 2 | 1 | 0 | 0 | 0 | 0 |
| UC-P10 | Cancel Booking — Hủy Booking và yêu cầu hoàn tiền | Huy | 3 | 2 | 0 | 1 | 0 | 0 | 0 |
| UC-P11 | Get AI Trip Recommendations — Gợi ý chuyến bằng AI (Gemini) | Hoàng | 3 | 0 | 0 | 0 | 1 | 2 | 0 |
| UC-P12 | Ask AI Customer Support — Hỏi đáp hỗ trợ khách hàng bằng AI | Hoàng | 4 | 2 | 0 | 0 | 0 | 2 | 0 |
| UC-S01 | View Upcoming Departures — Chuyến sắp khởi hành và số vé | Phương | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-S02 | Look Up Booking — Staff tra cứu Booking/vé | Đức Hiếu | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| UC-S03 | Check In Passenger — Staff check-in từng vé | Đức Hiếu | 5 | 4 | 0 | 1 | 0 | 0 | 0 |
| UC-C01 | Validate Ticket for Check-in — Kiểm tra điều kiện check-in (S03 include) | Đức Hiếu | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-S04 | Update Trip Status — Khởi hành, hoàn thành, hủy chuyến | Trung Hiếu | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-A01 | Manage Vehicles and Seat Layout — Quản lý xe và sơ đồ ghế | Phương | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-A02 | Manage Routes and Stops — Quản lý tuyến và điểm dừng | Phương | 4 | 4 | 0 | 0 | 0 | 0 | 0 |
| UC-A03 | Manage Schedules and Trip Instances — Lịch chạy và sinh chuyến | Phương | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| UC-A04 | Review Bookings and Operations Overview — Tổng quan Booking (chỉ đọc) | Trung Hiếu | 3 | 3 | 0 | 0 | 0 | 0 | 0 |
| **Tổng** | 21 mục | | **72** | **61** | **3** | **3** | **1** | **4** | **0** |

### Ca cần duyệt

| ID | Status | Phần chưa kiểm runtime | Lý do | Người xử lý tiếp |
|---|---|---|---|---|
| TC5-P11-01 | Blocked | Toàn bộ ca: câu hỏi hợp lệ nhận đúng 5 chuyến thật từ provider | Môi trường QA không có `GEMINI_API_KEY`; không gửi key qua chat hay repo | Hoàng chạy trên máy có key, gửi request/response đã che key |
| TC5-P11-02 | Blocked | Toàn bộ ca: câu mơ hồ, yêu cầu đặt giúp, không có chuyến khớp | Như TC5-P11-01 | Hoàng |
| TC5-P12-01 | Blocked | Câu hỏi FAQ tự do cần provider phân loại | Như TC5-P11-01 | Hoàng |
| TC5-P12-03 | Blocked | Lỗi FAQ và câu hỏi ngoài FAQ với provider thật | Như TC5-P11-01 | Hoàng |
| TC5-P11-03 | Pass (một phần) | Timeout > 10 giây và payload thật gửi Gemini | Cần provider thật | Hoàng |
| TC5-P04-04 | Pass (test tự động) | Đúng mốc cutoff trước 1 giây / đúng giây | Cần đồng hồ điều khiển được; có test đồng hồ cố định trong CI | Trung Hiếu duyệt dùng test tự động làm minh chứng |
| TC5-P10-02 | Pass (test tự động) | Đúng mốc 12:00:00 / 11:59:59 | Cần đồng hồ điều khiển được; có unit test `CancellationPolicyTests` | Trung Hiếu duyệt dùng test tự động làm minh chứng |
| TC5-S03-02 | Pass (test tự động) | Booking Pending có vé; Trip Cancelled còn vé Valid | Luồng thật không tạo được: P09 chỉ phát vé khi Booking Confirmed, S04 hủy vé trước khi hủy Trip. Có unit test | Trung Hiếu duyệt dùng test tự động hoặc sửa Expected |
| TC5-P02-04 | Pass (API) | Giao diện xóa dữ liệu bảo vệ khi phiên hết hạn | Phải chờ 30 phút thật trên trình duyệt; API đã kiểm đủ mốc | Trung Hiếu duyệt hoặc giao Hoàng kiểm tay |
| TC5-P07-03 | Pass (API) | Đo tay trên giao diện mốc t0+9:59 / t0+10:00 | Cần canh giờ thật; API và DB đã kiểm trước và sau hạn | Trung Hiếu duyệt hoặc giao Huy kiểm tay |
| TC5-P09-01 | Pass (API) | Thanh toán qua merchant VNPay Sandbox thật (redirect, IPN thật) | Stack QA dùng TMN/secret thử, IPN giả lập bằng chữ ký HMAC; không dùng tài khoản merchant thật | Huy gửi minh chứng lần chạy Sandbox ở PR #77 |

### Lỗi (Bug report)

| Bug ID | Tiêu đề | Bước tái hiện | Actual | Expected | UC | Mức | Trạng thái | Ca | Minh chứng |
|---|---|---|---|---|---|---|---|---|---|
| B5-01 | Form tạo Stop/Route không reset sau khi lưu | 1. Admin mở Quản lý tuyến (#admin-routes). 2. Tạo Stop mới, bấm Lưu. 3. Tạo Route với 2 Stop, bấm Lưu. | Sau khi lưu thành công, các ô vẫn giữ giá trị vừa nhập; form Stop vẫn ở chế độ "Tạo" với dữ liệu cũ | Form trống (hoặc chuyển sang xem bản ghi vừa tạo) để tránh tạo trùng | UC-A02 | Low | Open | TC5-A02-01 | [a02-01-route-created-form-not-reset.jpg](evidence/pa5-final/ui/a02-01-route-created-form-not-reset.jpg) |
| B5-02 | Trùng mã tuyến báo tiếng Anh, ở đầu trang | 1. Admin tạo Route mã X. 2. Tạo tiếp Route khác cùng mã X, bấm Lưu. | Hiện "Route code already exists." (tiếng Anh, từ backend) ở đầu trang, ngoài tầm nhìn nút Lưu | Thông báo tiếng Việt cạnh ô Mã tuyến, ví dụ "Mã tuyến đã tồn tại." | UC-A02 | Low | Open | TC5-A02-02 | [a02-dup-route-english-message.jpg](evidence/pa5-final/ui/a02-dup-route-english-message.jpg) |
| B5-03 | Lý do hoàn tiền hiện mã enum chưa dịch | 1. Passenger hủy Booking đã thanh toán (P10). 2. Admin mở #admin-bookings, chọn Booking đó, xem mục Hoàn tiền. | Lý do hiện `PASSENGER_CANCELLATION` | Nhãn tiếng Việt, ví dụ "Hành khách hủy" | UC-A04 | Low | Open | TC5-A04-01 | [a04-01-db-check.txt](evidence/pa5-final/ui/a04-01-db-check.txt) |
| B5-04 | Chi tiết Booking liệt kê ghế ngược thứ tự | 1. Đặt Booking 2 ghế L15, L16 (hành khách 105, 106). 2. Mở chi tiết ở #admin-bookings hoặc màn hủy P10. | Ghế L16 (hành khách 106) đứng trước L15 (hành khách 105) | Theo thứ tự ghế hoặc thứ tự hành khách đã nhập | UC-A04, UC-P10 | Low | Open | TC5-A04-01 | [a04-01-db-check.txt](evidence/pa5-final/ui/a04-01-db-check.txt) |

Ghi nhận không mở bug:

- P06-03: khi DB dừng, thông báo lỗi hiện sau khoảng 60 giây (backend chờ kết nối DB, nginx trả 504). Đây là kịch bản làm hỏng hạ tầng có chủ đích; UI vẫn đúng: thông báo lỗi khác trạng thái rỗng.
- S01 / bộ chọn chuyến: lượt QA trước có lúc phải bấm "Áp dụng bộ lọc" hai lần. Lượt 5 (tay và Katalon) không tái hiện.

### Kết quả Katalon lượt cuối

Suite `TS_PA5_P04_P07_S03`, bắt đầu 21/12/2026 14:18:40 (giờ VN), 2 phút 15,7 giây, Katalon Studio 11.7.0, Chrome 159.0.8154.108, Windows 11; stack Compose team11-qa-katalon (cổng 8093), app `f12d9af`: **8/8 Passed**.

| Kịch bản | Ca TC5 | Bước | Kiểm tra | Kết quả lượt cuối |
|---|---|---|---|---|
| KAT-P04-01 | TC5-P04-01 (PA4 TC-P04-01/02) | Tìm Demo Stop A → C ngày D | 2 chuyến 09:00 và 22:30, mỗi chuyến 250.000đ | Passed (12,6 s) |
| KAT-P04-02 | TC5-P04-03 (PA4 TC-P04-05) | Chọn điểm đón = điểm trả, bấm Tìm chuyến | Form báo "Điểm đón và điểm trả phải khác nhau.", không sang trang kết quả | Passed (9,6 s) |
| KAT-P04-03 | TC5-P04-03 (PA4 TC-P04-05) | Tìm C → A | "Đoạn đường chưa hợp lệ", nút Sửa tiêu chí, không hiện số chuyến | Passed (9,4 s) |
| KAT-P07-01 | TC5-P07-01 (PA4 TC-P07-01) | Chuyến ngày A → B, mở tình trạng ghế | 6 ghế; A1, B2, C1, C2 trống; A2, B1 không khả dụng; "4 ghế còn trống" | Passed (12,6 s) |
| KAT-P07-02 | TC5-P07-01 (PA4 TC-P07-02) | Chuyến ngày B → C (lên 11:00), mở tình trạng ghế | A2 trống (A–B không giao B–C), B1 không khả dụng (A–C) | Passed (11,9 s) |
| KAT-S03-01 | TC5-S03-01, TC5-C01-01 | Staff đăng nhập, chọn chuyến T504, nhập mã vé hợp lệ, xác nhận | Thẻ xem lại đúng hành khách, ghế, Điểm lên; "Đã check-in" | Passed (26,7 s) |
| KAT-S03-02 | TC5-S03-02, TC5-C01-02 | Nhập mã vé đã check-in (viết thường) | "Vé đã được check-in", có giờ check-in, không có nút xác nhận | Passed (25,7 s) |
| KAT-S03-03 | TC5-S03-02, TC5-C01-02 | Nhập mã vé đã hủy, rồi mã không tồn tại | "Vé đã bị hủy"; "Không tìm thấy vé"; không có nút xác nhận | Passed (26,7 s) |

<!-- PA5-FINAL-SUMMARY:END -->

## 3. Chạy lại (retest) kèm minh chứng

Lượt 5 chạy lại toàn bộ trên `f12d9af`. Các ca từng mở ở bảng 70 ca của #68 đã được xử lý như sau:

| Ca | Trạng thái ở #68 (19/12) | Lượt 5 (21/12, `f12d9af`) | Minh chứng |
|---|---|---|---|
| TC5-P06-03 | Pass (một phần): thiếu lỗi đọc dữ liệu, UI | **Pass**: UI rỗng khác UI lỗi; dừng DB → thông báo lỗi + Tải lại; bật lại → hồi phục | [`p06-03-empty-history.jpg`](evidence/pa5-final/ui/p06-03-empty-history.jpg), [`p06-03-read-error.jpg`](evidence/pa5-final/ui/p06-03-read-error.jpg) |
| TC5-A03-02 | Pass (một phần): thiếu xe trùng khung giờ | **Pass**: 409 `VEHICLE_TIME_CONFLICT`, không tạo một phần | [`a03/`](evidence/pa5-final/a03/) |
| TC5-A03-03 | Pass (một phần): thiếu đổi xe/Route/giá, Confirmed, song song | **Pass**: Confirmed chặn mọi thay đổi; Trip trống đổi được; song song đúng một bên thắng | [`a03/`](evidence/pa5-final/a03/) |
| TC5-S01-01 | Pass (một phần): thiếu nguồn vé không đọc được | **Pass**: 503 `TRIP_DATA_UNAVAILABLE`, không trả 0; UI số vé khớp DB, chuyển đúng Trip sang S03 | [`s01-unavailable/`](evidence/pa5-final/s01-unavailable/), [`s01-01-db-check.txt`](evidence/pa5-final/ui/s01-01-db-check.txt) |
| TC5-P10-02 | Pass (một phần): thiếu đúng mốc 12:00:00 | **Pass (test tự động)**: runtime 12:02/11:58 đạt; mốc đúng giây có unit test | [`round2/`](evidence/pa5-final/round2/) |
| TC5-S03-02 | Pass (một phần): 2 nhánh không tạo được | **Pass (test tự động)**: phần runtime và Katalon đạt; 2 nhánh có unit test | [`s02s03/`](evidence/pa5-final/s02s03/), [`katalon/`](evidence/pa5-final/katalon/) |
| TC5-P11-03 | Pass (một phần) | Không đổi: cần provider thật | [`round2/`](evidence/pa5-final/round2/) |
| TC5-P11-01/02, TC5-P12-01/03 | Blocked | Không đổi: thiếu `GEMINI_API_KEY`. Hoàng chạy và gửi minh chứng đã che key | — |
| 23 ca Pass (API) | Pass (API) | 16 ca thành **Pass** sau khi kiểm UI trên bản nộp: P01-01, P02-01, P03-01, P04-01/02/03, P05-01/02, P06-01, P07-01, P08-01, P10-01, S04-01, A01-01, A02-01, A03-01 (P04-03 qua Katalon). P05-03, P05-04, P12-04 là ca mức API, đạt đủ Expected nên thành **Pass**. P04-04 thành **Pass (test tự động)** vì mốc cutoff đúng giây chỉ có test trong CI. P02-04, P07-03, P09-01 giữ **Pass (API)** | [`ui/`](evidence/pa5-final/ui/), [`regression/`](evidence/pa5-final/regression/) |
| TC5-P09-01 | Pass (API) | Không đổi: chưa có minh chứng VNPay Sandbox đủ luồng. Đã đề nghị Huy gửi minh chứng lần chạy ở PR #77; có minh chứng thì cập nhật thành Pass | [`round2/`](evidence/pa5-final/round2/) |
| C01 | 1 ca trong S03 | Tính **độc lập**, đủ 3 ca: TC5-C01-01/02/03 đều Pass | [`c01/`](evidence/pa5-final/c01/) |

Lỗi PA4 B01–B03 (sửa ở PR #20): hồi quy lượt 5 Pass. Thông báo lỗi tiếng Việt được KAT-P04-03 kiểm. Màn ghế xử lý 409
và trạng thái hết ghế được hồi quy API kiểm (`TC-P07-06`, `TC-P07-04` bộ hết ghế).

**Hồi quy PA4 + seed PA5 (CTMS-32) trên `f12d9af`:** 41/41 kiểm tra Pass. Log và JSON từng request:
[`evidence/pa5-final/regression/`](evidence/pa5-final/regression/). Ca PA4 chỉ có test tự động (TC-P04-07, TC-P05-06,
TC-P05-10) giữ trạng thái như PA4. Ba ca giao diện TC-P07-04 (UI hết ghế), TC-P07-08 (backend dừng) và TC-P07-09 (chu
kỳ làm mới) không chạy lại trên bản nộp. Hai ca đầu đã Pass trên `1b72532` (`evidence/pa5-regression-main/`).

**Runner:** mỗi nhóm runner có `stack.txt` ghi commit và giờ chạy. Một lần chạy hỏng của runner A03 không tính: runner
dùng ghế của fixture cho xe mới, nhận `SEAT_NOT_IN_LAYOUT`. Đây là lỗi của runner; đã sửa (lấy ghế của xe mới) và chạy
lại ngay.

## 4. Katalon (CTMS-33/34)

Project: [`tests/katalon/CTMS-Katalon/`](../../tests/katalon/CTMS-Katalon/). Suite `TS_PA5_P04_P07_S03` giữ nguyên 8
kịch bản: P04 ×3, P07 ×2, S03 ×3. Hướng dẫn môi trường, chuẩn bị dữ liệu (`setup/s03_setup.py`) và cách chạy:
[`README.md`](../../tests/katalon/CTMS-Katalon/README.md).

Lượt chạy trên bản nộp `f12d9af`, ngày 21/12/2026, stack `team11-qa-katalon`:

| Lượt | Giờ (VN) | Kết quả | Ghi chú |
|---|---|---|---|
| 1 | 14:12:51 | 0/8 Passed | Script cũ, không phải lỗi app. #79/#80 đổi ô điểm đi/đến thành combobox `<input>`, script vẫn gọi `selectOptionByLabel`. #78 bỏ ô nhập Trip thủ công `#s03-trip`. Kiểm tay cùng lúc thấy UI đúng. Đã sửa `JourneyUi.groovy` và `StaffUi.groovy`, không sửa app |
| 2 (lượt cuối) | 14:18:40 | **8/8 Passed** (2 phút 15,7 giây) | Dữ liệu S03 sinh mới. Report do Katalon xuất (CSV, JUnit, HTML) đã che tên máy, IP và đường dẫn |

Minh chứng: [`evidence/pa5-final/katalon/`](evidence/pa5-final/katalon/) gồm
[`run2-report_20261221_141835.html`](evidence/pa5-final/katalon/run2-report_20261221_141835.html),
[`run2-JUnit_Report_20261221_141835.xml`](evidence/pa5-final/katalon/run2-JUnit_Report_20261221_141835.xml),
[`run2-TS_PA5_P04_P07_S03_20261221_141835.csv`](evidence/pa5-final/katalon/run2-TS_PA5_P04_P07_S03_20261221_141835.csv),
ảnh [`run2-katalon-8-passed.jpg`](evidence/pa5-final/katalon/run2-katalon-8-passed.jpg); CSV, JUnit và ảnh lỗi của
lượt 1. Bảng từng kịch bản (tên, mã TC5, bước, kết quả) ở cuối mục 2. Các lượt trước bản nộp (01/12, 16/12, 19/12)
đều Passed: `evidence/pa5-ctms33/`, `pa5-ctms33-main/`, `pa5-katalon-8/`.

## 5. Đối chiếu checklist Issue #81

| Yêu cầu | Kết quả |
|---|---|
| Mỗi UC đã hiện thực ≥ 3 ca, có mã, điều kiện/dữ liệu, bước, Expected | 21 mục, 72 ca; mục 2 của `pa5-test-cases.md`, sheet Test cases |
| Chạy toàn bộ, đủ Actual/Status/Tester/Tested Date | 68 ca chạy trên `f12d9af` ngày 21/12/2026; 4 ca Blocked ghi lý do, không có Tester/Date |
| Mỗi ca Failed dẫn tới mã lỗi | 0 ca Failed. 4 lỗi Low (B5-01…B5-04) gắn vào ca Pass đã phát hiện ra chúng |
| Trang tổng kết, đối chiếu số liệu | Mục 2. Cùng nguồn `pa5_final_data.py`; script kiểm 72 ID khớp giữa thiết kế, kết quả và tên ca, và mọi link minh chứng tồn tại |
| Ca bị chặn hoặc chạy một phần để duyệt | Mục 2 "Ca cần duyệt", `pa5-test-cases.md` mục 5, sheet Approval |
| Katalon chạy lại trên bản chốt, có hướng dẫn và report xuất | Mục 4 |
| TC5-P09-01 VNPay Sandbox | Chưa có minh chứng đủ luồng; giữ Pass (API), chờ Huy |
| C01 | Tính độc lập, 3 ca |
| Cùng mã ca, mã lỗi | `TC5-<UC>-<số>`, `KAT-…`, `B5-…` dùng chung ở md, xlsx, README Katalon |
| Link minh chứng mở được | Link tương đối trong repo; `build_pa5_docs.py` dừng nếu thiếu file |
| Commit bản nộp | `main` `f12d9af` |

## 6. Rủi ro và việc còn lại

1. **4 ca Blocked (P11-01/02, P12-01/03) và P11-03 một phần:** cần provider Gemini thật. Hoàng chạy trên máy có key
   theo [`p11-p12-gemini-runbook.md`](evidence/pa5-final/p11-p12-gemini-runbook.md) và trả minh chứng đã che key. Nếu
   nộp trước khi có, giữ Blocked.
2. **TC5-P09-01:** chờ minh chứng VNPay Sandbox của Huy. Chưa có thì giữ Pass (API).
3. **Pass (test tự động) và Pass (API):** 6 ca chờ Trung Hiếu duyệt theo bảng "Ca cần duyệt".
4. **Bốn lỗi Low B5-01…B5-04:** chưa mở ticket Jira vì không có ca Fail. Owner A02 (Phương) và A04 (Trung Hiếu) quyết
   có sửa trước khi nộp không. Nếu sửa thì chạy lại TC5-A02-01/02, TC5-A04-01.
5. Nếu `main` đổi mã ứng dụng sau `f12d9af` trước khi nộp, cần chạy lại runner và Katalon trên commit mới.
