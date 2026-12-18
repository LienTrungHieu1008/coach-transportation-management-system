# PA5 — Đề xuất contract P09 → P06/S02/S03 (vé, tra cứu và check-in)

Người viết: Đinh Đức Hiếu, 01/12/2026. Ticket: CTMS-30 (S02), CTMS-31 (S03 gồm C01), điểm ghép
"P09 → P06/S02/S03" mục 8 của `C1_DECISIONS.md` PA5. Trạng thái: **đề xuất**. Phương đã xác nhận
hướng mục 6.2 ngày 01/12 (CTMS-9); còn chờ Huy (mục 6.1) và Trung Hiếu (mục 6.3). Không phải contract đã duyệt; tài liệu này không
sửa UC/SAD.

Nguồn: UC 1.8 mục 14 (S02), mục 15 (S03), Appendix A (C01), TC-35…TC-39, TC-53; SAD 1.3 mục 4.3–4.4
(`BookingQueryPort.lookupForStaff`, `BookingOperationsPort.validateTicketForCheckIn/checkInTicket`,
`TicketLifecycleService` ghi `checkedInAt/checkedInByStaffId` và audit nguyên tử); C1 PA5 mục 1, 4, 5.

## 1. Ai cung cấp gì

| Phần | Owner | Đầu ra S02/S03 cần |
|---|---|---|
| Booking reference, liên hệ | Huy (P08) | `booking.booking_reference` duy nhất, snapshot `contact_name`, `contact_phone` lấy từ tài khoản khi tạo Booking (C1 mục 2). S02 không đọc bảng `identity_account`. |
| Ticket | Huy (P09) | Bảng `ticket` mục 2, một vé cho mỗi `booking_seat`, phát khi xác nhận thanh toán. P10/S04 đổi vé sang `Cancelled`. |
| Trạng thái Trip, tên Stop, giờ lên | Phương (Trip) | Đọc qua `trip.contract`: trạng thái Trip, `stopId`, `stopIndex`, tên Stop, `plannedDepartureTime` tại Stop lên. Booking không truy vấn bảng Trip trực tiếp. |
| Danh tính Staff | Trung Hiếu (P02) | Session có role `STAFF` (authority `ROLE_STAFF`), principal name là `accountId` UUID. Hết hạn 15 phút → `401`. |
| S02/S03/C01 | Đức Hiếu | Controller, application service, chính sách C01, adapter PostgreSQL sau khi P09 có bảng `ticket`. |

## 2. Dữ liệu vé đề xuất cho migration P09

Huy quyết định số version và tạo migration mới (không sửa V1–V4). Cột tối thiểu S02/S03 cần:

```sql
CREATE TABLE ticket (
    ticket_id UUID PRIMARY KEY,
    ticket_code TEXT NOT NULL,               -- mã in trên vé; duy nhất, không phân biệt hoa/thường
    booking_id UUID NOT NULL,
    booking_seat_id UUID NOT NULL UNIQUE,    -- đúng một vé cho mỗi ghế
    physical_seat_id UUID NOT NULL,
    trip_id UUID NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('Valid', 'CheckedIn', 'Cancelled')),
    issued_at TIMESTAMPTZ NOT NULL,
    checked_in_at TIMESTAMPTZ,
    checked_in_by_staff_id UUID REFERENCES identity_account (account_id),
    FOREIGN KEY (booking_seat_id, booking_id, physical_seat_id)
        REFERENCES booking_seat (booking_seat_id, booking_id, physical_seat_id),
    CHECK (status <> 'CheckedIn' OR (checked_in_at IS NOT NULL AND checked_in_by_staff_id IS NOT NULL)),
    CHECK (status <> 'Valid' OR (checked_in_at IS NULL AND checked_in_by_staff_id IS NULL))
);
CREATE UNIQUE INDEX uq_ticket_code_ci ON ticket (upper(ticket_code));

CREATE TABLE ticket_check_in_audit (
    check_in_id UUID PRIMARY KEY,
    ticket_id UUID NOT NULL UNIQUE REFERENCES ticket (ticket_id),  -- chặn check-in lặp ở DB
    booking_id UUID NOT NULL,
    trip_id UUID NOT NULL,
    boarding_stop_id UUID NOT NULL,
    staff_account_id UUID NOT NULL REFERENCES identity_account (account_id),
    checked_in_at TIMESTAMPTZ NOT NULL
);
```

- Vé `Cancelled` giữ `checked_in_at` nếu S04 hủy chuyến sau khi đã check-in (C1 mục 6).
- `ticket_code`: Huy chọn định dạng (đề xuất `TK-` + 10 ký tự `[A-Z0-9]`). S02/S03 chỉ yêu cầu
  1–64 ký tự `[A-Za-z0-9-]`, so khớp không phân biệt hoa/thường.
- Trạng thái thanh toán cho S02 lấy từ lượt thanh toán gần nhất của Booking (`Pending`, `Succeeded`,
  `Failed`, `Unknown`, hoặc `null` nếu chưa có lượt). Không trả dữ liệu kỹ thuật VNPay (BR-S02-02).

## 3. HTTP API

Tất cả dưới `/api/v1/staff/**`: cần session Staff, `Cache-Control: no-store`. Thiếu/hết phiên → `401
UNAUTHENTICATED` (security chung). Đã đăng nhập nhưng không phải Staff → `403 ACCESS_DENIED`, không
tiết lộ bản ghi. POST cần `X-CSRF-TOKEN`; thiếu/sai → `403 CSRF_INVALID`. Token CSRF lưu trong phiên (P02),
nên POST gửi sau khi phiên đã hết hạn nhận `403 CSRF_INVALID` trước; `httpClient` dùng chung lấy token mới và gửi lại
một lần, lần gửi lại nhận `401 UNAUTHENTICATED` (QA 17/12 trên PostgreSQL thật). JSON lỗi dùng chung
`{code, message, fieldErrors}`.

### 3.1 S02 — `GET /api/v1/staff/booking-lookup`

Đúng một trong ba tham số: `bookingReference`, `ticketCode`, `contactPhone`. Số điện thoại được bỏ
khoảng trắng, `.`, `-`; sau đó phải khớp `^\+?[0-9]{8,15}$`. Thiếu, thừa, trùng tham số hoặc sai định
dạng → `400 INVALID_REQUEST` kèm `fieldErrors`.

```json
{
  "items": [
    {
      "bookingId": "…",
      "bookingReference": "BK-7Q2M9X",
      "bookingStatus": "Confirmed",
      "paymentStatus": "Succeeded",
      "contactName": "Nguyễn Văn A",
      "contactPhone": "0901234567",
      "tripId": "21000000-0000-4000-8000-000000000501",
      "boardingStopId": "…", "boardingStopName": "Bến xe Phủ Lý",
      "alightingStopId": "…", "alightingStopName": "Bến xe Bắc Vinh",
      "plannedBoardingTime": "2026-12-05T00:00:00Z",
      "tickets": [
        {"ticketCode": "TK-AB12CD34EF", "travellerName": "Nguyễn Văn A", "seatCode": "S07", "ticketStatus": "Valid"}
      ]
    }
  ],
  "truncated": false
}
```

- Không có kết quả → `200` với `items: []`; UI hiển thị "không tìm thấy" (A3). Nhiều kết quả được giữ
  riêng, sắp theo `plannedBoardingTime` rồi `bookingReference`; UI bắt Staff chọn (BR-S02-01).
- Tối đa 50 Booking; nhiều hơn thì `truncated: true`, UI đề nghị dùng mã Booking/vé. Adapter phải sắp
  thứ tự trên **trước** `LIMIT` để không bỏ sót chuyến khởi hành sớm hơn.
- Tham số query khác ba khóa trên → `400 INVALID_REQUEST`, `fieldErrors` nêu từng tham số lạ.
- Booking chưa có vé (Pending/Expired) vẫn hiện với `tickets: []`.
- Không trả email, mật khẩu, accountId hành khách, dữ liệu VNPay. Chỉ đọc, không ghi audit/check-in.
- Lỗi đọc dữ liệu → `503 LOOKUP_UNAVAILABLE`; không hiển thị dữ liệu cũ như dữ liệu hiện tại (A4).

### 3.2 S03/C01 — kiểm tra trước khi xác nhận

`GET /api/v1/staff/trips/{tripId}/tickets/{ticketCode}/check-in-eligibility`

Gọi C01 lần 1, chỉ đọc. Thành công `200`:

```json
{
  "eligible": true,
  "ticketCode": "TK-AB12CD34EF",
  "ticketStatus": "Valid",
  "bookingReference": "BK-7Q2M9X",
  "bookingStatus": "Confirmed",
  "tripId": "…", "tripStatus": "Scheduled",
  "travellerName": "Nguyễn Văn A",
  "seatCode": "S07",
  "boardingStopId": "…", "boardingStopName": "Bến xe Phủ Lý",
  "alightingStopId": "…", "alightingStopName": "Bến xe Bắc Vinh",
  "plannedBoardingTime": "2026-12-05T00:00:00Z"
}
```

Không đủ điều kiện → lỗi theo bảng 3.4, không thay đổi dữ liệu.

### 3.3 S03 — ghi check-in sau khi Staff xác nhận

`POST /api/v1/staff/trips/{tripId}/check-ins` với
`{"ticketCode": "TK-AB12CD34EF", "reviewedBoardingStopId": "<boardingStopId Staff đã xem>"}`.

Backend gọi lại C01 **trong transaction ghi, sau khi khóa vé**, so `reviewedBoardingStopId` với Stop
lên đang lưu, rồi ghi `status=CheckedIn`, `checked_in_at`, `checked_in_by_staff_id` và một dòng audit.
Thành công `200`:

```json
{"ticketCode": "TK-AB12CD34EF", "ticketStatus": "CheckedIn", "bookingReference": "BK-7Q2M9X",
 "tripId": "…", "checkedInAt": "2026-12-05T00:02:11.123456Z", "checkedInByStaffId": "…"}
```

Chỉ vé được chọn đổi trạng thái; vé khác cùng Booking giữ nguyên (BR-S03-01). Không đổi Payment, không
phát vé, không giải phóng ghế (BR-S03-04). Không có API sửa/hủy check-in (BR-S03-05).

A7 — tìm vé bằng mã Booking:
`GET /api/v1/staff/trips/{tripId}/bookings/{bookingReference}/tickets` trả danh sách vé của Booking
thuộc Trip đó (`ticketCode`, `travellerName`, `seatCode`, `ticketStatus`). Staff phải chọn một vé rồi
gọi 3.2; chọn Booking không check-in cả Booking.

### 3.4 Mã lỗi C01/S03

| HTTP | Code | Khi nào (thứ tự kiểm tra) | Nhánh UC |
|---|---|---|---|
| 400 | `INVALID_REQUEST` | `tripId`/`reviewedBoardingStopId` không phải UUID, mã vé sai định dạng, body thiếu trường | — |
| 401 | `UNAUTHENTICATED` | Thiếu/hết phiên; với POST check-in khi phiên hết hạn giữa bước xem và bước lưu: ở lần client gửi lại sau khi lấy token CSRF mới | A1 |
| 403 | `ACCESS_DENIED` / `CSRF_INVALID` | Không phải Staff / CSRF thiếu hoặc sai, kể cả lần POST đầu sau khi phiên hết hạn (token nằm trong phiên cũ) | A1 |
| 404 | `TICKET_NOT_FOUND` | Không có vé/Booking với mã đó | A2 |
| 422 | `WRONG_TRIP` | Vé thuộc Trip khác Trip đã chọn | A2 |
| 409 | `ALREADY_CHECKED_IN` | Vé đã `CheckedIn`; body có thêm `checkedInAt` của lần check-in hiện có | A3 |
| 409 | `TICKET_NOT_VALID` | Vé `Cancelled` | A4 |
| 409 | `BOOKING_NOT_CONFIRMED` | Booking không `Confirmed` (Payment Succeeded một mình không đủ) | A4 |
| 409 | `TRIP_NOT_ACTIVE` | Trip `Cancelled` hoặc `Completed` | A4 |
| 409 | `FIRST_STOP_AFTER_DEPARTURE` | Trip `Departed` và vé lên ở Stop đầu tuyến | A2 |
| 422 | `BOARDING_STOP_MISMATCH` | Lần lưu: `reviewedBoardingStopId` khác Stop lên đang lưu | A2 |
| 503 | `CHECK_IN_UNAVAILABLE` | Không đọc/ghi được dữ liệu; rollback, không báo thành công | A6 |

Thứ tự kiểm tra của C01: vé tồn tại → đúng Trip → đã check-in → vé hủy → Booking Confirmed → Trip
Cancelled/Completed → Departed + Stop đầu → (lần lưu) Stop đã xem. Body lỗi 4xx không chứa dữ liệu hành
khách của Trip khác.

## 4. Giao dịch và đồng thời

- C01 lần 1 (`check-in-eligibility`), A7 và S02 chạy read-only `REPEATABLE_READ`, không khóa, để
  nhiều câu SQL thấy cùng một snapshot (thống nhất với Phương trên PR #27).
- Ghi check-in: một transaction `REQUIRED`, `READ_COMMITTED`. Khóa theo thứ tự SAD: Trip → Booking →
  Ticket; khóa Trip đi qua port của Trip (không query bảng Trip từ Booking), Booking/Ticket dùng
  `SELECT … FOR UPDATE`, lấy giờ server sau khi có khóa, chạy lại C01 với dữ liệu vừa khóa rồi
  mới ghi. Cập nhật vé có điều kiện `WHERE status = 'Valid'`; audit có `UNIQUE (ticket_id)`.
- Hai Staff xác nhận cùng vé: một request `200`, request còn lại `409 ALREADY_CHECKED_IN`, chỉ một audit.
- P10/S04 chạy song song: dùng cùng thứ tự khóa. P10 thắng → S03 thấy `Cancelled` → `409
  TICKET_NOT_VALID`. S03 thắng → P10 thấy vé đã check-in và từ chối hủy theo C1 mục 6; S04 vẫn hủy vé.
- Lỗi khi ghi → rollback toàn bộ, trả `503`, không để vé `CheckedIn` mà thiếu audit.

## 5. Vé fixture và vé thật

- Trước khi P09 xong: tests dùng bộ vé fixture trong bộ nhớ, bao phủ: Booking hai vé Valid; vé đã
  CheckedIn; vé Cancelled; Booking Pending có Payment Succeeded đến muộn; vé thuộc Trip khác; Trip
  Departed lên tại Stop đầu và Stop giữa; Trip Cancelled/Completed; hai Booking cùng số điện thoại.
- Fixture trong bộ nhớ chỉ dùng lại Trip Scheduled 501/502 và Stop của seed PA5; Trip Departed,
  Cancelled, Completed dùng UUID riêng `31000000-…-0601…0603` vì seed không có chuyến ở các trạng thái đó.
- Khi Huy có migration `ticket`, Đức Hiếu viết adapter PostgreSQL và fixture SQL theo bộ trên, tạo Trip
  riêng cho từng trạng thái (không sửa trạng thái chuyến của seed PA5), dùng Account fixture có role
  STAFF do Trung Hiếu cung cấp. IT PostgreSQL bắt buộc: check-in đồng thời cùng vé, tranh chấp với
  P10/S04, rollback khi ghi audit lỗi sau khi đã cập nhật vé.
- Nghiệm thu: Huy bàn giao mã Booking/vé phát thật từ P09 **trước 12:00 05/12/2026** (C1 mục 5).

## 6. Cần các owner xác nhận

1. Huy: cột/ràng buộc bảng `ticket` và audit, định dạng `ticket_code`/`booking_reference`, snapshot
   liên hệ, nguồn `paymentStatus`; thứ tự khóa dùng chung với P10/S04.
2. Phương — **đã xác nhận hướng 01/12**: port vận hành riêng (`TripOperationsQueryPort` /
   `TripOperationsFacts`, tên chốt khi triển khai) trả trạng thái Trip, Stop ID, index 0-based, tên Stop,
   giờ lên/xuống dự kiến; đọc được Trip Departed/Cancelled/Completed; không đổi P07. Khóa Trip đi qua port.
3. Trung Hiếu: authority `ROLE_STAFF`, principal name = `accountId`, 15 phút cho Staff; xác nhận S02 chỉ
   cho Staff (Admin dùng A04).
