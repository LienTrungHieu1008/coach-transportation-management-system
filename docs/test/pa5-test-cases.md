# PA5 — Bộ ca kiểm thử và theo dõi lỗi (CTMS-34)

**Người soạn/theo dõi:** Đinh Đức Hiếu · **Ngày:** 01/12/2026, cập nhật 17/12/2026 · **Phiên bản:** 0.3 (0.2 sửa theo review PR #26; 0.3 chạy các UC merge ngày 16–17/12)

Phạm vi: 20 UC mục tiêu PA5 (P01–P12, S01–S04, A01–A04) và C01 trong S03, theo `pa/PA5/C1_DECISIONS.md`.
Nguồn Expected: UC 1.8 (BR và thiết kế nghiệm thu TC-01…TC-53), C1 PA5. Đây là **ca thiết kế, chưa chạy**;
mỗi owner rà Expected của UC mình trước **08/12**, chạy trên bản tích hợp và ghi kết quả trước **10/12**,
retest/chốt **11/12** (mốc CTMS-34).

## 1. Quy ước

| Cột | Ý nghĩa |
|---|---|
| ID | `TC5-<UC>-<số>`; ca hồi quy PA4 giữ ID cũ (`TC-P04-01`…) |
| Loại | `N` luồng chính · `B` biên · `E` lỗi/ngoại lệ · `S` quyền/bảo mật · `C` đồng thời |
| Mức | `UI`, `API`, `UI+API`, `DB`, `IT` (test tự động) |
| Owner | Người sửa khi ca Fail; owner UC cũng là người chạy ca của mình (CTMS-34) |
| Dữ liệu | `PA5` = seed `pa5_trip_demo.sql` (PR #24, D = ngày mai giờ VN khi seed); `PA4` = fixture A/B/C; `P09` = vé phát thật do Huy bàn giao trước 12:00 05/12 |

Ghi kết quả ở bảng mục 4: **Actual Result, Status (Pass/Fail/Blocked/Not Run), Tester, Tested Date, Evidence/Bug**.
Ca Fail phải có ticket lỗi Jira (`[BUG][<UC>] …`, link vào ticket UC và CTMS-34) rồi retest trên commit sửa.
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
S01 3 · S02 4 · S03 5 + C01 1 · S04 3 · A01 3 · A02 4 · A03 3 · A04 3 = **70 ca** cho 20 UC (mỗi UC ≥ 3).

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

## 4. Bảng theo dõi kết quả

Mỗi ca một dòng. `Pass (API)` = chạy qua API thật trên bản tích hợp, phần giao diện ghi trong Expected chưa kiểm tay.
`Blocked` = UC chưa có trên `main` hoặc môi trường QA thiếu điều kiện bắt buộc, ghi rõ phụ thuộc. Lượt 1: `main` `02d525e`, 16/12/2026, stack Compose dùng một lần,
fixture PA4 + Booking + PA5; tài khoản tạo qua API đăng ký P01, role Staff/Administrator gán trực tiếp trong DB thử vì
sản phẩm không có màn hình cấp role. Runner và log: `docs/test/evidence/pa5-tc5-main/`. Tổng hợp ở
`docs/test/pa5-test-report.md` (CTMS-35, PR #57). Lỗi mới: chưa có.

Lượt 2: `main` `4a5a067`, 17/12/2026, chạy các UC vừa merge (P06 #40, P09 #39, P10 #41, P11 #45, S04 #52, A03 #55).
Stack dùng một lần bật `VNPAY_ENABLED=true` với mã TMN và secret **chỉ dùng cho QA**; IPN/return được giả lập bằng
chữ ký HMAC như `PaymentWorkflowIT`, không đi qua merchant VNPay Sandbox thật. Một số tiền điều kiện (giờ chuyến gần mốc
12 giờ, vé CheckedIn, giá 100.005, Hold đã hết hạn) đặt trực tiếp trong DB thử và đã ghi ở Actual. Trước lượt 2 đã chạy
lại trên `4a5a067`: hồi quy 41/41 Pass và 22 ca lượt 1 Pass (`regression-run-log.txt`, `cases-run-log.txt`). Runner và
log: `docs/test/evidence/pa5-tc5-round2/`; `runner-attempts/` giữ 4 lần chạy trước khi sửa lỗi của chính runner
(sai UUID Route, gửi lại IPN chưa đúng bản cũ, ràng buộc thời gian Hold), không phải lỗi sản phẩm.
`Pass (một phần)` = phần đã chạy đạt Expected, phần ghi **Chưa chạy** còn mở; chưa tính là hoàn tất.
Dòng `16/16 Pass` trong `round2-run-log.txt` là tổng kết của runner, không phải kết quả QA. Kết quả QA lượt 2 theo bảng
dưới đây: 11 ca đạt trong phạm vi đã chạy (6 Pass + 5 Pass (API)) và 5 ca Pass (một phần). Runner ghi `Pass` cho P06-03 và
A03-02 vì không chạy phần còn mở; đối chiếu chi tiết ở `docs/test/evidence/pa5-tc5-round2/README.md`.

Lượt 3: `main` `f2850f9`, 18/12/2026, chạy S01 (#35) và P12 (#47) vừa merge. Stack dùng một lần như lượt 2, không có
`GEMINI_API_KEY`. Vé phát qua P09 thật (IPN ký HMAC giả lập); một vé CheckedIn và giờ Trip được đặt trong DB thử vì S03
chưa có trên `main`. Runner tổng kết 5/5 đạt trong phạm vi đã chạy; kết quả QA theo bảng: 3 Pass, 1 Pass (API), 1 Pass
(một phần). TC5-P12-01/03 vẫn Blocked vì cần provider phân loại câu hỏi tự do. Runner và log:
`docs/test/evidence/pa5-tc5-round3/`; `runner-attempts/` giữ 1 lần chạy hỏng do mã TMN thử bị dính ký tự xuống dòng
Windows (lỗi môi trường của runner, không phải lỗi sản phẩm).

Lượt 4: 19/12/2026, chạy S02/S03/C01 (#27) và A04 (#59) sau khi merge. Backend là `main` `802b3ac`; giao diện S02/S03
là nhánh `CTMS-30-31-s02-s03-ui` commit `7f83bf8` (chỉ thêm `src/frontend/`, cùng PR với bảng này, nên khi PR merge thì
`main` chứa đúng mã đã kiểm). Stack Compose dùng một lần `team11-qa-ui`, cùng cấu hình VNPay thử như lượt 2. Runner API
10/10 và 3/3 đạt trong phạm vi đã chạy; phần UI chạy tay trong trình duyệt và bằng Katalon (8/8 Passed trên cùng stack).
Kết quả QA theo bảng: 12 Pass, 1 Pass (một phần) (S03-02). Không phát hiện lỗi mới. Runner, log, ảnh và snapshot DB:
`docs/test/evidence/pa5-s02-s03-ui/`, `pa5-a04/`, `pa5-katalon-8/`.

**Tổng: 70 ca — Pass: 36, Pass (API): 23, Pass (một phần): 7, Blocked: 4, Fail: 0.**

| ID | Owner | Commit chạy | Actual Result | Status | Tester | Tested Date | Evidence / Bug |
|---|---|---|---|---|---|---|---|
| TC5-P01-01 | Trung Hiếu | `02d525e` | register 201; DB ['PASSENGER', 'ACTIVE', '$2a$']; no session created (GET session 401) | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P01-02 | Trung Hiếu | `02d525e` | 409 EMAIL_ALREADY_REGISTERED; original account unchanged | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P01-03 | Trung Hiếu | `02d525e` | invalid inputs [(400, 'INVALID_REGISTRATION_INPUT', ['fullName']), (400, 'INVALID_REGISTRATION_INPUT', ['confirmPassword']), (400, 'INVALID_REGISTRATION_INPUT', ['email'])]; accounts created by invalid inputs=0; body with role=ADMINISTRATOR → 201, role stored=PASSENGER | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P02-01 | Trung Hiếu | `02d525e` | session restore [(200, 'PASSENGER'), (200, 'STAFF'), (200, 'ADMINISTRATOR')] | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P02-02 | Trung Hiếu | `02d525e` | wrong pw / unknown email / DISABLED → [(401, 'LOGIN_FAILED'), (401, 'LOGIN_FAILED'), (401, 'LOGIN_FAILED')] (same code, no disclosure) | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P02-03 | Trung Hiếu | `02d525e` | 5 wrong → [401, 401, 401, 401, 429]; correct password during restriction → 429 Retry-After=300; after restriction → 200; next wrong after success → 401 (counter reset, not locked) | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P02-04 | Trung Hiếu | `02d525e` | Passenger idle 29:55 → 200, 30:01 → 401; Staff idle 14:55 → 200, 15:01 → 401 (one session per boundary) | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P03-01 | Trung Hiếu | `02d525e` | logout 204; replay old cookie GET session 401 | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P03-02 | Trung Hiếu | `02d525e` | before logout Pending/2026-12-16 15:22:55.058176+00; after re-login Pending/2026-12-16 15:22:55.058176+00; no new hold | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P03-03 | Trung Hiếu | `02d525e` | POST with old cookie+CSRF → 403 CSRF_INVALID | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P04-01 | Phương | `02d525e` | 200, 4 chuyến 501–504, giá 225.000/210.000/325.000/265.000, nhãn DEMO ONLY | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P04-02 | Phương | `02d525e` | Ngày D: 501–503; D+1: chỉ 504 lên 00:30, cutoff D 22:00 | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P04-03 | Phương | `02d525e` | 422 `INVALID_SEGMENT`; thông báo UI tiếng Việt kiểm bằng Katalon KAT-P04-03 (dữ liệu PA4) | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P04-04 | Phương | `02d525e` | Trip Cancelled/Departed/Completed bị loại; thiếu fare → 503 `TRIP_DATA_UNAVAILABLE`. Đúng mốc cutoff chỉ có test tự động trong CI | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P05-01 | Phương | `02d525e` | 200, 4 Stop, leg 70.000/55.000/100.000, tổng 225.000, `allowed=true` | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P05-02 | Phương | `02d525e` | Lên D+1 00:30, giá 185.000, `bookingClosesAt` D 22:00 | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P05-03 | Phương | `02d525e` | Trip lạ 404 `TRIP_NOT_FOUND`; đảo Segment 422 `INVALID_SEGMENT` | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P05-04 | Phương | `02d525e` | `description=null`; thiếu fare B→C → `allowed=false` + `ESSENTIAL_DATA_INCOMPLETE`, giá A→B vẫn 100.000; Trip không Scheduled → `TRIP_NOT_SCHEDULED` | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P07-01 | Huy | `02d525e` | Sức chứa 29/45/16/34, 124 ID ghế khác nhau; giao diện 2 tầng giường chưa kiểm | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P07-02 | Huy | `02d525e` | hold Stop0→1 on seat S01: Stop0→1 UNAVAILABLE, Stop1→2 FREE | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P07-03 | Huy | `02d525e` | Fixture PA4: hold B2 UNAVAILABLE có `expiresAt` trước hạn, FREE sau hạn (cleanup tắt). Chu kỳ refresh UI chưa đo | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-regression-main/` (PR #57) và `pa5-tc5-main/regression-*` |
| TC5-P06-01 | Huy | `4a5a067` | list 200; detail 200: 2 ghế S01/S02, 2 mã vé khác nhau, tên hành khách, giá 70.000/ghế; Booking/Payment/Ticket = Confirmed/Succeeded/Valid tách riêng; không có dữ liệu VNPay trong response | Pass (API) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P06-02 | Huy | `4a5a067` | Y đọc Booking của X → 404 BOOKING_INACCESSIBLE; Booking không tồn tại → 404 BOOKING_INACCESSIBLE (giống hệt, không lộ mã Booking) | Pass | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P06-03 | Huy | `4a5a067` | lịch sử rỗng → 200 items=[]; Booking đã hủy có Payment Succeeded đến muộn: 0 vé dùng được. **Chưa chạy:** trạng thái lỗi đọc dữ liệu và phần giao diện | Pass (một phần) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P08-01 | Huy | `02d525e` | preview 200 total=140000 DB unchanged=True; confirm 201 Pending BK-1232A5502ACB4631B0DE3C0C7A7272CE expiresAt-serverTime=10m:True; P07 seats 1,2 UNAVAILABLE | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P08-02 | Huy | `02d525e` | {'0 ghế': (422, 'INVALID_SELECTION'), '7 ghế': (422, 'INVALID_SELECTION'), 'trùng ghế': (422, 'INVALID_SELECTION'), 'thiếu tên': (422, 'INVALID_SELECTION'), 'ghế xe khác (502)': (422, 'SEAT_NOT_IN_LAYOUT')}; anonymous 401; Staff 403; no Booking/hold written | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P08-03 | Huy | `02d525e` | concurrent same seat Stop0→2: [(201, 'created'), (409, 'SEAT_CONFLICT')]; stale expectedTotal → 409 PRICE_CHANGED | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P08-04 | Huy | `02d525e` | resend same key/body → 201 same bookingId=True same expiresAt=True; DB bookings=1; same key other body → 409 IDEMPOTENCY_CONFLICT | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-P09-01 | Huy | `4a5a067` | attempt 201, checkout về host Sandbox; IPN thành công **giả lập** (ký HMAC bằng secret thử của stack QA, không qua merchant Sandbox thật) → 00; Booking Confirmed, Payment Succeeded, đúng 2 vé Valid; return URL chỉ trả CHECK_PAYMENT_STATUS, không phát thêm vé | Pass (API) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P09-02 | Huy | `4a5a067` | gửi lại đúng IPN cũ → 02; IPN thành công khác mã giao dịch cùng lượt → 00 nhưng vẫn đúng 2 vé cũ; sai chữ ký → 97; sai số tiền → 04; return URL giả chữ ký → 400; Booking khác vẫn Pending, 0 vé | Pass | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P09-03 | Huy | `4a5a067` | Booking Pending bị hủy rồi IPN thành công đến muộn → 00: Booking Cancelled, 0 vé, đối soát UNSERVED_PAYMENT; tạo lượt song song → 409 (chỉ 1 Pending); 3 lượt thất bại rồi lượt 4 → 409 PAYMENT_ATTEMPTS_EXHAUSTED | Pass | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P10-01 | Huy | `4a5a067` | Booking đã trả 70.000 (seed PA5, không phải 300.000), còn ~19 giờ: preview hoàn 63.000, phí 7.000 (cùng tỉ lệ 90/10); hủy 200 → Cancelled, Refund Pending; ghế FREE; vé Cancelled | Pass (API) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P10-02 | Huy | `4a5a067` | giờ chuyến lùi trong DB thử: còn 12:02 → eligible; còn 11:58 → không eligible CANCELLATION_CUTOFF_PASSED, hủy → 409 CANCELLATION_NOT_ALLOWED; Booking có vé CheckedIn (đặt trong DB thử) → TICKET_ALREADY_CHECKED_IN. **Chưa chạy:** đúng mốc 12:00:00/11:59:59 (cần đồng hồ điều khiển được) | Pass (một phần) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P10-03 | Huy | `4a5a067` | leg fare 100.005 đặt trong DB thử: preview hoàn 90.005, phí 10.000; hủy 200, hủy lặp 200 Cancelled; refund_request = 1 dòng, 90.005 | Pass | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P11-01 | Hoàng | | | Blocked | | | P11 đã merge (#45) nhưng môi trường QA không có `GEMINI_API_KEY`; ca cần provider thật trả kết quả |
| TC5-P11-02 | Hoàng | | | Blocked | | | P11 đã merge (#45) nhưng môi trường QA không có `GEMINI_API_KEY`; ca cần provider thật trả kết quả |
| TC5-P11-03 | Hoàng | `4a5a067` | không có GEMINI_API_KEY: câu hợp lệ → 503 AI_SERVICE_UNAVAILABLE ngay (<1 giây), gợi ý UC-P04; câu có email/SĐT → 422 AI_UNSAFE_INPUT (chặn trước khi gửi provider); 6 yêu cầu/phút → [503, 422, 503, 503, 503, 429]. **Chưa chạy:** timeout >10 giây với provider thật, kiểm payload thật gửi Gemini | Pass (một phần) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-P12-01 | Hoàng | | | Blocked | | | P12 đã merge (#47) nhưng môi trường QA không có `GEMINI_API_KEY`; câu hỏi tự do cần provider phân loại (lượt 3 quan sát: 503 AI_SERVICE_UNAVAILABLE, gợi ý UC-P04) |
| TC5-P12-02 | Hoàng | `f2850f9` | ẩn danh hỏi Booking của X → 401 AI_LOGIN_REQUIRED; Y hỏi Booking của X → 404 AI_BOOKING_INACCESSIBLE, giống hệt mã không tồn tại; Staff → 403 ACCESS_DENIED; X nhờ AI "Hủy vé này giúp tôi" → 200 Fallback ACTION_NOT_ALLOWED; không response nào lộ mã/facts Booking cho người không sở hữu; Booking/vé không đổi (Confirmed, 2 vé Valid) | Pass | Đinh Đức Hiếu | 18/12/2026 | `docs/test/evidence/pa5-tc5-round3/` |
| TC5-P12-03 | Hoàng | | | Blocked | | | P12 đã merge (#47) nhưng môi trường QA không có `GEMINI_API_KEY`; câu hỏi tự do cần provider phân loại (lượt 3 quan sát: 503 AI_SERVICE_UNAVAILABLE, gợi ý UC-P04); không tạo được lỗi FAQ trên stack chạy thật |
| TC5-P12-04 | Hoàng | `f2850f9` | Booking P09 thật của X trên T503; T503 lùi giờ trong DB thử, Staff đổi Departed → Completed qua API (200/200); X hỏi kèm mã Booking → 200 Success, nguồn BOOKING_QUERY_PORT, facts đúng Booking của X (tuyến, điểm lên/xuống, giờ snapshot); stack không có `GEMINI_API_KEY` vẫn trả 200 → nhánh này không gọi Gemini, facts không rời backend | Pass (API) | Đinh Đức Hiếu | 18/12/2026 | `docs/test/evidence/pa5-tc5-round3/` |
| TC5-S01-01 | Phương | `f2850f9` | không truyền ngày → 200, mặc định hôm nay giờ VN; sắp theo giờ đi (T502 +1h trước T501 +2h, giờ lùi trong DB thử); T501: vé P09 thật 2 Valid + 1 CheckedIn (đặt trong DB thử vì S03 chưa có trên main) + 2 Cancelled qua P10 → đã phát 3, đã check-in 1; T502 không vé → 0/0 với `ticketStatisticsAvailable=true` (0 thật); Cache-Control no-store. Lượt 4 (19/12, `802b3ac` + UI `7f83bf8`): giao diện S01 chọn Trip T501 → tab Soát vé mở sẵn đúng Trip. **Chưa chạy:** nguồn vé không đọc được (`ticketStatisticsAvailable=false`) | Pass (một phần) | Đinh Đức Hiếu | 18/12/2026, 19/12/2026 | `docs/test/evidence/pa5-tc5-round3/`; `docs/test/evidence/pa5-s02-s03-ui/` |
| TC5-S01-02 | Phương | `f2850f9` | 7 ngày → 200; 8 ngày → 422 INVALID_DATE_RANGE; fromDate sau toDate → 422 INVALID_DATE_RANGE; ngày sai 2026-02-30 → 400 INVALID_REQUEST; chỉ có fromDate → 400; tham số lạ → 400 | Pass | Đinh Đức Hiếu | 18/12/2026 | `docs/test/evidence/pa5-tc5-round3/` |
| TC5-S01-03 | Phương | `f2850f9` | Passenger → 403 ACCESS_DENIED; chưa đăng nhập → 401 UNAUTHENTICATED; không có dữ liệu chuyến trong response | Pass | Đinh Đức Hiếu | 18/12/2026 | `docs/test/evidence/pa5-tc5-round3/` |
| TC5-S02-01 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | API: mã Booking chữ thường → 200, mã vé chữ thường → 200, cùng Booking; Confirmed, Payment Succeeded, Segment Nước Ngầm → Ninh Bình, 2 vé S01/S02 Valid; không có email/mật khẩu/dữ liệu VNPay. UI: nhập `bk-…` chữ thường → 1 kết quả tự chọn, hiện người liên hệ, SĐT, giờ lên 06:00 20/12/2026 (giờ VN), Điểm lên/xuống, chip Đã xác nhận/Đã thanh toán, bảng vé S14/S15 Hợp lệ; tra mã vé chữ thường ra cùng Booking; không hiện email hay dữ liệu VNPay | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` (ảnh `s02-01-*`, log runner) |
| TC5-S02-02 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | API: SĐT `0912 345-678` → 200, 2 Booking riêng, giờ lên tăng dần; vé vẫn Valid. UI: `0915 001-540` → 2 thẻ Booking theo giờ lên (06:00 20/12, 00:30 21/12), thông báo có nhiều Booking khớp, không thẻ nào được tự chọn, không có nút check-in trước khi Staff chọn | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` (ảnh `s02-02-*`) |
| TC5-S02-03 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | không khóa / 2 khóa → 400 INVALID_REQUEST [lookup]; SĐT 5 số → 400 [contactPhone]; mã ký tự lạ → 400 [ticketCode]; tham số lạ → 400 [email]; mã không tồn tại → 200 items=[]. UI chặn ô trống/sai định dạng trước khi gọi API (test FE) | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` |
| TC5-S02-04 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | API: Passenger 403, Admin 403, chưa đăng nhập 401; Staff trước 15 phút 200, sau 15 phút (lùi `last_access_time` trong DB thử) 401; không lộ bản ghi. UI: rời màn hình rồi quay lại → kết quả đã xóa; đăng xuất → không còn dữ liệu, Back hiện trang 401; Admin mở #staff-checkin → thông báo cần tài khoản Staff, không gọi API | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` |
| TC5-S03-01 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | API: eligibility 200 Stop lên Nước Ngầm; check-in 200; vé 1 CheckedIn có Staff + giờ, vé 2 Valid; audit 1/0. UI: S02 → Soát vé → thẻ xem lại (hành khách, ghế lớn, Điểm lên đối chiếu, giờ VN) → Xác nhận → "Đã check-in … lúc 16:48:38"; DB: chỉ vé 1 CheckedIn bởi Staff này, 1 audit, vé 2 Valid. Katalon KAT-S03-01 Passed | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` (`ui-s03-01-db-*.txt`, ảnh `s03-01-*`); `docs/test/evidence/pa5-katalon-8/` |
| TC5-S03-02 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | API: đã check-in → 409 ALREADY_CHECKED_IN kèm checkedInAt; Trip khác → 422 WRONG_TRIP; mã không tồn tại → 404; vé hủy → 409 TICKET_NOT_VALID; Trip Completed (qua S04, giờ lùi trong DB thử) → 409 TRIP_NOT_ACTIVE. UI + Katalon KAT-S03-02/03: vé đã check-in (mã chữ thường) → "Vé này đã check-in lúc …. Không ghi nhận lần thứ hai.", không có nút xác nhận; vé đã hủy → "Vé đã bị hủy"; mã lạ → "Không tìm thấy vé"; vé T504 khi chọn T501 → "Vé không thuộc chuyến đã chọn". **Chưa chạy:** Booking Pending có vé và Trip Cancelled còn vé Valid (xem mục 5) | Pass (một phần) | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/`; `docs/test/evidence/pa5-katalon-8/` |
| TC5-S03-03 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | Trip Departed qua S04 → 200 (giờ chuyến lùi trong DB thử); vé lên Stop đầu → 409 FIRST_STOP_AFTER_DEPARTURE; vé lên Stop giữa → 200 | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` |
| TC5-S03-04 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | 2 Staff xác nhận cùng lúc → 200 và 409 ALREADY_CHECKED_IN, audit 1; xem eligibility rồi Passenger hủy (P10) → lưu 409 TICKET_NOT_VALID, audit 0; reviewedBoardingStopId khác → 422 BOARDING_STOP_MISMATCH, vé vẫn Valid | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` |
| TC5-S03-05 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | POST thiếu CSRF → 403 CSRF_INVALID; phiên quá 15 phút giữa xem và lưu → 403 CSRF_INVALID, client lấy token mới gửi lại → 401 (hành vi đã ghi ở hợp đồng #27); vé vẫn Valid, audit 0. UI A5: chọn vé từ mã đặt chỗ (A7) → "Không xác nhận" → "Đã bỏ qua vé … Vé giữ nguyên trạng thái"; DB không đổi | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` (`ui-s03-after-decline-db.txt`) |
| TC5-C01-01 | Đức Hiếu | `802b3ac` + UI `7f83bf8` | eligibility 2 lần → 200/200, eligible, Stop lên Nước Ngầm; hash ticket/booking/audit trước = sau | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-s02-s03-ui/` |
| TC5-S04-01 | Trung Hiếu | `4a5a067` | Trip có Booking Pending + Confirmed (1 vé CheckedIn đặt trong DB thử), Staff hủy kèm lý do → 200; Trip Cancelled; mọi Booking và vé Cancelled; 0 allocation còn hiệu lực; 1 yêu cầu hoàn 160.000 = 100% đã trả; lịch sử trạng thái có Staff, giờ, lý do | Pass (API) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-S04-02 | Trung Hiếu | `4a5a067` | hủy không lý do → 422 CANCELLATION_REASON_REQUIRED; Departed trước giờ → 422 DEPARTURE_TOO_EARLY; Completed→Scheduled → 422 INVALID_TRANSITION (Trip lùi giờ trong DB thử, đi Departed→Completed qua API); reviewedStatus cũ → 409 STATUS_CHANGED; Passenger → 403; trạng thái và lịch sử không đổi | Pass | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-S04-03 | Trung Hiếu | `4a5a067` | gửi lại cùng operationId → 200, vẫn 1 yêu cầu hoàn; IPN thành công đến sau khi hủy → 00: Booking Cancelled, 0 vé, đối soát UNSERVED_PAYMENT | Pass | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-A01-01 | Phương | `02d525e` | catalog {'SEATED_29': 29, 'SEATED_45': 45, 'LIMO_16': 16, 'SLEEPER_34': 34}; created {tpl: (status, seats, plate)} = {'LIMO_16': (201, 16, '99Q-795.00'), 'SEATED_29': (201, 29, '99Q-795.11'), 'SEATED_45': (201, 45, '99Q-795.22'), 'SLEEPER_34': (201, 34, '99Q-795.33')}; anonymous 401; Passenger 403 | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A01-02 | Phương | `02d525e` | duplicate plate (other case/space) → 409 VEHICLE_LICENSE_PLATE_CONFLICT; server-owned capacity → 400 INVALID_REQUEST; unknown template → 422 INVALID_VEHICLE_TEMPLATE | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A01-03 | Phương | `02d525e` | assigned vehicle: structural PATCH 409 VEHICLE_LAYOUT_IMMUTABLE, DELETE 409 VEHICLE_REFERENCED; deactivate 200, layout/seat IDs stable=True; new hold on its Trip → 409 TRIP_NOT_BOOKABLE; existing Booking still Pending; delete never-used vehicle → 204 | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A02-01 | Phương | `02d525e` | stops [201, 201]; route 201 orders [0, 1] | Pass (API) | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A02-02 | Phương | `02d525e` | 1 stop 422 INVALID_STOPIDS; repeated stop 422 INVALID_STOPIDS; duplicate code 409 ROUTE_CODE_CONFLICT | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A02-03 | Phương | `02d525e` | PA5 route used by Trips: reorder 409 ROUTE_ALREADY_ASSIGNED; delete 409 ROUTE_ALREADY_ASSIGNED | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A02-04 | Phương | `02d525e` | everUsed=True; rename 409 STOP_ALREADY_USED; delete 409 STOP_ALREADY_USED; set inactive 200 | Pass | Đinh Đức Hiếu | 16/12/2026 | `docs/test/evidence/pa5-tc5-main/` |
| TC5-A03-01 | Phương | `4a5a067` | Schedule 201; preview 30 ngày → 200, 30 ngày, không ghi Trip; xác nhận → 201, 30 Trip; giá Stop 0→3 = 150.000 = 60.000 + 0 + 90.000 (giá 0 hợp lệ) | Pass (API) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-A03-02 | Phương | `4a5a067` | 31 ngày, giá âm, thiếu giá, giờ Stop không tăng → 422 INVALID_A03_INPUT; tạo lặp → 409 DUPLICATE_GENERATION; số Trip không đổi. **Chưa chạy:** xe trùng khung giờ với Schedule khác | Pass (một phần) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-A03-03 | Phương | `4a5a067` | Trip có Hold còn hiệu lực: đổi giờ → 409 TRIP_PROTECTED, giờ giữ nguyên; Trip không Hold → 200; Trip chỉ có Hold đã hết hạn (lùi giờ trong DB thử) → 200; sửa Schedule → 200, 30 Trip đã sinh giữ nguyên. **Chưa chạy:** đổi xe/Route/giá riêng, Booking Confirmed, khóa song song | Pass (một phần) | Đinh Đức Hiếu | 17/12/2026 | `docs/test/evidence/pa5-tc5-round2/` |
| TC5-A04-01 | Trung Hiếu | `802b3ac` | API: overview 200 no-store; Booking 29, vé Valid/CheckedIn/Cancelled 17/10/5, tiền đã xác minh 5.450.000, cần đối soát 0, đều khớp DB; Valid + CheckedIn = 27 = số vé của Booking Confirmed; lọc mã chữ thường, Trip + Cancelled, Trip + Succeeded đúng; chi tiết Booking 2 vé: CheckedIn + Valid, Payment Succeeded; Booking hủy qua P10: vé Cancelled, 1 yêu cầu hoàn; bookingStatus lạ → 400, id lạ → 404. UI #admin-bookings: 6 số liệu khớp DB; lọc mã chữ thường → 1 Booking; chi tiết tách Thanh toán / Đối soát / Hoàn tiền (hoàn 166.500 ₫ Đang chờ). Ghi nhận nhỏ: lý do hoàn hiện enum `PASSENGER_CANCELLATION` chưa dịch, trang chưa có style riêng | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-a04/` |
| TC5-A04-02 | Trung Hiếu | `802b3ac` | Admin PUT/PATCH/DELETE `/admin/bookings/{id}` và POST `/admin/bookings` → 405; POST `…/cancel`, `…/seats`, `…/payments/approve`, `…/refunds` → 404; hash booking/ticket/payment_attempt/refund/booking_seat trước = sau; UI không có nút sửa/hủy/duyệt/hoàn | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-a04/` |
| TC5-A04-03 | Trung Hiếu | `802b3ac` | Staff và Passenger GET overview/list/detail → 403 ACCESS_DENIED; chưa đăng nhập → 401 UNAUTHENTICATED; body không có dữ liệu Booking hay số liệu | Pass | Đinh Đức Hiếu | 19/12/2026 | `docs/test/evidence/pa5-a04/` |

## 5. Ca chưa hoàn tất: bước còn thiếu, lý do, người xử lý tiếp

Cập nhật 19/12/2026 sau lượt 4. "Người xử lý tiếp" là đề xuất của QA gửi kèm tin nhắn tổng kết PA5; hạn do Trung Hiếu chốt.
Không ai gửi `GEMINI_API_KEY` qua chat hay commit vào repo: owner P11/P12 tự chạy trên máy có key và gửi minh chứng
(đã che key) cho Đức Hiếu tổng hợp.

| ID | Status | Bước còn thiếu | Lý do | Người xử lý tiếp |
|---|---|---|---|---|
| TC5-P11-01 | Blocked | Toàn bộ ca: câu hỏi hợp lệ nhận gợi ý từ provider thật | Môi trường QA không có `GEMINI_API_KEY` | Hoàng chạy trên máy có key, gửi request/response đã che key |
| TC5-P11-02 | Blocked | Toàn bộ ca | Như P11-01 | Hoàng |
| TC5-P12-01 | Blocked | Câu hỏi tự do cần provider phân loại | Như P11-01 (lượt 3 quan sát: 503 AI_SERVICE_UNAVAILABLE, gợi ý UC-P04) | Hoàng |
| TC5-P12-03 | Blocked | Như P12-01; không tạo được log hội thoại thật | Như P11-01 | Hoàng |
| TC5-P11-03 | Pass (một phần) | Timeout > 10 giây với provider thật; kiểm payload thật gửi Gemini | Cần provider thật | Hoàng |
| TC5-P06-03 | Pass (một phần) | Trạng thái lỗi đọc dữ liệu; phần giao diện | Cần làm hỏng nguồn đọc có kiểm soát; UI P06 do owner kiểm | Huy chạy và gửi kết quả, minh chứng |
| TC5-P10-02 | Pass (một phần) | Đúng mốc 12:00:00 / 11:59:59 | Cần đồng hồ điều khiển được (test với `Clock` cố định) | Huy chỉ ra test mốc hoặc chạy bổ sung |
| TC5-S01-01 | Pass (một phần) | Nguồn vé không đọc được (`ticketStatisticsAvailable=false`) | Cần làm hỏng port Ticket có kiểm soát; luồng thật không tạo được | Phương chỉ ra IT tương ứng hoặc chạy bổ sung |
| TC5-A03-02 | Pass (một phần) | Xe trùng khung giờ với Schedule khác | Chưa dựng được dữ liệu 2 Schedule dùng chung xe trong lượt 2 | Phương; Đức Hiếu chạy lại khi có dữ liệu |
| TC5-A03-03 | Pass (một phần) | Đổi xe / Route / giá riêng; Trip có Booking Confirmed; khóa song song | Lượt 2 chỉ chạy nhánh Hold và đổi giờ | Phương; Đức Hiếu chạy lại |
| TC5-S03-02 | Pass (một phần) | Booking Pending có vé; Trip Cancelled còn vé Valid | Luồng thật không tạo được: P09 chỉ phát vé khi Booking Confirmed, S04 hủy vé trước khi hủy Trip. Hai nhánh đã có unit test `TicketCheckInServiceTests`, `CheckInEligibilityPolicyTests`, `StaffOperationsControllerTests` | Trung Hiếu quyết: chấp nhận test tự động làm minh chứng hoặc sửa Expected |
