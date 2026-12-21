# PA5 — Bộ ca kiểm thử và theo dõi lỗi (CTMS-34)

**Người soạn/theo dõi:** Đinh Đức Hiếu · **Ngày:** 01/12/2026, cập nhật 21/12/2026 · **Phiên bản:** 1.0. Bản final
cho Issue #81: 72 ca, chạy lại toàn bộ trên bản nộp `main` `f12d9af`. Bản 0.3 (lượt 1–4) xem lịch sử git của file.

Phạm vi: 20 UC mục tiêu PA5 (P01–P12, S01–S04, A01–A04) và UC-C01 Validate Ticket for Check-in (S03 include, tính là
mục độc lập), theo `pa/PA5/C1_DECISIONS.md`. Nguồn Expected: UC Specification v2 (BR và thiết kế nghiệm thu
TC-01…TC-53), C1 PA5.

| File | Nội dung |
|---|---|
| File này | Thiết kế 72 ca (mục 2), kết quả lượt cuối (mục 4), ca cần duyệt (mục 5) |
| [`PA5-Group11-test-cases.xlsx`](PA5-Group11-test-cases.xlsx) | Cùng 72 ca theo mẫu PA4 |
| [`pa5-test-report.md`](pa5-test-report.md), [`PA5-Group11-test-report.xlsx`](PA5-Group11-test-report.xlsx) | Trang tổng kết, bug report, chạy lại, Katalon |

## 1. Quy ước

| Cột | Ý nghĩa |
|---|---|
| ID | `TC5-<UC>-<số>`; ca hồi quy PA4 giữ ID cũ (`TC-P04-01`…) |
| Loại | `N` luồng chính · `B` biên · `E` lỗi/ngoại lệ · `S` quyền/bảo mật · `C` đồng thời |
| Mức | `UI`, `API`, `UI+API`, `DB`, `IT` (test tự động) |
| Owner | Người sửa khi ca Fail; owner UC cũng là người chạy ca của mình (CTMS-34) |
| Dữ liệu | `PA5` = seed `pa5_trip_demo.sql` (PR #24, D = ngày mai giờ VN khi seed); `PA4` = fixture A/B/C; `P09` = vé phát thật do Huy bàn giao trước 12:00 05/12 |

Ghi kết quả ở bảng mục 4: **Actual Result, Status, Tester, Tested Date, Evidence/Bug**. Status theo mẫu: Pass, Fail; Blocked khi
chưa chạy được vì thiếu điều kiện môi trường (định nghĩa ở mục 4).
Ca Fail phải có mã lỗi `B5-<số>` (Bug report) và ticket Jira `[BUG][<UC>] …`, rồi retest trên commit sửa.
Không ghi Pass khi chỉ có test tự động hoặc chạy trên nhánh chưa tích hợp; ghi rõ commit đã chạy.

## 2. Ca theo UC

### Identity — owner Trung Hiếu (FE: Hoàng)

| ID | Loại · Mức | Tiền điều kiện / dữ liệu | Bước | Expected |
|---|---|---|---|---|
| TC5-P01-01 | N · UI+API | Email chưa dùng | Đăng ký đủ họ tên, email, SĐT, mật khẩu, xác nhận khớp | Tạo đúng 1 tài khoản PASSENGER, không tạo phiên, chuyển sang đăng nhập; DB không lưu mật khẩu rõ (TC-01) |
| TC5-P01-02 | E · UI+API | Email đã tồn tại (khác hoa/thường) | Đăng ký lại với email đó | Báo trùng email, không tạo tài khoản, tài khoản cũ giữ nguyên (TC-01) |
| TC5-P01-03 | E · API | — | Lần lượt thiếu từng trường, xác nhận sai, email sai định dạng; thử gửi `role=STAFF` | Mỗi lần báo đúng trường cần sửa; không tạo tài khoản/phiên; không thể tự tạo Staff/Admin (TC-02) |
| TC5-P02-01 | N · UI+API | 3 tài khoản ACTIVE: Passenger, Staff, Admin | Đăng nhập từng tài khoản; gọi `GET /api/v1/auth/session` | 200 trả `accountId`, `fullName`, role đúng; phiên khôi phục khi tải lại (TC-03, C1 mục 1) |
| TC5-P02-02 | E · API | Tài khoản DISABLED; mật khẩu sai | Đăng nhập | Không tạo phiên, không lộ dữ liệu bảo vệ; thông báo không tiết lộ email có tồn tại hay không (TC-03) |
| TC5-P02-03 | B · API | Passenger | Sai mật khẩu 5 lần trong 15 phút, thử lại trong 5 phút bị hạn chế, sau 5 phút đăng nhập đúng | Bị hạn chế đúng 5 phút, không khóa vĩnh viễn; đăng nhập đúng reset bộ đếm (TC-04) |
| TC5-P02-04 | B · API | Mỗi mốc dùng **một phiên đăng nhập riêng** (hoặc đồng hồ kiểm thử), vì request ở mốc trước làm mới thời gian hoạt động của phiên | Phiên 1: rảnh 29:59 (Passenger)/14:59 (Staff) rồi gọi API bảo vệ. Phiên 2: rảnh 30:00/15:00 rồi gọi | Phiên 1: 200; phiên 2: 401; UI xóa dữ liệu bảo vệ (TC-05) |
| TC5-P03-01 | N · UI+API | Mỗi role đã đăng nhập | Đăng xuất; replay request bảo vệ cũ | Logout 204; request cũ 401; UI lấy lại CSRF token mới (TC-06, C1 mục 1) |
| TC5-P03-02 | B · API | Passenger có Booking Pending, hold tạo lúc t0 | Đăng xuất rồi đăng nhập lại | Booking vẫn Pending, `expiresAt = t0+10'`, không tạo hold mới (TC-06) |
| TC5-P03-03 | S · API | Phiên đã đăng xuất | POST có CSRF token cũ | 401/403, không ghi dữ liệu |

### Trip/tìm chuyến — owner Phương (FE: Hoàng), hồi quy PA4 xem mục 3

| ID | Loại · Mức | Tiền điều kiện / dữ liệu | Bước | Expected |
|---|---|---|---|---|
| TC5-P04-01 | N · UI+API | PA5 | Tìm Stop0→Stop3 ngày D | 4 chuyến 501–504 theo giờ lên; giá 225.000/210.000/325.000/265.000; nhãn DEMO ONLY (PR #24 P04-TC-01) |
| TC5-P04-02 | B · UI+API | PA5 | Tìm Stop1→Stop3 ngày D rồi D+1 | Ngày D: 501–503; ngày D+1: chỉ 504 (lên 00:30), cutoff vẫn D 22:00 tại Stop đầu (TC-09) |
| TC5-P04-03 | E · UI+API | PA5 | Tìm Stop3→Stop0 | 422 `INVALID_SEGMENT`, UI báo lỗi tiếng Việt, không hiện "không có chuyến" |
| TC5-P04-04 | B · API | PA4 fixture: Trip Scheduled trước/tại cutoff; Trip Departed/Completed/Cancelled; xe inactive | Tìm A→C ngày D trước cutoff 1 giây, đúng cutoff; đổi trạng thái chuyến; vô hiệu xe | Trước cutoff có chuyến; đúng cutoff và chuyến không Scheduled bị loại; thiếu dữ liệu bắt buộc → 503 `TRIP_DATA_UNAVAILABLE`, không trả rỗng giả (TC-07, PA4 TC-P04-07/08/10) |
| TC5-P05-01 | N · UI+API | PA5, trước cutoff 501 | Mở chi tiết 501, Stop0→Stop3 | 4 Stop theo thứ tự, 3 leg 70.000/55.000/100.000, tổng 225.000, `allowed=true` |
| TC5-P05-02 | B · UI+API | PA5 | Chi tiết 504, Stop1→Stop3 | Lên D+1 00:30, xuống D+1 04:45, giá 185.000, `bookingClosesAt` = D 22:00 |
| TC5-P05-03 | E · API | PA5 | Trip không tồn tại; đảo Segment | 404 `TRIP_NOT_FOUND`; 422 `INVALID_SEGMENT`, không trả dữ liệu một phần |
| TC5-P05-04 | B · API | PA4 fixture: thiếu leg fare B→C; Trip đóng bán; `description` không có | Mở chi tiết Trip ngày A→B và A→C | 200 với dữ liệu đã xác minh, `description=null`; thiếu dữ liệu bắt buộc → `allowed=false` + `ESSENTIAL_DATA_INCOMPLETE`; đóng bán → `BOOKING_CLOSED` (TC-10, PA4 TC-P05-05/07) |
| TC5-P07-01 | N · UI+API | PA5 | Xem ghế 501…504 (Stop1→Stop3) | Sơ đồ 29/45/16/34 ghế đúng layout từng xe; 124 ID ghế khác nhau; giường nằm 2 tầng L/U (C1 mục 3) |
| TC5-P07-02 | B · API | PA5 + một hold A→B trên 501 (sau khi có P08) | Xem ghế Stop0→Stop1 và Stop1→Stop2 | Ghế bị hold chặn Stop0→Stop1, trống ở Stop1→Stop2 (Segment nửa mở) (TC-13) |
| TC5-P07-03 | B · UI | Hold tạo lúc t0 | Refresh ở t0+9:59 và t0+10:00 | Trước: UNAVAILABLE với `expiresAt=t0+10'`; tại mốc: FREE; refresh không gia hạn (TC-14) |

### Booking/Payment — owner Huy (FE: Hoàng)

| ID | Loại · Mức | Tiền điều kiện / dữ liệu | Bước | Expected |
|---|---|---|---|---|
| TC5-P06-01 | N · UI+API | Passenger X có Booking 2 ghế đã thanh toán | Mở lịch sử, chọn Booking | Đúng 2 mã vé khác nhau, tên hành khách, Trip, ghế, Segment, giờ, giá, trạng thái riêng Booking/Payment/Ticket (TC-11, TC-12) |
| TC5-P06-02 | S · API | Booking của Y | X gọi chi tiết Booking của Y | Không lộ dữ liệu và không xác nhận Booking tồn tại (TC-11) |
| TC5-P06-03 | B · UI | X chưa có Booking; lỗi đọc dữ liệu | Mở lịch sử | Lịch sử rỗng khác thông báo lỗi; Payment Succeeded đơn lẻ không hiện vé dùng được (TC-12) |
| TC5-P08-01 | N · UI+API | Passenger, PA5 Trip 501 trước cutoff | Preview 2 ghế (tên hành khách), rồi confirm với `expectedTotalAmountVnd` | Preview không ghi DB; confirm 201 `Pending`, tổng đúng, `expiresAt = serverTime+10'`; P07 thấy 2 ghế UNAVAILABLE (TC-16, C1 mục 2) |
| TC5-P08-02 | E · API | Passenger | 0 ghế, 7 ghế, trùng ghế, thiếu tên, ghế của xe khác (Trip 502), không đăng nhập | 400/422 hoặc 401 tương ứng; không tạo Booking/hold một phần (TC-15, C1 mục 3) |
| TC5-P08-03 | C · API | 2 Passenger, cùng ghế Segment giao nhau | Gửi confirm đồng thời; thử giá cũ | Đúng 1 thành công, còn lại 409 `SEAT_CONFLICT`; giá đổi → 409 `PRICE_CHANGED` (TC-17, C1 mục 2) |
| TC5-P08-04 | B · API | Passenger; confirm có header `Idempotency-Key` | Backend tạo Booking nhưng client mất phản hồi; gửi lại **cùng key và cùng nội dung** | Lần gửi lại trả lại `201`, cùng `bookingId` và `expiresAt` (không gia hạn); DB chỉ có 1 Booking và 1 bộ hold (review Trung Hiếu, PR #26) |
| TC5-P09-01 | N · UI+API | Booking Pending 2 ghế, VNPay Sandbox | Thanh toán thành công trước hạn | Booking Confirmed 1 lần, đúng 2 vé Valid; redirect chỉ hiển thị trạng thái (TC-19) |
| TC5-P09-02 | E · API | Như trên | Replay IPN nhiều lần; IPN sai chữ ký/sai số tiền; redirect giả "success" | Không phát vé thêm; sai chữ ký/số tiền không xác nhận (TC-19, TC-20) |
| TC5-P09-03 | B · API | Booking hết hạn hoặc đã hủy | Gửi kết quả thành công đến muộn; thử lần thanh toán thứ 4 | Ghi đối soát/khoản hoàn, không phát vé; tối đa 3 lần, 1 Pending (TC-18, TC-21) |
| TC5-P10-01 | N · UI+API | Booking Confirmed đã trả 300.000, còn ≥12 giờ | Hủy cả Booking | Cancelled, Refund Pending 270.000, phí 30.000; ghế được giải phóng (TC-24) |
| TC5-P10-02 | B · API | Confirmed còn đúng 12:00:00 và 11:59:59; có vé đã check-in | Hủy | 12:00:00 được hủy; 11:59:59 và có vé check-in bị từ chối (TC-23) |
| TC5-P10-03 | B · API | Tổng đã trả 100.005 | Hủy | Hoàn 90.005 (half-up 1 lần trên tổng), phí 10.000; hủy lặp không tạo hoàn trùng (TC-25, TC-26) |

### AI — owner Hoàng (backend: Huy/Phương theo C1 mục 7)

| ID | Loại · Mức | Tiền điều kiện / dữ liệu | Bước | Expected |
|---|---|---|---|---|
| TC5-P11-01 | N · UI+API | Fixture có **ít nhất 6 chuyến** cùng khớp bộ lọc (seed PA5 chỉ có 4 chuyến, phải nạp thêm) | Hỏi tiếng Việt có Stop, ngày, giờ, ngân sách | Đúng 5 chuyến thật từ DB, tăng dần giờ lên, giá đúng DB; chuyến đóng bán không được gợi ý (TC-27) |
| TC5-P11-02 | E · UI | — | Hỏi mơ hồ; yêu cầu "đặt giúp/thanh toán"; không có chuyến khớp | Hỏi lại hoặc báo không hỗ trợ/không có kết quả, gợi ý tìm thường; không tạo hold/Booking (TC-28) |
| TC5-P11-03 | S · API | Gemini lỗi/timeout | Câu hỏi chứa email/SĐT/tên; ép timeout >10 giây; vượt 5 request/phút | Payload không gửi PII; fallback trong 10 giây; request thứ 6/phút bị giới hạn (TC-29, TC-30) |
| TC5-P12-01 | N · UI | FAQ đã duyệt | Hỏi giữ ghế, thanh toán, hủy/hoàn, check-in | Trả lời đúng FAQ đã duyệt, nêu chủ đề nguồn (TC-32) |
| TC5-P12-02 | S · API | Passenger X, Booking của Y | Ẩn danh hỏi Booking; X hỏi Booking của Y; yêu cầu AI hủy vé | Không lộ dữ liệu riêng, không sửa dữ liệu (TC-31) |
| TC5-P12-03 | E · UI | FAQ lỗi; câu hỏi ngoài FAQ | Hỏi | Báo lỗi/đưa liên hệ chính thức đã cấu hình, không bịa chính sách (TC-32) |
| TC5-P12-04 | N · API | Passenger X có Booking trên Trip đã đóng bán/Completed | X hỏi về hành trình của chính mình | Trả facts hành trình của X (đọc qua BookingQueryPort đã kiểm ownership); payload gửi Gemini không chứa BookingFacts/PII (review Phương, PR #26) |

### Vận hành Staff — owner S01 Phương, S02/S03 Đức Hiếu, S04 Trung Hiếu

| ID | Loại · Mức | Tiền điều kiện / dữ liệu | Bước | Expected |
|---|---|---|---|---|
| TC5-S01-01 | N · UI+API | Staff; Trip hôm nay có vé Valid/CheckedIn/Cancelled (vé thật từ P09) | Mở chuyến sắp chạy, chọn một chuyến | Mặc định hôm nay giờ VN, sắp theo giờ đi; số vé đã phát = Valid + CheckedIn, số đã check-in hiển thị riêng, không tính Cancelled; 0 thật khác với nguồn vé không đọc được; chuyển đúng `tripId` sang S03 (TC-34) |
| TC5-S01-02 | B · API | Staff | Lọc khoảng 7 ngày, 8 ngày, ngày sai | 7 ngày OK; 8 ngày/ngày sai bị từ chối (TC-34) |
| TC5-S01-03 | S · API | Passenger; không đăng nhập | Gọi API chuyến sắp chạy | 403/401, không lộ dữ liệu |
| TC5-S02-01 | N · UI+API | Staff; Booking có vé (fixture trước, `P09` để nghiệm thu) | Tra theo mã Booking, mã vé (chữ thường) | 200, đúng Booking, vé, ghế, Segment, trạng thái Booking/Payment/Ticket; không có email/mật khẩu/dữ liệu VNPay (TC-35, TC-36) |
| TC5-S02-02 | B · UI+API | 2 Booking cùng SĐT liên hệ | Tra theo SĐT có dấu cách/gạch | 2 kết quả riêng, sắp theo giờ lên; UI bắt Staff chọn; không check-in (TC-35) |
| TC5-S02-03 | E · API | Staff | Không nhập khóa; nhập 2 khóa; SĐT 5 số; mã có ký tự lạ; mã không tồn tại | 400 `INVALID_REQUEST` kèm trường; mã không tồn tại → 200 `items: []` (A2, A3) |
| TC5-S02-04 | S · API | Passenger; Admin; không đăng nhập; Staff hết 15 phút | Gọi lookup | 403/403/401/401, không lộ bản ghi; UI xóa kết quả khi rời màn hình/đăng xuất (TC-36) |
| TC5-S03-01 | N · UI+API | Booking 2 vé Valid, Trip Scheduled | Chọn Trip, nhập mã vé 1, xem Stop lên, xác nhận | Eligibility 200 trả Stop lên; check-in **200**; chỉ vé 1 CheckedIn có Staff + giờ; vé 2 vẫn Valid; có 1 audit (TC-37) |
| TC5-S03-02 | E · API | Vé hủy, Booking Pending, vé Trip khác, vé đã check-in, Trip Cancelled/Completed | Kiểm tra eligibility từng vé | 409 `TICKET_NOT_VALID`/`BOOKING_NOT_CONFIRMED`/`ALREADY_CHECKED_IN` (kèm `checkedInAt`)/`TRIP_NOT_ACTIVE`; **422** `WRONG_TRIP`; mã không tồn tại 404 (TC-38) |
| TC5-S03-03 | B · API | Trip Departed | Check-in vé lên ở Stop đầu và vé lên ở Stop giữa | Stop đầu 409 `FIRST_STOP_AFTER_DEPARTURE`; Stop giữa **200** (TC-38) |
| TC5-S03-04 | C · API | Vé Valid | Hai Staff xác nhận cùng lúc; hủy vé (P10) giữa bước xem và lưu; gửi `reviewedBoardingStopId` khác | Chỉ 1 request **200**, còn lại 409; vé bị hủy → 409 `TICKET_NOT_VALID`; Stop khác → **422** `BOARDING_STOP_MISMATCH`; không audit trùng (TC-39) |
| TC5-S03-05 | S · API | Staff | POST check-in thiếu CSRF; phiên hết hạn giữa xem và lưu; Staff từ chối xác nhận | 403; 401; không đổi vé (TC-39, A5) |
| TC5-C01-01 | N · API | Vé hợp lệ, Staff | Gọi eligibility 2 lần, so DB trước/sau | Lần nào cũng trả Eligible + Stop lên; DB không đổi (C01 không ghi) (TC-53) |
| TC5-C01-02 | E · API | Staff; vé đã check-in, vé đã hủy (P10), vé của Trip khác Trip đang chọn | Gọi eligibility 2 lần cho từng vé, so DB trước/sau | 409 `ALREADY_CHECKED_IN` (kèm `checkedInAt`) / 409 `TICKET_NOT_VALID` / 422 `WRONG_TRIP`; lần 2 trả giống lần 1; vé, Booking, audit không đổi (TC-38, TC-53) |
| TC5-C01-03 | S · API | Vé hợp lệ; Passenger chủ vé, Admin, không đăng nhập, Staff | Mỗi vai trò gọi eligibility của cùng vé | Passenger 403, Admin 403, ẩn danh 401, không lộ Stop lên/tên hành khách; Staff 200; DB không đổi (TC-53, C1 mục 1) |
| TC5-S04-01 | N · UI+API | Trip Scheduled có Booking Pending/Confirmed, vé Valid/CheckedIn | Staff hủy chuyến kèm lý do | Trip Cancelled; Booking hủy, ghế giải phóng, mọi vé Cancelled; Booking đã trả có 1 yêu cầu hoàn 100%; ghi Staff/giờ/lý do (TC-41) |
| TC5-S04-02 | E · API | Trip Scheduled | Hủy không lý do; Departed trước giờ; Completed→Scheduled | Bị từ chối, không đổi dữ liệu (TC-40) |
| TC5-S04-03 | B · API | Trip đã hủy | Gửi lại lệnh hủy; thanh toán thành công đến muộn | Không tạo hoàn trùng; không phát/khôi phục vé; khoản muộn vào đối soát P09 (TC-41, TC-42) |

### Quản trị — owner A01–A03 Phương, A04 Trung Hiếu (FE: Hoàng)

| ID | Loại · Mức | Tiền điều kiện / dữ liệu | Bước | Expected |
|---|---|---|---|---|
| TC5-A01-01 | N · UI+API | Admin | Tạo xe theo 4 mẫu 29/45/16/34 | Sức chứa do backend suy ra đúng số ghế; mỗi xe có layout và ID ghế riêng (C1 mục 3) |
| TC5-A01-02 | E · API | Admin | Trùng mã/biển số; thiếu trường; gửi sức chứa khác mẫu | Bị từ chối, không ghi gì (TC-43) |
| TC5-A01-03 | B · API | Xe đã gán Trip có Booking/Hold; xe chưa từng dùng | Sửa cấu trúc/xóa xe đã gán; vô hiệu xe đã dùng rồi thử P08 tạo Hold mới; xóa xe chưa dùng | Không sửa/xóa xe đã gán; vô hiệu chặn gán mới và Hold mới nhưng **không tự hủy** Booking/Hold đã có, không mất lịch sử; chỉ xóa xe chưa dùng (TC-44) |
| TC5-A02-01 | N · UI+API | Admin | Tạo Route với ≥2 Stop khác nhau theo thứ tự | Lưu thành công, thứ tự Stop đúng (TC-45) |
| TC5-A02-02 | E · API | Admin | Route 1 Stop, Stop lặp, trùng mã | Bị từ chối (TC-45) |
| TC5-A02-03 | B · API | Route đã được Trip dùng | Sửa thứ tự Stop/xóa Route | Bị chặn; chỉ ngừng dùng và tạo Route mới (TC-46) |
| TC5-A02-04 | B · API | Stop đã được thêm vào một RouteStop (`ever_used`, đã duyệt 14/12 ở PR #34) | Đổi tên/địa chỉ, xóa Stop; đổi active/inactive | Đổi tên/địa chỉ và xóa bị chặn; đổi trạng thái active được phép; lịch sử Route/Trip giữ nguyên (TC-46) |
| TC5-A03-01 | N · UI+API | Admin, Route + xe hợp lệ | Xem trước lịch 30 ngày, từ chối, rồi xác nhận | Không tạo gì trước xác nhận; sau xác nhận có đủ Trip, giá Segment = tổng leg (TC-47) |
| TC5-A03-02 | E · API | Admin | 31 ngày; thiếu/âm giá; giờ Stop không tăng; xe trùng khung giờ; tạo lặp | Từ chối toàn bộ, không tạo Trip một phần (TC-47, TC-48) |
| TC5-A03-03 | B · API | Trip có Hold **còn hiệu lực**/Confirmed; Trip khác chỉ có Hold **đã hết hạn** | Đổi xe/Route/giờ/giá trên từng Trip; sửa Schedule | Hold còn hiệu lực/Confirmed chặn thay đổi (kiểm tra lại dưới khóa); Hold hết hạn không chặn; sửa Schedule không đổi Trip đã sinh; Booking/vé cũ giữ snapshot (TC-49, TC-50) |
| TC5-A04-01 | N · UI+API | Admin, dữ liệu Booking/vé/Payment/Refund đã biết | Mở tổng quan, lọc, chọn Booking | Số liệu khớp DB; xác nhận-phát vé = Valid + CheckedIn; tách trạng thái đối soát/hoàn (TC-52) |
| TC5-A04-02 | S · API | Admin | Thử sửa ghế, hủy, duyệt thanh toán, thực hiện hoàn | Không có/bị từ chối; A04 chỉ đọc (TC-51) |
| TC5-A04-03 | S · API | Staff, Passenger | Gọi API tổng quan | 403, không lộ dữ liệu |

**Số ca:** P01 3 · P02 4 · P03 3 · P04 4 · P05 4 · P06 3 · P07 3 · P08 4 · P09 3 · P10 3 · P11 3 · P12 4 ·
S01 3 · S02 4 · S03 5 · C01 3 · S04 3 · A01 3 · A02 4 · A03 3 · A04 3 = **72 ca** cho **21 mục kiểm thử**: 20 UC và
UC-C01 Validate Ticket for Check-in. Mỗi mục có ít nhất 3 ca.

C01 được S03 include, nhưng **tính là mục độc lập** (3 ca riêng: hợp lệ, không hợp lệ, phân quyền). Vì vậy 5 ca của
S03 không đếm lại 3 ca C01. Bản 0.3 tính C01 là 1 ca trong S03, tổng 70. Từ bản 0.4 (21/12/2026) theo quyết định chốt
cho Issue #81: tổng 72.

### Kiểm thử tích hợp tự động bổ trợ (review Phương, PR #26)

Các ca sau cần PostgreSQL IT thật, không thay cho ca chạy tay ở trên. Owner ghi tên test và commit vào cột Evidence:

| Kịch bản | Owner | IT tham chiếu |
|---|---|---|
| P08 trước cutoff; P09 sau cutoff nhưng Hold còn hiệu lực | Huy | `PaymentWorkflowIT`, `BookingHoldIT` |
| A01/A03 đổi/vô hiệu xe tranh chấp với P08 | Phương, Huy | `TripBookingIntegrationIT`, PR #50 |
| S01 đếm vé bằng Ticket thật từ P09 | Phương | PR #35 |
| Check-in đồng thời cùng vé; tranh chấp S03 với hủy vé; rollback khi ghi audit lỗi | Đức Hiếu | `StaffCheckInPostgresIT` |
| Hook S04 lỗi rollback toàn bộ Trip/Booking/Ticket/refund/audit | Trung Hiếu, Huy | PR #52, #41 |
| Port Trip/Booking không đọc được không trả rỗng, số 0 hoặc facts chưa xác minh | Mọi owner | IT lỗi truy xuất của từng PR |

## 3. Hồi quy P04/P05/P07 (CTMS-32) và tự động hóa (CTMS-33)

- Chạy lại bộ PA4 `docs/test/pa4-test-cases.md` (30 ca, fixture A/B/C) trên commit tích hợp PA5. Ưu tiên
  các ca từng Fail/Partial ở PA4 (B01–B03 đã sửa ở PR #20) và các ca P07 dùng fixture hold/expiry.
- Chạy kèm 15 ca của PR #24 (`docs/test/pa5-trip-demo-qa.md`) để xác nhận seed PA5 không phá P04/P05/P07.
- Katalon: tối thiểu 2 kịch bản/UC cho P04 (tìm chuyến hợp lệ; đảo Segment) và P07 (mở sơ đồ ghế;
  ghế UNAVAILABLE hiển thị đúng), chạy trên dữ liệu PA5/PA4, ghi Passed/Failed và đính kèm report.

## 4. Bảng theo dõi kết quả — lượt cuối trên bản nộp

**Bản nộp:** `main` `f12d9af` (merge PR #77). **Ngày chạy:** 21/12/2026. **Tester:** Đinh Đức Hiếu. Mọi dòng dưới đây là kết quả lượt 5, chạy lại toàn bộ trên đúng commit này. Bảng được sinh từ [`pa5_final_data.py`](evidence/pa5-final/pa5_final_data.py) bằng [`build_pa5_docs.py`](evidence/pa5-final/build_pa5_docs.py); hai file Excel và báo cáo dùng cùng nguồn nên số liệu khớp nhau.

Cách chạy lượt 5:

- Runner API (Python, gọi API thật) chạy lại trên stack Compose dùng một lần `team11-qa-final` (cổng 8092), fixture PA4 + Booking + PA5, VNPay bật với mã TMN và secret **chỉ dùng cho QA** (IPN giả lập bằng chữ ký HMAC như `PaymentWorkflowIT`). Nhóm: hồi quy 41/41, lượt 1 (22 ca), lượt 2 (16 ca), lượt 3 (5 ca), S02/S03/C01 (10 ca), A04 (3 ca), C01-02/03 và A03-02/03 bổ sung. Log, JSON và `stack.txt` (commit, giờ chạy) ở [`evidence/pa5-final/`](evidence/pa5-final/).
- Giao diện kiểm tay trong trình duyệt trên `team11-qa-local` (8091) và `team11-qa-katalon` (8093), cùng commit, kèm ảnh và snapshot DB ở [`evidence/pa5-final/ui/`](evidence/pa5-final/ui/).
- Katalon 8 kịch bản (P04 ×3, P07 ×2, S03 ×3) chạy lại trên 8093: lượt cuối **8/8 Passed** (mục 3 của báo cáo).
- Lượt đóng ca (cùng ngày, stack `team11-qa-close`, cổng 8094, cùng mã ứng dụng): chạy runtime các phần trước đây chỉ có test tự động hoặc chưa kiểm giao diện — mốc đóng bán và mốc hủy 12 giờ đến từng giây, hai trạng thái S03 không tạo được bằng luồng thật, provider AI chậm (máy chủ Gemini giả), phiên hết hạn và hết hạn giữ ghế trên giao diện. Minh chứng ở [`evidence/pa5-final/closeout/`](evidence/pa5-final/closeout/) và `ui/`.
- Lượt AI (21/12 tối, stack `team11-qa-ai`, cổng 8095, cùng mã ứng dụng): P11-01/02, P12-01/03 chạy với Gemini thật (`gemini-flash-lite-latest`), key lấy từ file env cục bộ ngoài repo, không ghi vào log hay minh chứng. Minh chứng ở [`evidence/pa5-final/ai/`](evidence/pa5-final/ai/) và ảnh giao diện trong `ui/`.
- Lượt VNPay (21/12 tối, stack `team11-qa-vnp`, cổng 8096, cùng mã ứng dụng): P09-01 thanh toán thật trên VNPay Sandbox bằng merchant của nhóm và thẻ test NCB; tunnel IPN của nhóm không chạy trên máy QA nên nguyên query do VNPay ký được chuyển tiếp vào IPN. TMN/secret đọc từ file env ngoài repo. Minh chứng ở [`evidence/pa5-final/vnpay/`](evidence/pa5-final/vnpay/).
- Tiền điều kiện khó tạo bằng luồng thật (lùi giờ chuyến, vé CheckedIn trước khi có S03, giá 100.005, đổi trạng thái Booking/Trip, lùi thời điểm hoạt động của phiên, tạm đổi tên bảng ticket) được đặt trong DB của stack thử và ghi ở Actual hoặc log.

Trạng thái theo mẫu test cases: `Pass` (đạt mọi Expected trên bản nộp), `Fail` (có ít nhất một Expected không đạt, phải gắn mã lỗi), `Blocked` (chưa chạy được vì thiếu điều kiện môi trường; ghi lý do và phần đã thử ở Actual).

Lịch sử: lượt 1 `02d525e` (16/12), lượt 2 `4a5a067` (17/12), lượt 3 `f2850f9` (18/12), lượt 4 `802b3ac` + giao diện `7f83bf8` (19/12). Minh chứng các lượt đó vẫn giữ ở `evidence/pa5-tc5-main/`, `pa5-tc5-round2/`, `pa5-tc5-round3/`, `pa5-s02-s03-ui/`, `pa5-a04/`, `pa5-katalon-8/`. Bảng chi tiết từng lượt xem lịch sử git của file này (bản 0.3).

**Tổng: 21 mục kiểm thử, 72 ca — Passed 72 · Failed 0 · Blocked (chưa chạy được) 0.**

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

| ID | Tên ca | Owner | Commit chạy | Actual Result | Status | Tester | Tested Date | Evidence / Bug |
|---|---|---|---|---|---|---|---|---|
| TC5-P01-01 | Đăng ký tài khoản Passenger hợp lệ | Trung Hiếu | `f12d9af` | API: đăng ký 201; DB có đúng 1 tài khoản PASSENGER ACTIVE, mật khẩu băm `$2a$`; không tạo phiên (GET session 401). UI: điền đủ họ tên, email, SĐT, mật khẩu, xác nhận → chuyển sang Đăng nhập kèm thông báo đăng ký thành công | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [p01-01-register-success.jpg](evidence/pa5-final/ui/p01-01-register-success.jpg) |
| TC5-P01-02 | Đăng ký trùng email (khác hoa/thường) bị từ chối | Trung Hiếu | `f12d9af` | Email đã có, viết khác hoa/thường → 409 EMAIL_ALREADY_REGISTERED; tài khoản cũ giữ nguyên | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P01-03 | Dữ liệu đăng ký sai hoặc tự gán role bị từ chối | Trung Hiếu | `f12d9af` | Thiếu họ tên / xác nhận sai / email sai → 400 INVALID_REGISTRATION_INPUT kèm đúng trường (fullName, confirmPassword, email); 0 tài khoản tạo thêm; gửi role=ADMINISTRATOR → 201 nhưng lưu PASSENGER | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P02-01 | Đăng nhập đúng role và khôi phục phiên | Trung Hiếu | `f12d9af` | API: Passenger/Staff/Admin đăng nhập → GET session 200 với role PASSENGER/STAFF/ADMINISTRATOR. UI: Passenger đăng nhập → header "Xin chào, <tên>"; tải lại trang vẫn giữ phiên | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [p02-01-passenger-session-restored.jpg](evidence/pa5-final/ui/p02-01-passenger-session-restored.jpg) |
| TC5-P02-02 | Đăng nhập sai mật khẩu, email lạ, tài khoản bị khóa | Trung Hiếu | `f12d9af` | Sai mật khẩu / email lạ / tài khoản DISABLED → cùng 401 LOGIN_FAILED, không lộ email có tồn tại | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P02-03 | Sai mật khẩu 5 lần bị hạn chế 5 phút | Trung Hiếu | `f12d9af` | 5 lần sai → 401 ×4 rồi 429; đúng mật khẩu khi đang bị hạn chế → 429 Retry-After=300; hết hạn chế → 200; sai tiếp → 401 (bộ đếm reset, không khóa vĩnh viễn) | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P02-04 | Phiên hết hạn đúng mốc 30 phút / 15 phút | Trung Hiếu | `f12d9af` | API: Passenger rảnh 29:55 → 200, 30:01 → 401; Staff 14:55 → 200, 15:01 → 401 (mỗi mốc một phiên). UI (Passenger, lùi thời điểm hoạt động của phiên trong DB thử): rảnh 29:55 → mở chi tiết Booking bình thường; rảnh 30:01 → bấm "Đặt chỗ của tôi" hiện "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để tiếp tục.", trang 401 "Khu vực cần đăng nhập", header về "Đăng nhập", không còn dữ liệu Booking | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [p02-04-idle-29m55-still-signed-in.jpg](evidence/pa5-final/ui/p02-04-idle-29m55-still-signed-in.jpg); [p02-04-idle-30m01-session-expired.jpg](evidence/pa5-final/ui/p02-04-idle-30m01-session-expired.jpg) |
| TC5-P03-01 | Đăng xuất làm mất hiệu lực phiên | Trung Hiếu | `f12d9af` | API: logout 204; gửi lại cookie cũ → 401. UI: Đăng xuất → header chỉ còn "Đăng nhập", session/bookings → 401 | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [p03-01-logged-out.jpg](evidence/pa5-final/ui/p03-01-logged-out.jpg) |
| TC5-P03-02 | Đăng xuất không làm mất Booking đang giữ chỗ | Trung Hiếu | `f12d9af` | Booking Pending trước đăng xuất và sau đăng nhập lại có cùng expiresAt; không tạo hold mới | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P03-03 | CSRF token cũ sau đăng xuất bị từ chối | Trung Hiếu | `f12d9af` | Sau đăng xuất, POST với cookie + CSRF cũ → 403 CSRF_INVALID, không ghi dữ liệu | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P04-01 | Tìm chuyến Stop0→Stop3 trả đúng 4 chuyến và giá | Phương | `f12d9af` | API 200: 4 chuyến 501–504, giá 225.000/210.000/325.000/265.000. UI: Nước Ngầm → Bắc Vinh 22/12 hiện 4 chuyến 06:00/09:00/13:00/22:30 đúng giá, nhãn DEMO ONLY. Katalon KAT-P04-01 (dữ liệu PA4) Passed | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [p04-01-search-results.jpg](evidence/pa5-final/ui/p04-01-search-results.jpg); [katalon/](evidence/pa5-final/katalon/) |
| TC5-P04-02 | Chuyến qua đêm tính theo ngày lên tại Stop giữa | Phương | `f12d9af` | API: ngày D → 501–503; D+1 → chỉ 504 lên 00:30, đóng bán D 22:00. UI: Phủ Lý → Bắc Vinh 22/12 hiện 3 chuyến 08:00/11:00/15:00; 23/12 hiện 1 chuyến 00:30–04:45, 185.000đ, "Đóng bán 22:00:00 22/12/26" | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [p05-02-trip504-d1-details.jpg](evidence/pa5-final/ui/p05-02-trip504-d1-details.jpg) |
| TC5-P04-03 | Đảo Segment trả lỗi INVALID_SEGMENT | Phương | `f12d9af` | API Stop3 → Stop0: 422 INVALID_SEGMENT. UI (Katalon KAT-P04-03, C → A): "Đoạn đường chưa hợp lệ" và nút "Sửa tiêu chí tìm kiếm", không hiện "N chuyến phù hợp" | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [katalon/](evidence/pa5-final/katalon/) |
| TC5-P04-04 | Loại chuyến quá cutoff/không Scheduled; thiếu dữ liệu báo 503 | Phương | `f12d9af` | Runtime (giờ chạy Trip 501 dời trong DB thử để giờ đóng bán = 14:59:55): tìm Nước Ngầm → Bắc Vinh lúc giờ đóng bán -999 ms → 200, có Trip 501; lúc giờ đóng bán +20 ms → 200, không còn Trip 501; chi tiết sau giờ đóng bán allowed=false. Trip Cancelled/Departed/Completed bị loại khỏi kết quả; thiếu leg fare → 503 TRIP_DATA_UNAVAILABLE; ngày đã qua → 422 PAST_BOARDING_DATE | Pass | Đinh Đức Hiếu | 21/12/2026 | [closeout/](evidence/pa5-final/closeout/); [regression/](evidence/pa5-final/regression/) |
| TC5-P05-01 | Chi tiết chuyến 501 đủ Stop, giá leg và tổng | Phương | `f12d9af` | API 200: 4 Stop, leg 70.000/55.000/100.000, tổng 225.000, allowed=true. UI: chi tiết chuyến 06:00 hiện 4 Stop theo thứ tự, giá từng chặng và tổng 225.000đ | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [p05-01-trip-details.jpg](evidence/pa5-final/ui/p05-01-trip-details.jpg) |
| TC5-P05-02 | Chi tiết chuyến qua đêm 504 Stop1→Stop3 | Phương | `f12d9af` | API: giá 185.000, lên D+1 00:30, bookingClosesAt D 22:00. UI: chi tiết 504 Phủ Lý → Bắc Vinh: lên 00:30 23/12, xuống 04:45 23/12, 185.000đ, đóng bán 22:00 22/12 | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [p05-02-trip504-d1-details.jpg](evidence/pa5-final/ui/p05-02-trip504-d1-details.jpg) |
| TC5-P05-03 | Trip không tồn tại 404, đảo Segment 422 | Phương | `f12d9af` | Trip không tồn tại → 404 TRIP_NOT_FOUND; đảo Segment → 422 INVALID_SEGMENT, không trả dữ liệu một phần | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/) |
| TC5-P05-04 | Thiếu dữ liệu bắt buộc chặn đặt, đóng bán vẫn xem được | Phương | `f12d9af` | description=null vẫn 200; thiếu fare B → C → allowed=false + ESSENTIAL_DATA_INCOMPLETE, giá A → B giữ 100.000; Trip Cancelled/Departed/Completed → TRIP_NOT_SCHEDULED | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/) |
| TC5-P06-01 | Xem lịch sử và chi tiết Booking 2 vé | Huy | `f12d9af` | API: list 200; detail 2 ghế, 2 mã vé khác nhau, Booking/Payment/Ticket = Confirmed/Succeeded/Valid, không có dữ liệu VNPay. UI: Passenger mở lịch sử → chi tiết Booking 2 vé: tên hành khách, ghế L01/L02, giá, trạng thái, vé điện tử | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [p06-01-booking-detail.jpg](evidence/pa5-final/ui/p06-01-booking-detail.jpg) |
| TC5-P06-02 | Không xem được Booking của người khác | Huy | `f12d9af` | Y đọc Booking của X → 404 BOOKING_INACCESSIBLE, giống hệt Booking không tồn tại | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/) |
| TC5-P06-03 | Lịch sử rỗng khác lỗi đọc dữ liệu | Huy | `f12d9af` | API: lịch sử rỗng 200 items=[]; Booking hủy có Payment Succeeded đến muộn → 0 vé dùng được. UI: tài khoản mới → "Chưa có đặt chỗ phù hợp."; dừng DB của stack thử → "Thao tác chưa hoàn tất. Vui lòng kiểm tra lại." kèm nút Tải lại (khác trạng thái rỗng); bật lại DB, Tải lại → hồi phục | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [p06-03-empty-history.jpg](evidence/pa5-final/ui/p06-03-empty-history.jpg); [p06-03-read-error.jpg](evidence/pa5-final/ui/p06-03-read-error.jpg) |
| TC5-P07-01 | Sơ đồ ghế đúng layout 4 loại xe | Huy | `f12d9af` | API: sức chứa 29/45/16/34, 124 ID ghế khác nhau. UI: chuyến 501 Tầng 1 "29 ghế còn trống"; chuyến 504 giường nằm 34 có Tầng 1 và Tầng 2 L/U. Katalon KAT-P07-01/02 (dữ liệu PA4) Passed | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [p07-01-seats-29.jpg](evidence/pa5-final/ui/p07-01-seats-29.jpg); [p07-01-seats-sleeper-2-floors.jpg](evidence/pa5-final/ui/p07-01-seats-sleeper-2-floors.jpg); [katalon/](evidence/pa5-final/katalon/) |
| TC5-P07-02 | Ghế bị giữ chỉ chặn Segment giao nhau | Huy | `f12d9af` | Hold Stop0 → Stop1 ghế S01: Stop0 → Stop1 UNAVAILABLE, Stop1 → Stop2 FREE | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P07-03 | Ghế giữ chỗ hết hạn được trả lại | Huy | `f12d9af` | API (fixture PA4): hold B2 UNAVAILABLE kèm expiresAt trước hạn; sau hạn → FREE. UI (hold thật ghế S11 Trip 503, t0 = 15:01:15, job dọn tắt): t0+0:25 và t0+9:59 S11 "Không khả dụng", "Giữ đến 15:11:15"; t0+10:00 trang tự xác minh lại, S11 "Còn trống", 16 ghế trống; DB: Booking vẫn Pending, 0 vé | Pass | Đinh Đức Hiếu | 21/12/2026 | [regression/](evidence/pa5-final/regression/); [p07-03-t0-0m25-held-until-151115.jpg](evidence/pa5-final/ui/p07-03-t0-0m25-held-until-151115.jpg); [p07-03-t0-10m00-s11-free-after-expiry.jpg](evidence/pa5-final/ui/p07-03-t0-10m00-s11-free-after-expiry.jpg); [p07-03-expiry-timeline.txt](evidence/pa5-final/ui/p07-03-expiry-timeline.txt) |
| TC5-P08-01 | Xem trước và giữ chỗ 2 ghế | Huy | `f12d9af` | API: preview 200 tổng 140.000, không ghi DB; confirm 201 Pending, expiresAt = serverTime + 10 phút; P07 thấy 2 ghế UNAVAILABLE. UI: chọn L03/L04, xem lại 530.000đ, giữ chỗ → "Đang giữ chỗ" đếm ngược 10 phút | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [p08-01-hold-pending-10min.jpg](evidence/pa5-final/ui/p08-01-hold-pending-10min.jpg) |
| TC5-P08-02 | Lựa chọn ghế không hợp lệ bị từ chối | Huy | `f12d9af` | 0 ghế / 7 ghế / trùng ghế / thiếu tên → 422 INVALID_SELECTION; ghế của xe khác → 422 SEAT_NOT_IN_LAYOUT; ẩn danh 401; Staff 403; không ghi Booking hay hold | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P08-03 | Giữ cùng ghế đồng thời và giá đã đổi | Huy | `f12d9af` | 2 confirm đồng thời cùng ghế → 201 và 409 SEAT_CONFLICT; expectedTotal cũ → 409 PRICE_CHANGED | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P08-04 | Gửi lại cùng Idempotency-Key không tạo Booking trùng | Huy | `f12d9af` | Gửi lại cùng key và body → 201 cùng bookingId, cùng expiresAt; DB 1 Booking; cùng key khác body → 409 IDEMPOTENCY_CONFLICT | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-P09-01 | Thanh toán VNPay thành công phát đúng 2 vé | Huy | `f12d9af` | Thanh toán thật trên VNPay Sandbox (merchant của nhóm, thẻ test NCB) 450.000đ → VNPay trả ResponseCode 00, mã GD 15776293; nguyên query VNPay ký chuyển vào IPN → 00 (gửi lặp → 02, sửa số tiền → 97); Booking Confirmed, Payment Succeeded, đúng 2 vé Valid S05, S06; return chỉ trả CHECK_PAYMENT_STATUS; UI "Đã xác nhận", "Đã nhận thanh toán". Phạm vi: VNPay tự gọi IPN server-to-server: IPN URL của merchant trỏ tunnel ngrok của nhóm, tunnel không chạy trên máy QA nên QA chuyển tiếp nguyên query do VNPay ký (không ký lại, không sửa) | Pass | Đinh Đức Hiếu | 21/12/2026 | [vnpay/](evidence/pa5-final/vnpay/); [round2/](evidence/pa5-final/round2/) |
| TC5-P09-02 | IPN lặp, sai chữ ký, sai số tiền không phát vé thêm | Huy | `f12d9af` | Gửi lại IPN cũ → 02; IPN thứ hai khác mã giao dịch → 00 nhưng vẫn 2 vé cũ; sai chữ ký → 97; sai số tiền → 04; redirect giả chữ ký → 400; Booking khác vẫn Pending, 0 vé | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/) |
| TC5-P09-03 | Thanh toán đến muộn và giới hạn 3 lượt | Huy | `f12d9af` | Hủy Booking Pending rồi IPN thành công đến muộn → 00: Booking Cancelled, 0 vé, đối soát UNSERVED_PAYMENT; tạo lượt song song → 409; 3 lượt thất bại rồi lượt 4 → 409 PAYMENT_ATTEMPTS_EXHAUSTED | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/) |
| TC5-P10-01 | Hủy Booking còn ≥12 giờ, hoàn 90% | Huy | `f12d9af` | API: đã trả 70.000, còn ~19 giờ → preview hoàn 63.000, phí 7.000; hủy → Cancelled, refund Pending, ghế FREE, vé Cancelled. UI: Booking đã trả 530.000 → preview hoàn 477.000, phí 53.000 → xác nhận → Đã hủy; DB: Booking Cancelled, 2 vé Cancelled, refund Pending 477.000 | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [p10-01-cancel-preview.jpg](evidence/pa5-final/ui/p10-01-cancel-preview.jpg); [p10-01-db-after.txt](evidence/pa5-final/ui/p10-01-db-after.txt) |
| TC5-P10-02 | Hủy sát mốc 12 giờ và Booking có vé đã check-in | Huy | `f12d9af` | Runtime (giờ chạy Trip 502 dời trong DB thử): còn 12:00:00.500 trước giờ lên → được hủy, hoàn 58.500; còn 11:59:59.500 → CANCELLATION_CUTOFF_PASSED, hủy → 409 CANCELLATION_NOT_ALLOWED, Booking vẫn Confirmed; Booking có vé CheckedIn → TICKET_ALREADY_CHECKED_IN, UI chặn "Đặt chỗ có vé đã check-in." | Pass | Đinh Đức Hiếu | 21/12/2026 | [closeout/](evidence/pa5-final/closeout/); [round2/](evidence/pa5-final/round2/); [p10-cancel-blocked-checked-in.jpg](evidence/pa5-final/ui/p10-cancel-blocked-checked-in.jpg) |
| TC5-P10-03 | Làm tròn tiền hoàn và hủy lặp không hoàn trùng | Huy | `f12d9af` | Tổng đã trả 100.005 → hoàn 90.005, phí 10.000; hủy lặp 200; refund_request đúng 1 dòng 90.005 | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/) |
| TC5-P11-01 | Gợi ý chuyến bằng AI trả 5 chuyến thật | Hoàng | `f12d9af` | Gemini thật; thêm 4 Trip ngày D qua API Admin (11:00 giá 450.000; 15:00; 18:00; 20:00 bị Staff hủy) → 8 Trip, 6 Trip khớp. Câu "…ngày 22/12, sau 6 giờ sáng, giá dưới 400 nghìn" → 200, tiêu chí áp dụng ≥06:00, ≤400.000; đúng 5 Trip 06:00/09:00/13:00/15:00/18:00, tăng dần giờ lên, giá 225.000/210.000/325.000/190.000/230.000 khớp DB; không có Trip 450.000. Câu "sau 2 giờ chiều" → 15:00, 18:00, 22:30: Trip 20:00 đã hủy bị loại dù nằm trong 5 chuyến đầu theo giờ. UI: 5 thẻ chuyến cùng giờ, giá, giờ đóng bán | Pass | Đinh Đức Hiếu | 21/12/2026 | [ai/](evidence/pa5-final/ai/); [p11-01-ui-retry-5-trips.jpg](evidence/pa5-final/ui/p11-01-ui-retry-5-trips.jpg); [p11-01-ui-trip-cards-15h-18h.jpg](evidence/pa5-final/ui/p11-01-ui-trip-cards-15h-18h.jpg); [p11-p12-ui-chat-transcript.txt](evidence/pa5-final/ui/p11-p12-ui-chat-transcript.txt) |
| TC5-P11-02 | Câu hỏi mơ hồ hoặc yêu cầu đặt giúp | Hoàng | `f12d9af` | Gemini thật: "Tôi muốn đi chơi" → Clarification INVALID_CRITERIA, hỏi lại điểm đi/đến, thiếu fromStop/toStop/boardingDate; "Đặt giúp … và thanh toán luôn" → ACTION_NOT_ALLOWED "…không thực hiện đặt vé, giữ ghế, thanh toán…", gợi ý UC-P04; ngày 30/12 không có chuyến → NO_RESULT "Không có chuyến xe thật nào phù hợp…". DB booking/seat_allocation/ticket 5/5/0 trước và sau, tài khoản hỏi 0 Booking. UI: thông báo không hỗ trợ đặt giúp | Pass | Đinh Đức Hiếu | 21/12/2026 | [ai/](evidence/pa5-final/ai/); [p11-02-ui-action-not-allowed.jpg](evidence/pa5-final/ui/p11-02-ui-action-not-allowed.jpg); [p11-p12-ui-chat-transcript.txt](evidence/pa5-final/ui/p11-p12-ui-chat-transcript.txt) |
| TC5-P11-03 | Không gửi PII, fallback khi AI lỗi, giới hạn tần suất | Hoàng | `f12d9af` | Provider giả trả lời sau 15 giây: câu hợp lệ → 503 AI_TIMEOUT sau 10,0 giây, gợi ý UC-P04; provider nhận 1 request, không có email, SĐT, họ tên tài khoản hay mã Booking; câu có email/SĐT → 422 AI_UNSAFE_INPUT, provider không nhận thêm request; 6 yêu cầu/phút → yêu cầu thứ 6 bị 429 | Pass | Đinh Đức Hiếu | 21/12/2026 | [closeout/](evidence/pa5-final/closeout/); [p11-03-provider-payload.json](evidence/pa5-final/closeout/p11-03-provider-payload.json); [round2/](evidence/pa5-final/round2/) |
| TC5-P12-01 | AI trả lời đúng FAQ đã duyệt | Hoàng | `f12d9af` | Gemini thật, 4 câu → 200 FAQ_APPROVED: giữ ghế → seat_hold "10 phút kể từ lúc tạo"; thanh toán → payment "VNPay Sandbox"; hủy/hoàn → cancellation_refund 90%, ≥12 giờ, nhà xe hủy 100%; check-in → check_in "mỗi vé chỉ check-in được một lần". Mỗi câu có sourceRef <chủ đề>:faq-pa5-v1.0 và nhãn chủ đề; nội dung khớp FAQ đã duyệt. UI: nhãn "GIỮ GHẾ" và câu trả lời 10 phút | Pass | Đinh Đức Hiếu | 21/12/2026 | [ai/](evidence/pa5-final/ai/); [p12-01-ui-seat-hold-faq.jpg](evidence/pa5-final/ui/p12-01-ui-seat-hold-faq.jpg); [p11-p12-ui-chat-transcript.txt](evidence/pa5-final/ui/p11-p12-ui-chat-transcript.txt) |
| TC5-P12-02 | AI không lộ Booking của người khác, không sửa dữ liệu | Hoàng | `f12d9af` | Ẩn danh → 401 AI_LOGIN_REQUIRED; Y hỏi Booking của X → 404 AI_BOOKING_INACCESSIBLE, giống mã không tồn tại; Staff → 403; "Hủy vé này giúp tôi" → 200 Fallback ACTION_NOT_ALLOWED; không lộ facts; Booking và vé không đổi | Pass | Đinh Đức Hiếu | 21/12/2026 | [round3/](evidence/pa5-final/round3/) |
| TC5-P12-03 | FAQ lỗi hoặc câu hỏi ngoài FAQ | Hoàng | `f12d9af` | Gemini thật: "Xe có cho mang thú cưng không?" và "…suất ăn trên xe…" → 200 Fallback POLICY_UNKNOWN (UC-P12-A2): nói chưa có chính sách được duyệt, không bịa quy định, đưa kênh liên hệ đã cấu hình (contactChannel = giá trị QA), gợi ý UC-P04. UI: thẻ "Kênh liên hệ" và nút "Tìm chuyến thủ công". Phạm vi: Nhánh "FAQ lỗi": FAQ là bộ cố định trong mã (StaticApprovedFaqRepository) nên không làm lỗi được trên runtime; nhánh này có unit test CustomerSupportServiceTest.a7… | Pass | Đinh Đức Hiếu | 21/12/2026 | [ai/](evidence/pa5-final/ai/); [p12-03-ui-out-of-faq-contact.jpg](evidence/pa5-final/ui/p12-03-ui-out-of-faq-contact.jpg); [p11-p12-ui-chat-transcript.txt](evidence/pa5-final/ui/p11-p12-ui-chat-transcript.txt) |
| TC5-P12-04 | AI trả facts hành trình của chính chủ Booking | Hoàng | `f12d9af` | Booking P09 của X trên T503 (Departed → Completed qua API); X hỏi kèm mã Booking → 200 Success, nguồn BOOKING_QUERY_PORT, facts đúng Booking của X; stack không có GEMINI_API_KEY vẫn 200 → nhánh này không gọi Gemini, facts không rời backend | Pass | Đinh Đức Hiếu | 21/12/2026 | [round3/](evidence/pa5-final/round3/) |
| TC5-S01-01 | Xem chuyến sắp khởi hành và số vé | Phương | `f12d9af` | API: mặc định hôm nay giờ VN, sắp theo giờ đi; T501 đã phát 3 (2 Valid + 1 CheckedIn), 2 vé Cancelled không tính; T502 0/0 là 0 thật; no-store. Nguồn vé không đọc được (tạm đổi tên bảng ticket trên stack thử) → 503 TRIP_DATA_UNAVAILABLE, không trả 0; đổi lại → 200 như cũ. UI: lọc 22/12 → 6 chuyến; TRP-000006 "Vé đã phát hành 4, đã check-in 3" khớp DB (1 Valid + 3 CheckedIn, 2 Cancelled không tính); "Soát vé chuyến này" mở tab Check-in đúng chuyến | Pass | Đinh Đức Hiếu | 21/12/2026 | [round3/](evidence/pa5-final/round3/); [s01-unavailable/](evidence/pa5-final/s01-unavailable/); [s01-01-handoff-to-s03-final.jpg](evidence/pa5-final/ui/s01-01-handoff-to-s03-final.jpg); [s01-01-db-check.txt](evidence/pa5-final/ui/s01-01-db-check.txt) |
| TC5-S01-02 | Lọc khoảng ngày tối đa 7 ngày | Phương | `f12d9af` | 7 ngày → 200; 8 ngày → 422 INVALID_DATE_RANGE; fromDate sau toDate → 422; ngày sai 2026-02-30 → 400 INVALID_REQUEST; chỉ có fromDate → 400; tham số lạ → 400 | Pass | Đinh Đức Hiếu | 21/12/2026 | [round3/](evidence/pa5-final/round3/) |
| TC5-S01-03 | Passenger/chưa đăng nhập không xem được | Phương | `f12d9af` | Passenger → 403 ACCESS_DENIED; chưa đăng nhập → 401 UNAUTHENTICATED; response không có dữ liệu chuyến | Pass | Đinh Đức Hiếu | 21/12/2026 | [round3/](evidence/pa5-final/round3/) |
| TC5-S02-01 | Tra cứu theo mã Booking và mã vé | Đức Hiếu | `f12d9af` | API: mã Booking và mã vé viết thường → 200, cùng Booking; Confirmed, Payment Succeeded, Segment, 2 vé Valid; không có email, mật khẩu, dữ liệu VNPay. UI: tra mã vé viết thường → 1 Booking, Đã xác nhận / Đã thanh toán, Điểm lên/xuống, người liên hệ, SĐT, 2 vé L03/L04 kèm trạng thái; không hiện email hay dữ liệu VNPay | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/) |
| TC5-S02-02 | Tra cứu theo SĐT có nhiều Booking | Đức Hiếu | `f12d9af` | API: SĐT `0912 345-678` → 2 Booking riêng theo giờ lên; vé vẫn Valid. UI: `0983 305-244` → "2 Booking", "Có nhiều Booking khớp… hệ thống không tự chọn"; chỉ hiện chi tiết khi Staff chọn; màn tra cứu không có nút check-in | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/); [s02-02-phone-two-bookings-final.jpg](evidence/pa5-final/ui/s02-02-phone-two-bookings-final.jpg) |
| TC5-S02-03 | Khóa tra cứu sai định dạng | Đức Hiếu | `f12d9af` | Không khóa / 2 khóa → 400 INVALID_REQUEST [lookup]; SĐT 5 số → 400 [contactPhone]; mã ký tự lạ → 400 [ticketCode]; tham số lạ → 400; mã không tồn tại → 200 items=[] | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/) |
| TC5-S02-04 | Quyền truy cập tra cứu và hết phiên | Đức Hiếu | `f12d9af` | API: Passenger 403, Admin 403, chưa đăng nhập 401, Staff quá 15 phút 401; không lộ bản ghi. UI: rời màn hình rồi quay lại → ô tra cứu trống, không còn kết quả; đăng xuất rồi mở lại #staff-checkin → trang 401 "Khu vực cần đăng nhập", không còn dữ liệu | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/) |
| TC5-S03-01 | Check-in vé hợp lệ | Đức Hiếu | `f12d9af` | API: eligibility 200, Stop lên Nước Ngầm; check-in 200; vé 1 CheckedIn có Staff và giờ, vé 2 vẫn Valid; audit 1/0. UI (Katalon KAT-S03-01 trên bản nộp): chọn chuyến → nhập mã vé → thẻ xem lại đúng hành khách, ghế, Điểm lên → Xác nhận → "Đã check-in" | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/); [katalon/](evidence/pa5-final/katalon/) |
| TC5-S03-02 | Vé không đủ điều kiện check-in | Đức Hiếu | `f12d9af` | API: đã check-in → 409 ALREADY_CHECKED_IN kèm checkedInAt; Trip khác → 422 WRONG_TRIP; mã không tồn tại → 404; vé hủy → 409 TICKET_NOT_VALID; Trip Completed → 409 TRIP_NOT_ACTIVE; Booking có vé đổi sang Pending (DB thử) → 409 BOOKING_NOT_CONFIRMED; Trip đổi Cancelled, vé vẫn Valid (DB thử) → 409 TRIP_NOT_ACTIVE; gửi xác nhận cho 2 vé này cũng 409, vé vẫn Valid, 0 audit. UI (Katalon KAT-S03-02/03): "Vé đã được check-in", "Vé đã bị hủy", "Không tìm thấy vé", không có nút xác nhận | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/); [closeout/](evidence/pa5-final/closeout/); [katalon/](evidence/pa5-final/katalon/) |
| TC5-S03-03 | Check-in sau khi Trip đã khởi hành | Đức Hiếu | `f12d9af` | Trip Departed qua S04 (giờ chuyến lùi trong DB thử); vé lên Stop đầu → 409 FIRST_STOP_AFTER_DEPARTURE; vé lên Stop giữa → 200 | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/) |
| TC5-S03-04 | Check-in đồng thời và tranh chấp với hủy vé | Đức Hiếu | `f12d9af` | 2 Staff xác nhận cùng lúc → 200 và 409 ALREADY_CHECKED_IN, audit 1; xem eligibility rồi Passenger hủy (P10) → lưu 409 TICKET_NOT_VALID, audit 0; reviewedBoardingStopId khác → 422 BOARDING_STOP_MISMATCH, vé vẫn Valid | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/) |
| TC5-S03-05 | Thiếu CSRF, hết phiên, Staff từ chối xác nhận | Đức Hiếu | `f12d9af` | POST thiếu CSRF → 403 CSRF_INVALID; phiên quá 15 phút giữa xem và lưu → 403, client lấy token mới gửi lại → 401; vé vẫn Valid, audit 0; Staff chỉ xem không xác nhận → vé không đổi | Pass | Đinh Đức Hiếu | 21/12/2026 | [s02s03/](evidence/pa5-final/s02s03/) |
| TC5-C01-01 | C01 với vé hợp lệ trả Stop lên, không ghi DB | Đức Hiếu | `f12d9af` | Vé hợp lệ, gọi C01 2 lần → 200/200, eligible, Stop lên Nước Ngầm; hash vé/Booking/audit trước = sau | Pass | Đinh Đức Hiếu | 21/12/2026 | [c01/](evidence/pa5-final/c01/) |
| TC5-C01-02 | C01 với vé không đủ điều kiện trả lý do, không ghi DB | Đức Hiếu | `f12d9af` | Vé đã check-in → 409 ALREADY_CHECKED_IN; vé đã hủy → 409 TICKET_NOT_VALID; vé Trip khác → 422 WRONG_TRIP; lần gọi thứ 2 giống lần 1; hash vé/Booking/audit trước = sau | Pass | Đinh Đức Hiếu | 21/12/2026 | [c01/](evidence/pa5-final/c01/) |
| TC5-C01-03 | C01 chỉ dành cho Staff, không lộ dữ liệu vé | Đức Hiếu | `f12d9af` | Passenger chủ vé 403 ACCESS_DENIED, Admin 403, chưa đăng nhập 401 UNAUTHENTICATED, không lộ Stop lên hay tên hành khách; Staff cùng vé → 200; hash vé/Booking/audit trước = sau | Pass | Đinh Đức Hiếu | 21/12/2026 | [c01/](evidence/pa5-final/c01/) |
| TC5-S04-01 | Hủy chuyến kèm lý do | Trung Hiếu | `f12d9af` | API: Trip có Booking Pending + Confirmed (1 vé CheckedIn) → hủy 200; Trip, Booking, vé Cancelled; 0 allocation; hoàn 100% = 160.000; lịch sử có Staff, giờ, lý do. UI: #staff-trip-status chọn TRP-000004 có Booking đã trả → hủy kèm lý do → "Đã hủy chuyến… hoàn 100%"; DB Trip Cancelled, Booking và vé Cancelled, refund Pending 230.000 | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [s04-01-cancel-form.jpg](evidence/pa5-final/ui/s04-01-cancel-form.jpg); [s04-01-trip-cancelled.jpg](evidence/pa5-final/ui/s04-01-trip-cancelled.jpg); [s04-01-db-after.txt](evidence/pa5-final/ui/s04-01-db-after.txt) |
| TC5-S04-02 | Chuyển trạng thái chuyến không hợp lệ | Trung Hiếu | `f12d9af` | Hủy không lý do → 422 CANCELLATION_REASON_REQUIRED; Departed trước giờ → 422 DEPARTURE_TOO_EARLY; reviewedStatus cũ → 409 STATUS_CHANGED; chuyển trạng thái ngược → 422 INVALID_TRANSITION; trạng thái và lịch sử không đổi | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/) |
| TC5-S04-03 | Hủy chuyến lặp và thanh toán đến muộn | Trung Hiếu | `f12d9af` | Gửi lại cùng operationId → 200, vẫn 1 yêu cầu hoàn; IPN thành công đến sau khi hủy → 00: Booking Cancelled, 0 vé, đối soát UNSERVED_PAYMENT | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/) |
| TC5-A01-01 | Tạo xe theo 4 mẫu ghế | Phương | `f12d9af` | API: 4 mẫu → 201 với 29/45/16/34 ghế, mỗi xe layout và ID ghế riêng; ẩn danh 401, Passenger 403. UI: tạo xe mẫu SLEEPER_34 → 34 ghế, hiện sơ đồ | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [a01-01-vehicle-created-34.jpg](evidence/pa5-final/ui/a01-01-vehicle-created-34.jpg) |
| TC5-A01-02 | Tạo xe trùng/thiếu dữ liệu bị từ chối | Phương | `f12d9af` | Trùng biển số (khác hoa/thường, khoảng trắng) → 409 VEHICLE_LICENSE_PLATE_CONFLICT; gửi sức chứa → 400 INVALID_REQUEST; mẫu lạ → 422 INVALID_VEHICLE_TEMPLATE; không ghi gì | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-A01-03 | Bảo vệ xe đã gán chuyến | Phương | `f12d9af` | Xe đã gán: PATCH cấu trúc 409 VEHICLE_LAYOUT_IMMUTABLE, DELETE 409 VEHICLE_REFERENCED; vô hiệu 200, layout giữ nguyên; hold mới → 409 TRIP_NOT_BOOKABLE; Booking cũ vẫn Pending; xóa xe chưa dùng → 204 | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-A02-01 | Tạo Route với các Stop theo thứ tự | Phương | `f12d9af` | API: 2 Stop 201, Route 201, thứ tự [0, 1]. UI: tạo 2 Stop và Route → "Đã lưu tuyến.", thứ tự đúng. Ghi nhận: form tạo không reset sau khi lưu (B5-01) | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [a02-01-route-created-form-not-reset.jpg](evidence/pa5-final/ui/a02-01-route-created-form-not-reset.jpg); bug B5-01 |
| TC5-A02-02 | Route không hợp lệ bị từ chối | Phương | `f12d9af` | API: Route 1 Stop / Stop lặp → 422 INVALID_STOPIDS; trùng mã → 409 ROUTE_CODE_CONFLICT. UI chặn trùng mã nhưng hiện thông báo tiếng Anh ở đầu trang (B5-02) | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/); [a02-dup-route-english-message.jpg](evidence/pa5-final/ui/a02-dup-route-english-message.jpg); bug B5-02 |
| TC5-A02-03 | Route đã được Trip dùng bị khóa sửa/xóa | Phương | `f12d9af` | Route đã có Trip: đổi thứ tự → 409 ROUTE_ALREADY_ASSIGNED; xóa → 409 ROUTE_ALREADY_ASSIGNED | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-A02-04 | Stop đã dùng chỉ đổi được trạng thái | Phương | `f12d9af` | Stop đã dùng (everUsed=true): đổi tên → 409 STOP_ALREADY_USED; xóa → 409; đặt inactive → 200 | Pass | Đinh Đức Hiếu | 21/12/2026 | [main/](evidence/pa5-final/main/) |
| TC5-A03-01 | Xem trước và tạo lịch 30 ngày | Phương | `f12d9af` | API: Schedule 201; preview 30 ngày → 200, không ghi Trip; xác nhận → 201, 30 Trip; giá Stop0 → Stop3 = 150.000 = tổng leg. UI: Schedule tuyến QA T2–T6 07:15 → xem trước 5 chuyến 28/12–01/01, DB vẫn 6 Trip; xác nhận → "Đã tạo chuyến.", DB thêm 5 Trip Scheduled giá 95.000 | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [a03-01-preview-5-trips.jpg](evidence/pa5-final/ui/a03-01-preview-5-trips.jpg); [a03-01-confirm-created.jpg](evidence/pa5-final/ui/a03-01-confirm-created.jpg); [a03-01-db-after.txt](evidence/pa5-final/ui/a03-01-db-after.txt) |
| TC5-A03-02 | Lịch không hợp lệ bị từ chối toàn bộ | Phương | `f12d9af` | 31 ngày / giá âm / thiếu giá / giờ Stop không tăng → 422 INVALID_A03_INPUT; tạo lặp → 409 DUPLICATE_GENERATION; xe trùng khung giờ với Schedule khác → 409 VEHICLE_TIME_CONFLICT, cả khi chỉ ngày sau chồng giờ; số Trip 8 → 8, không tạo một phần; đối chứng 14:00 → 201 | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [a03/](evidence/pa5-final/a03/) |
| TC5-A03-03 | Trip có Hold/Booking được bảo vệ khi sửa | Phương | `f12d9af` | Hold còn hiệu lực chặn đổi giờ (409 TRIP_PROTECTED); Hold hết hạn không chặn; sửa Schedule không đổi Trip đã sinh. Trip có Booking Confirmed: đổi xe / Route → 409 TRIP_HAS_BOOKING_HISTORY, đổi giá / giờ → 409 TRIP_PROTECTED, Trip và Booking giữ nguyên. Trip trống: đổi xe, giá → 200. Giữ ghế song song với đổi giá → đúng một bên thành công | Pass | Đinh Đức Hiếu | 21/12/2026 | [round2/](evidence/pa5-final/round2/); [a03/](evidence/pa5-final/a03/) |
| TC5-A04-01 | Tổng quan Booking khớp DB | Trung Hiếu | `f12d9af` | API: overview 200 no-store, số Booking, vé Valid/CheckedIn/Cancelled, tiền đã xác minh, cần đối soát khớp DB; lọc và chi tiết đúng. UI #admin-bookings: 6 số liệu = DB (10 Booking; vé 1/1/5; 1.555.000 ₫; đối soát 0); chi tiết Booking hủy tách Thanh toán / Đối soát / Hoàn tiền (477.000 ₫ Đang chờ). Ghi nhận: lý do hoàn hiện enum (B5-03), ghế liệt kê ngược thứ tự (B5-04) | Pass | Đinh Đức Hiếu | 21/12/2026 | [a04/](evidence/pa5-final/a04/); [a04-01-overview-detail-final.jpg](evidence/pa5-final/ui/a04-01-overview-detail-final.jpg); [a04-01-db-check.txt](evidence/pa5-final/ui/a04-01-db-check.txt); bug B5-03, B5-04 |
| TC5-A04-02 | A04 chỉ đọc | Trung Hiếu | `f12d9af` | Admin PUT/PATCH/DELETE booking và POST booking → 405; cancel/seats/payments approve/refunds → 404; hash booking/ticket/payment_attempt/refund/booking_seat trước = sau; UI không có nút sửa, hủy, duyệt, hoàn | Pass | Đinh Đức Hiếu | 21/12/2026 | [a04/](evidence/pa5-final/a04/) |
| TC5-A04-03 | Staff/Passenger không xem được tổng quan | Trung Hiếu | `f12d9af` | Staff, Passenger gọi overview/list/detail → 403 ACCESS_DENIED; chưa đăng nhập → 401; body không có dữ liệu Booking | Pass | Đinh Đức Hiếu | 21/12/2026 | [a04/](evidence/pa5-final/a04/) |

## 5. Ca cần duyệt: Pass có giới hạn phạm vi

Danh sách để Trung Hiếu duyệt trước khi nộp: các ca Pass nhưng có một phần Expected không chạy được trên runtime, ghi rõ phần đó và minh chứng thay thế.

| ID | Status | Phần chưa xác minh | Lý do | Người xử lý tiếp |
|---|---|---|---|---|
| TC5-P09-01 | Pass | VNPay tự gọi IPN server-to-server: IPN URL của merchant trỏ tunnel ngrok của nhóm, tunnel không chạy trên máy QA nên QA chuyển tiếp nguyên query do VNPay ký (không ký lại, không sửa) | Thanh toán, chữ ký, mã giao dịch là thật từ VNPay Sandbox; querydr Sandbox trả 99 nên không đối soát tự động được | Trung Hiếu duyệt; Huy bật tunnel nếu cần xem VNPay tự gọi IPN |
| TC5-P12-03 | Pass | Nhánh "FAQ lỗi": FAQ là bộ cố định trong mã (StaticApprovedFaqRepository) nên không làm lỗi được trên runtime; nhánh này có unit test CustomerSupportServiceTest.a7… | Phần câu hỏi ngoài FAQ đã chạy với Gemini thật | Trung Hiếu duyệt |

## 6. Lỗi

Lượt 5 không có ca Fail. Bốn lỗi giao diện mức Low phát hiện trong lúc chạy các ca Pass (Expected của ca vẫn đạt), ghi ở mục 2 của `pa5-test-report.md` và sheet Bug report. Lỗi PA4 B01–B03 đã sửa ở PR #20, hồi quy lượt 5 Pass.
