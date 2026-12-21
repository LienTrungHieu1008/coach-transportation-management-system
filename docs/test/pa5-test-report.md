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
| Môi trường | Windows 11, Docker Compose `compose.yaml` (nginx web, backend Spring Boot, PostgreSQL 16, Flyway). Bốn project dùng một lần: `team11-qa-final` (8092, runner API), `team11-qa-local` (8091, kiểm tay), `team11-qa-katalon` (8093, Katalon và kiểm tay), `team11-qa-close` (8094, lượt đóng ca: mốc giờ chính xác, provider AI giả, phiên và hold hết hạn trên UI), `team11-qa-ai` (8095, Gemini thật cho P11/P12; key lấy từ file env cục bộ ngoài repo), `team11-qa-vnp` (8096, VNPay Sandbox thật cho P09-01; TMN/secret lấy từ file env của nhóm) |
| Dữ liệu | `identity_accounts.sql`, `trip_demo_runtime.sql`, `booking_availability_runtime.sql`, `pa5_trip_demo.sql`; D = ngày mai giờ VN lúc seed = 22/12/2026. Tài khoản thử sinh mỗi lượt, mật khẩu không commit |
| VNPay | Lượt runner: mã TMN và secret **chỉ dùng cho QA**, IPN và return giả lập bằng chữ ký HMAC như `PaymentWorkflowIT`. Lượt P09-01 (`team11-qa-vnp`): merchant VNPay Sandbox của nhóm, thẻ test NCB; IPN là nguyên query do VNPay ký, QA chuyển tiếp vì tunnel IPN của nhóm không chạy trên máy QA |
| Công cụ | Runner Python gọi API thật; Chrome 159 cho bước UI; Katalon Studio 11.7.0 |
| Tester | Đinh Đức Hiếu |

Tiền điều kiện khó tạo bằng luồng thật được đặt trong DB của stack thử, gồm: lùi giờ chuyến, vé CheckedIn trước S03,
giá 100.005, Hold hết hạn, tạm đổi tên bảng `ticket`. Mỗi lần như vậy đều ghi ở Actual hoặc log của ca. Không đụng DB dev.

## 2. Trang tổng kết

<!-- PA5-FINAL-SUMMARY:BEGIN -->

Bản nộp `main` `f12d9af`, chạy lại toàn bộ ngày 21/12/2026, tester Đinh Đức Hiếu.

| Chỉ số | Giá trị |
|---|---|
| Số use-case đã kiểm thử | **21** (20 UC + UC-C01 tính độc lập) |
| Số ca kiểm thử | **72** |
| Passed | **72** |
| Failed | **0** |
| Blocked (chưa chạy được, cần duyệt) | **0** |

- Lỗi mới: 4 (đều Low, Open), không gắn ca Fail nào.
- Katalon: 8/8 Passed (21/12/2026 14:18:40, 2 phút 15,7 giây).

Số liệu sinh từ cùng nguồn với bảng mục 4 của `pa5-test-cases.md` và hai file Excel; đối chiếu: tổng từng cột của bảng dưới bằng số đếm Status của 72 dòng.

| Mục | Tên | Owner | Tổng ca | Passed | Failed | Blocked |
|---|---|---|---|---|---|---|
| UC-P01 | Register Account — Đăng ký tài khoản Passenger | Trung Hiếu | 3 | 3 | 0 | 0 |
| UC-P02 | Log In — Đăng nhập, khôi phục và hết hạn phiên | Trung Hiếu | 4 | 4 | 0 | 0 |
| UC-P03 | Log Out — Đăng xuất, vô hiệu phiên và CSRF | Trung Hiếu | 3 | 3 | 0 | 0 |
| UC-P04 | Search Trips — Tìm chuyến theo Stop lên/xuống và ngày | Phương | 4 | 4 | 0 | 0 |
| UC-P05 | View Trip Details — Xem chi tiết chuyến, giá chặng, điều kiện đặt | Phương | 4 | 4 | 0 | 0 |
| UC-P06 | View Electronic Ticket and Booking History — Lịch sử Booking và vé điện tử | Huy | 3 | 3 | 0 | 0 |
| UC-P07 | View Seat Availability — Tình trạng ghế theo Segment | Huy | 3 | 3 | 0 | 0 |
| UC-P08 | Create Temporary Booking — Giữ chỗ 10 phút, tạo Booking Pending | Huy | 4 | 4 | 0 | 0 |
| UC-P09 | Make Test Payment — Thanh toán VNPay Sandbox, IPN, phát vé | Huy | 3 | 3 | 0 | 0 |
| UC-P10 | Cancel Booking — Hủy Booking và yêu cầu hoàn tiền | Huy | 3 | 3 | 0 | 0 |
| UC-P11 | Get AI Trip Recommendations — Gợi ý chuyến bằng AI (Gemini) | Hoàng | 3 | 3 | 0 | 0 |
| UC-P12 | Ask AI Customer Support — Hỏi đáp hỗ trợ khách hàng bằng AI | Hoàng | 4 | 4 | 0 | 0 |
| UC-S01 | View Upcoming Departures — Chuyến sắp khởi hành và số vé | Phương | 3 | 3 | 0 | 0 |
| UC-S02 | Look Up Booking — Staff tra cứu Booking/vé | Đức Hiếu | 4 | 4 | 0 | 0 |
| UC-S03 | Check In Passenger — Staff check-in từng vé | Đức Hiếu | 5 | 5 | 0 | 0 |
| UC-C01 | Validate Ticket for Check-in — Kiểm tra điều kiện check-in (S03 include) | Đức Hiếu | 3 | 3 | 0 | 0 |
| UC-S04 | Update Trip Status — Khởi hành, hoàn thành, hủy chuyến | Trung Hiếu | 3 | 3 | 0 | 0 |
| UC-A01 | Manage Vehicles and Seat Layout — Quản lý xe và sơ đồ ghế | Phương | 3 | 3 | 0 | 0 |
| UC-A02 | Manage Routes and Stops — Quản lý tuyến và điểm dừng | Phương | 4 | 4 | 0 | 0 |
| UC-A03 | Manage Schedules and Trip Instances — Lịch chạy và sinh chuyến | Phương | 3 | 3 | 0 | 0 |
| UC-A04 | Review Bookings and Operations Overview — Tổng quan Booking (chỉ đọc) | Trung Hiếu | 3 | 3 | 0 | 0 |
| **Tổng** | 21 mục | | **72** | **72** | **0** | **0** |

### Ca cần duyệt

| ID | Status | Phần chưa xác minh | Lý do | Người xử lý tiếp |
|---|---|---|---|---|
| TC5-P09-01 | Pass | VNPay tự gọi IPN server-to-server: IPN URL của merchant trỏ tunnel ngrok của nhóm, tunnel không chạy trên máy QA nên QA chuyển tiếp nguyên query do VNPay ký (không ký lại, không sửa) | Thanh toán, chữ ký, mã giao dịch là thật từ VNPay Sandbox; querydr Sandbox trả 99 nên không đối soát tự động được | Trung Hiếu duyệt; Huy bật tunnel nếu cần xem VNPay tự gọi IPN |
| TC5-P12-03 | Pass | Nhánh "FAQ lỗi": FAQ là bộ cố định trong mã (StaticApprovedFaqRepository) nên không làm lỗi được trên runtime; nhánh này có unit test CustomerSupportServiceTest.a7… | Phần câu hỏi ngoài FAQ đã chạy với Gemini thật | Trung Hiếu duyệt |

### Lỗi (Bug report)

| Bug ID | Tiêu đề | Bước tái hiện | Actual | Expected | UC | Mức | Trạng thái | Ca | Minh chứng |
|---|---|---|---|---|---|---|---|---|---|
| B5-01 | Form tạo Stop/Route không reset sau khi lưu | 1. Admin mở Quản lý tuyến (#admin-routes). 2. Tạo Stop mới, bấm Lưu. 3. Tạo Route với 2 Stop, bấm Lưu. | Sau khi lưu thành công, các ô vẫn giữ giá trị vừa nhập; form Stop vẫn ở chế độ "Tạo" với dữ liệu cũ | Form trống (hoặc chuyển sang xem bản ghi vừa tạo) để tránh tạo trùng | UC-A02 | Low | Open | TC5-A02-01 | [a02-01-route-created-form-not-reset.jpg](evidence/pa5-final/ui/a02-01-route-created-form-not-reset.jpg) |
| B5-02 | Trùng mã tuyến báo tiếng Anh, ở đầu trang | 1. Admin tạo Route mã X. 2. Tạo tiếp Route khác cùng mã X, bấm Lưu. | Hiện "Route code already exists." (tiếng Anh, từ backend) ở đầu trang, ngoài tầm nhìn nút Lưu | Thông báo tiếng Việt cạnh ô Mã tuyến, ví dụ "Mã tuyến đã tồn tại." | UC-A02 | Low | Open | TC5-A02-02 | [a02-dup-route-english-message.jpg](evidence/pa5-final/ui/a02-dup-route-english-message.jpg) |
| B5-03 | Lý do hoàn tiền hiện mã enum chưa dịch | 1. Passenger hủy Booking đã thanh toán (P10). 2. Admin mở #admin-bookings, chọn Booking đó, xem mục Hoàn tiền. | Lý do hiện `PASSENGER_CANCELLATION` | Nhãn tiếng Việt, ví dụ "Hành khách hủy" | UC-A04 | Low | Open | TC5-A04-01 | [a04-01-db-check.txt](evidence/pa5-final/ui/a04-01-db-check.txt) |
| B5-04 | Chi tiết Booking liệt kê ghế ngược thứ tự | 1. Đặt Booking 2 ghế L15, L16 (hành khách 105, 106). 2. Mở chi tiết ở #admin-bookings hoặc màn hủy P10. | Ghế L16 (hành khách 106) đứng trước L15 (hành khách 105) | Theo thứ tự ghế hoặc thứ tự hành khách đã nhập | UC-A04, UC-P10 | Low | Open | TC5-A04-01 | [a04-01-db-check.txt](evidence/pa5-final/ui/a04-01-db-check.txt) |

Ghi nhận không mở bug:

- P09 (VNPay Sandbox thật, 21/12 tối): API querydr của Sandbox trả 99 "Unexpected error" cho mọi giao dịch, kể cả giao dịch đã thành công, nên job đối soát không xác nhận được thanh toán khi IPN không tới. 2 lượt thử đầu đã trừ tiền test nhưng Booking vẫn Pending vì tunnel IPN của nhóm tắt. Chưa xác định lỗi ở ứng dụng hay ở merchant nên chưa mở bug; Huy kiểm tra quyền querydr của merchant. Khi demo phải bật tunnel IPN trước.
- P11 (Gemini thật, 21/12 tối): 2 lần gửi đầu tiên trên giao diện nhận "Trợ lý AI tạm thời không khả dụng" (503 AI_SERVICE_UNAVAILABLE). Log backend ghi Gemini trả upstream 503 UNAVAILABLE (provider quá tải tạm thời); bấm "Thử lại" thì có kết quả. Ứng dụng xử lý đúng UC-P11 A3 nên không mở bug; khi demo nên chuẩn bị nói trước tình huống này.
- P06-03: khi DB dừng, thông báo lỗi hiện sau khoảng 60 giây (backend chờ kết nối DB, nginx trả 504). Đây là kịch bản làm hỏng hạ tầng có chủ đích; UI vẫn đúng: thông báo lỗi khác trạng thái rỗng.
- S01 / bộ chọn chuyến: lượt QA trước có lúc phải bấm "Áp dụng bộ lọc" hai lần. Lượt 5 (tay và Katalon) không tái hiện.

### Kết quả Katalon lượt cuối

Suite `TS_PA5_P04_P07_S03`, bắt đầu 21/12/2026 14:18:40 (giờ VN), 2 phút 15,7 giây, Katalon Studio 11.7.0, Chrome 159.0.8154.108, Windows 11; stack Compose team11-qa-katalon (cổng 8093), app `f12d9af`: **8/8 Passed**.

| Kịch bản | Ca TC5 | Bước | Kiểm tra | Kết quả lượt cuối |
|---|---|---|---|---|
| KAT-P04-01 | TC5-P04-01 (PA4 TC-P04-01/02) | 1. Mở trang chủ 2. Chọn Điểm xuất phát "Demo Stop A", Điểm trả "Demo Stop C" 3. Đặt ngày D 4. Bấm "Tìm chuyến" | "2 chuyến phù hợp"; chuyến 09:00 và 22:30, mỗi chuyến 250.000đ | Passed (12,6 s) |
| KAT-P04-02 | TC5-P04-03 (PA4 TC-P04-05) | 1. Mở trang chủ 2. Chọn Điểm xuất phát và Điểm trả cùng là "Demo Stop A" 3. Bấm "Tìm chuyến" | Form báo "Điểm đón và điểm trả phải khác nhau.", không sang trang kết quả | Passed (9,6 s) |
| KAT-P04-03 | TC5-P04-03 (PA4 TC-P04-05) | 1. Mở trang chủ 2. Chọn "Demo Stop C" → "Demo Stop A", ngày D 3. Bấm "Tìm chuyến" | "Đoạn đường chưa hợp lệ", nút "Sửa tiêu chí tìm kiếm", không hiện số chuyến | Passed (9,4 s) |
| KAT-P07-01 | TC5-P07-01 (PA4 TC-P07-01) | 1. Tìm Demo Stop A → Demo Stop B ngày D 2. Bấm "Xem chi tiết" chuyến 09:00 3. Bấm "Xem tình trạng ghế" | 6 ghế; A1, B2, C1, C2 còn trống; A2, B1 không khả dụng; "4 ghế còn trống" | Passed (12,6 s) |
| KAT-P07-02 | TC5-P07-01 (PA4 TC-P07-02) | 1. Tìm Demo Stop B → Demo Stop C ngày D 2. Mở chi tiết chuyến lên 11:00 3. Bấm "Xem tình trạng ghế" | A2 còn trống (hold A–B không giao B–C), B1 không khả dụng (hold A–C) | Passed (11,9 s) |
| KAT-S03-01 | TC5-S03-01, TC5-C01-01 | 1. Staff đăng nhập 2. Mở Soát vé → Check-in, lọc ngày D, "Chọn chuyến" T504 3. Nhập mã vé hợp lệ, bấm "Kiểm tra vé" 4. Bấm "Xác nhận check-in" | Thẻ xem lại đúng hành khách, ghế, Điểm lên; sau xác nhận hiện "Đã check-in" | Passed (26,7 s) |
| KAT-S03-02 | TC5-S03-02, TC5-C01-02 | 1. Staff chọn chuyến T504 2. Nhập mã vé đã check-in viết thường 3. Bấm "Kiểm tra vé" | "Vé đã được check-in", có giờ check-in, không có nút xác nhận | Passed (25,7 s) |
| KAT-S03-03 | TC5-S03-02, TC5-C01-02 | 1. Staff chọn chuyến T504 2. Nhập mã vé đã hủy, bấm "Kiểm tra vé" 3. Nhập mã không tồn tại, bấm "Kiểm tra vé" | "Vé đã bị hủy"; "Không tìm thấy vé"; không có nút xác nhận | Passed (26,7 s) |

<!-- PA5-FINAL-SUMMARY:END -->

## 3. Chạy lại (retest) kèm minh chứng

Lượt 5 chạy lại toàn bộ trên `f12d9af`; lượt đóng ca cùng ngày (stack `team11-qa-close`, cùng mã ứng dụng) chạy runtime
các phần trước đó chỉ có test tự động hoặc chưa kiểm giao diện. Các ca từng mở ở bảng 70 ca của #68 đã được xử lý như sau:

| Ca | Trạng thái ở #68 (19/12) | Lượt 5 (21/12, `f12d9af`) | Minh chứng |
|---|---|---|---|
| TC5-P06-03 | Pass (một phần): thiếu lỗi đọc dữ liệu, UI | **Pass**: UI rỗng khác UI lỗi; dừng DB → thông báo lỗi + Tải lại; bật lại → hồi phục | [`p06-03-empty-history.jpg`](evidence/pa5-final/ui/p06-03-empty-history.jpg), [`p06-03-read-error.jpg`](evidence/pa5-final/ui/p06-03-read-error.jpg) |
| TC5-A03-02 | Pass (một phần): thiếu xe trùng khung giờ | **Pass**: 409 `VEHICLE_TIME_CONFLICT`, không tạo một phần | [`a03/`](evidence/pa5-final/a03/) |
| TC5-A03-03 | Pass (một phần): thiếu đổi xe/Route/giá, Confirmed, song song | **Pass**: Confirmed chặn mọi thay đổi; Trip trống đổi được; song song đúng một bên thắng | [`a03/`](evidence/pa5-final/a03/) |
| TC5-S01-01 | Pass (một phần): thiếu nguồn vé không đọc được | **Pass**: 503 `TRIP_DATA_UNAVAILABLE`, không trả 0; UI số vé khớp DB, chuyển đúng Trip sang S03 | [`s01-unavailable/`](evidence/pa5-final/s01-unavailable/), [`s01-01-db-check.txt`](evidence/pa5-final/ui/s01-01-db-check.txt) |
| TC5-P10-02 | Pass (một phần): thiếu đúng mốc 12:00:00 | **Pass**: còn 12:00:00.500 → được hủy, hoàn 58.500; còn 11:59:59.500 → 409 `CANCELLATION_NOT_ALLOWED`, Booking vẫn Confirmed | [`closeout/`](evidence/pa5-final/closeout/) |
| TC5-S03-02 | Pass (một phần): 2 nhánh không tạo được | **Pass**: Booking Pending → 409 `BOOKING_NOT_CONFIRMED`; Trip Cancelled, vé Valid → 409 `TRIP_NOT_ACTIVE`; vé không đổi, 0 audit | [`closeout/`](evidence/pa5-final/closeout/), [`s02s03/`](evidence/pa5-final/s02s03/), [`katalon/`](evidence/pa5-final/katalon/) |
| TC5-P11-03 | Pass (một phần) | **Pass**: provider giả trả lời sau 15 giây → 503 `AI_TIMEOUT` sau 10,0 giây; payload gửi provider không có PII; câu có PII → 422, không gọi provider | [`closeout/`](evidence/pa5-final/closeout/), [`round2/`](evidence/pa5-final/round2/) |
| TC5-P11-01/02, TC5-P12-01/03 | Blocked | **Pass** với Gemini thật (lượt AI, `team11-qa-ai`): P11-01 đúng 5 chuyến thật, chuyến đã hủy bị loại; P11-02 hỏi lại / từ chối đặt giúp / báo không có chuyến, không tạo Booking; P12-01 4 câu trả lời đúng FAQ có nguồn; P12-03 không bịa chính sách, đưa kênh liên hệ. P12-03 nhánh "FAQ lỗi" chỉ có unit test (mục duyệt) | [`ai/`](evidence/pa5-final/ai/), [`p11-p12-ui-chat-transcript.txt`](evidence/pa5-final/ui/p11-p12-ui-chat-transcript.txt) |
| 23 ca Pass (API) | Pass (API) | 16 ca thành **Pass** sau khi kiểm UI trên bản nộp: P01-01, P02-01, P03-01, P04-01/02/03, P05-01/02, P06-01, P07-01, P08-01, P10-01, S04-01, A01-01, A02-01, A03-01 (P04-03 qua Katalon). P05-03, P05-04, P12-04 là ca mức API, đạt đủ Expected nên thành **Pass**. Lượt đóng ca: P04-04 **Pass** (giờ đóng bán −999 ms còn Trip, +20 ms không còn); P02-04 **Pass** (UI rảnh 29:55 vẫn dùng được, 30:01 báo hết phiên); P07-03 **Pass** (UI giữ ghế thật, t0+9:59 còn khóa, t0+10:00 trống) | [`ui/`](evidence/pa5-final/ui/), [`regression/`](evidence/pa5-final/regression/), [`closeout/`](evidence/pa5-final/closeout/) |
| TC5-P09-01 | Pass (API) | **Pass** với VNPay Sandbox thật (`team11-qa-vnp`): thanh toán thẻ test NCB 450.000đ, VNPay trả 00, mã GD 15776293; nguyên query VNPay ký vào IPN → 00, gửi lặp → 02, sửa số tiền → 97; Booking Confirmed, đúng 2 vé Valid, UI "Đã xác nhận". Còn trong mục duyệt: VNPay chưa tự gọi IPN vì tunnel của nhóm tắt | [`vnpay/`](evidence/pa5-final/vnpay/), [`round2/`](evidence/pa5-final/round2/) |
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
| Chạy toàn bộ, đủ Actual/Status/Tester/Tested Date | 72/72 dòng đủ 4 cột, 72 Pass |
| Mỗi ca Failed dẫn tới mã lỗi | 0 ca Failed. 4 lỗi Low (B5-01…B5-04) gắn vào ca Pass đã phát hiện ra chúng |
| Trang tổng kết, đối chiếu số liệu | Mục 2. Cùng nguồn `pa5_final_data.py`; script kiểm 72 ID khớp giữa thiết kế, kết quả và tên ca, và mọi link minh chứng tồn tại |
| Ca bị chặn hoặc chạy một phần để duyệt | Mục 2 "Ca cần duyệt", `pa5-test-cases.md` mục 5, sheet Approval |
| Katalon chạy lại trên bản chốt, có hướng dẫn và report xuất | Mục 4 |
| TC5-P09-01 VNPay Sandbox | Pass với thanh toán Sandbox thật; IPN là payload VNPay ký do QA chuyển tiếp; phạm vi ghi ở "Ca cần duyệt" |
| C01 | Tính độc lập, 3 ca |
| Cùng mã ca, mã lỗi | `TC5-<UC>-<số>`, `KAT-…`, `B5-…` dùng chung ở md, xlsx, README Katalon |
| Link minh chứng mở được | Link tương đối trong repo; `build_pa5_docs.py` dừng nếu thiếu file |
| Commit bản nộp | `main` `f12d9af` |

## 6. Rủi ro và việc còn lại

1. **P11/P12 phụ thuộc Gemini thật:** lượt AI có 2 lần Gemini trả 503 UNAVAILABLE (quá tải tạm thời), ứng dụng hiện
   "Trợ lý AI tạm thời không khả dụng" và bấm "Thử lại" là có kết quả. Khi demo nên chuẩn bị tình huống này. Key Gemini
   dùng cho lượt này nằm trong file env cục bộ của nhóm; nên đổi key sau khi nộp nếu key đã được chia sẻ qua kênh khác.
2. **TC5-P09-01 và querydr:** đã thanh toán thật trên VNPay Sandbox; VNPay chưa tự gọi IPN vào stack QA vì tunnel
   ngrok của nhóm tắt, QA chuyển tiếp nguyên payload VNPay ký. API querydr của Sandbox trả 99 cho mọi giao dịch nên khi
   IPN không tới, Booking đã trừ tiền test vẫn Pending (2 lượt thử đầu). Huy kiểm tra quyền querydr của merchant; khi
   demo phải bật tunnel IPN trước. Nếu Trung Hiếu không chấp nhận IPN chuyển tiếp, đổi P09-01 thành Blocked.
3. **Định dạng nộp:** PA5 yêu cầu thư mục `PA5-Group[ID]` nén thành `PA5-Group[ID].zip`. Bản ZIP của nhánh này là gói
   kiểm thử để Trung Hiếu ghép vào bài nộp chung, không phải file nộp cuối.
4. **Bốn lỗi Low B5-01…B5-04:** chưa mở ticket Jira vì không có ca Fail. Owner A02 (Phương) và A04 (Trung Hiếu) quyết
   có sửa trước khi nộp không. Nếu sửa thì chạy lại TC5-A02-01/02, TC5-A04-01.
5. Nếu `main` đổi mã ứng dụng sau `f12d9af` trước khi nộp, cần chạy lại runner và Katalon trên commit mới.
