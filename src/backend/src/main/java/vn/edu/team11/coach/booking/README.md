# Booking — bàn giao H1/H2/H3, UC-P07

Huy phụ trách V4/persistence, logic ghế, H2 availability và H3 cleanup. Java 21,
Spring Boot, PostgreSQL 16, Flyway, JdbcTemplate; không thêm dependency.

## API và quy tắc

`GET /api/v1/trips/{tripId}/seat-availability?fromStopId={uuid}&toStopId={uuid}` công khai,
không cần cookie đăng nhập. ID phải là UUID chuẩn; mỗi query đúng một giá trị.
GET chi tiết Trip của P4 cũng công khai; private/write vẫn cần xác thực, request ghi cần CSRF hợp lệ.
Chưa có API tạo Booking, thanh toán hoặc luồng login.

Controller → application → TripQueryPort của Phương → BookingRepository → core.
Một `asOf` UTC tới microsecond, transaction read-only REQUIRED/REPEATABLE_READ,
cùng DataSource/snapshot cho Trip và Booking. GET không giữ ghế hoặc chạy cleanup.

- Segment `[fromIndex, toIndex)`, 0-based; A–B và B–C không giao nhau.
- Confirmed/Confirmed chưa release chặn ghế. Pending/Hold chỉ chặn khi `asOf < expiresAt`.
- Hold 10 phút, refresh không gia hạn; đúng expiry không còn chặn dù cleanup trễ.
- Trả đủ ghế theo layout; FREE/Confirmed blocker có expiry null, chỉ Hold chặn lấy expiry sớm nhất.
- Mọi response của controller có `Cache-Control: no-store`; không lộ hành khách/Booking.

| HTTP | Code |
|---|---|
| 400 | INVALID_REQUEST |
| 404 | TRIP_NOT_FOUND |
| 422 | STOP_NOT_SERVED, INVALID_SEGMENT |
| 409 | TRIP_NOT_BOOKABLE, ESSENTIAL_DATA_INCOMPLETE |
| 503 | AVAILABILITY_UNAVAILABLE |
| 500 | INTERNAL_ERROR |

V4 tạo `booking`, `booking_seat`, `seat_allocation`, phụ thuộc V2/V3; UUID do caller cấp,
migration không seed. Composite FK giữ đúng parent/ghế/Trip/Segment/expiry.
H3 khóa Pending đến hạn bằng `SKIP LOCKED`, chuyển Expired và release đúng Hold chưa release
trong một transaction; idempotent, lỗi rollback, không đổi Confirmed/Cancelled.

| Cấu hình runtime | Mặc định |
|---|---|
| BOOKING_EXPIRY_CLEANUP_ENABLED | true |
| BOOKING_EXPIRY_CLEANUP_INTERVAL | PT5S; phải dương, không quá 5 giây |

## 1. Dựng API/DB demo riêng

Lệnh Bash dưới đây chạy từ gốc repo, cần Docker Compose và curl, không cần JDK/psql trên host.
Chạy verify để tạo JAR; chỉ chạy lại khi source thay đổi:

```bash
docker compose -p team11-huy-public-seat-test -f compose.test.yaml run --rm backend-test
docker compose -p team11-huy-public-seat-test -f compose.test.yaml down
```

Dùng DB tmpfs riêng, không dùng volume phát triển. Port mặc định 18080, có thể đặt
`BOOKING_DEMO_PORT` trước khi chạy. Giữ các biến này trong cùng terminal cho mọi bước demo:

```bash
export COMPOSE_FILE="$PWD/compose.test.yaml"
export COMPOSE_PROJECT_NAME=team11-huy-h2-demo
export BOOKING_DEMO_PORT="${BOOKING_DEMO_PORT:-18080}"
export BOOKING_API_BASE_URL="http://127.0.0.1:$BOOKING_DEMO_PORT"
docker compose up -d --wait db-test
docker compose run -d --rm --name team11-huy-h2-demo-api \
  -p "127.0.0.1:$BOOKING_DEMO_PORT:8080" \
  -e BOOKING_EXPIRY_CLEANUP_ENABLED=false \
  backend-test java -jar target/coach-backend-0.1.0-SNAPSHOT.jar
curl --fail --silent --show-error --retry 30 --retry-connrefused --retry-delay 1 \
  "$BOOKING_API_BASE_URL/api/health"
```

Health UP xác nhận app đã khởi động/migrate V1–V4; chưa chứng minh các ca P07.
Nếu port hoặc tên container đang được dùng, dừng đúng demo cũ hoặc đổi port, không dừng môi trường khác.

## 2. Seed Account → Trip → Booking

Nguồn chung: `src/backend/src/test/resources/fixtures/`.
Giữ nguyên UUID của Phương; Trip runtime dùng ngày mai tại Asia/Ho_Chi_Minh.
Chọn đúng một fixture Booking trên DB sạch: `booking_availability_runtime.sql` (chuẩn),
hoặc `booking_all_unavailable_runtime.sql` (hết ghế). Không nạp chồng hai bộ.

```bash
export BOOKING_FIXTURE=booking_availability_runtime.sql
docker compose cp src/backend/src/test/resources/fixtures db-test:/tmp/booking-fixtures
docker compose exec -T db-test sh -c \
  'psql -X -v ON_ERROR_STOP=1 -1 -U "$POSTGRES_USER" -d "$POSTGRES_DB" \
    -f /tmp/booking-fixtures/identity_accounts.sql \
    -f /tmp/booking-fixtures/trip_demo_runtime.sql -f "$1"' \
  sh "/tmp/booking-fixtures/$BOOKING_FIXTURE"
```

Một lệnh, một transaction; SQL/file lỗi phải dừng và rollback toàn bộ. Seed không idempotent.
Bộ chuẩn tạo 2 Account, 2 Trip, 6 physical seats, 5 Booking/seats/allocations.
Booking mẫu chỉ thuộc **Trip ngày** bên dưới; Trip qua đêm không có allocation mẫu.

## 3. Từ P4 sang H2 và gọi đủ ba Segment

Gọi P4 với cặp Stop đã chọn, chỉ cho tiếp tục khi `bookingEligibility.allowed=true`.
Truyền nguyên `tripId/fromStopId/toStopId` sang H2; eligibility không bảo đảm còn ghế.
H2 vẫn xác minh qua P3 và đọc allocations hiện tại, không suy FREE từ response P4.
P4 có thể trả 200 với eligibility false; không gọi đó là chuyến còn đặt được.

```bash
export TRIP_ID=11111111-1111-4111-8111-111111111111
export STOP_A=22222222-2222-4222-8222-222222222222
export STOP_B=33333333-3333-4333-8333-333333333333
export STOP_C=99999999-9999-4999-8999-999999999999
curl -i --get "$BOOKING_API_BASE_URL/api/v1/trips/$TRIP_ID" \
  --data-urlencode "fromStopId=$STOP_A" --data-urlencode "toStopId=$STOP_C"
curl -i --get "$BOOKING_API_BASE_URL/api/v1/trips/$TRIP_ID/seat-availability" \
  --data-urlencode "fromStopId=$STOP_A" --data-urlencode "toStopId=$STOP_B"
curl -i --get "$BOOKING_API_BASE_URL/api/v1/trips/$TRIP_ID/seat-availability" \
  --data-urlencode "fromStopId=$STOP_A" --data-urlencode "toStopId=$STOP_C"
curl -i --get "$BOOKING_API_BASE_URL/api/v1/trips/$TRIP_ID/seat-availability" \
  --data-urlencode "fromStopId=$STOP_B" --data-urlencode "toStopId=$STOP_C"
```

Mỗi response 200, layout `bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb`, đúng UUID/thứ tự sáu ghế
trong manifest P1. Expected bộ chuẩn **trước expiry B2**:

| Ghế | Dữ liệu | A→B | A→C | B→C |
|---|---|---|---|---|
| A1 | Không allocation | FREE | FREE | FREE |
| A2 | Confirmed A–B | UNAVAILABLE | UNAVAILABLE | FREE |
| B1 | Confirmed A–C | UNAVAILABLE | UNAVAILABLE | UNAVAILABLE |
| B2 | Hold B–C còn hạn | FREE | UNAVAILABLE | UNAVAILABLE |
| C1 | Hold đã hết hạn | FREE | FREE | FREE |
| C2 | Cancelled/released | FREE | FREE | FREE |

FREE/Confirmed blocker có `expiresAt=null`; B2 trên A→C/B→C có expiry của Hold.

## 4. Thử expiry khi cleanup trễ

Bước 1 đã tắt cleanup. Hold B2 tạo tại `seedTime−8 phút`, hết hạn `seedTime+2 phút`;
`seedTime` là thời điểm bắt đầu transaction seed. Thử ngay sau khi seed, không dùng ngày giờ mẫu cố định.

1. Gọi B→C, ghi `serverTime` và `expiresAt` của B2 (physicalSeatId `77777777-7777-4777-8777-777777777779`).
2. Refresh trước hạn: B2 UNAVAILABLE, expiry giữ nguyên. A→B luôn FREE ở B2.
3. Refresh tại/sau expiry: B2 FREE, expiry null trên A→C/B→C, dù DB vẫn Pending/chưa release.
4. Không cần sửa dữ liệu Hold hoặc tạo Booking qua API. Muốn thử lại phải reset/reseed.

Query chỉ đọc trạng thái B2 bằng psql trong DB container:

```bash
docker compose exec -T db-test sh -c \
  'psql -X -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"' <<'SQL'
SELECT b.booking_id, b.status, b.hold_created_at, b.expires_at, a.kind, a.released_at
FROM booking b JOIN seat_allocation a USING (booking_id)
WHERE b.booking_id = 'dddddddd-dddd-4ddd-8ddd-dddddddddd03';
SQL
```

## 5. Bật cleanup và đối chiếu DB

Giữ DB, chỉ thay container API:

```bash
docker stop team11-huy-h2-demo-api
docker compose run -d --rm --name team11-huy-h2-demo-api \
  -p "127.0.0.1:$BOOKING_DEMO_PORT:8080" \
  -e BOOKING_EXPIRY_CLEANUP_ENABLED=true \
  backend-test java -jar target/coach-backend-0.1.0-SNAPSHOT.jar
curl --fail --silent --show-error --retry 30 --retry-connrefused --retry-delay 1 \
  "$BOOKING_API_BASE_URL/api/health"
```

Chạy lại query bước 4; sau lượt job kế tiếp (chu kỳ mặc định PT5S), B2 là Expired,
Hold có `released_at`, GET vẫn FREE. Confirmed/Cancelled không bị đổi, expiry không gia hạn.
GET không kích hoạt job. C1 đã hết hạn cũng có thể được cleanup ngay khi job bật.

## 6. Thử hết ghế

Reset theo bước 7, dựng API/DB lại theo khối demo bước 1, rồi chọn:

```bash
export BOOKING_FIXTURE=booking_all_unavailable_runtime.sql
```

Chạy hai lệnh copy/psql của bước 2, bỏ dòng export chọn bộ chuẩn ở bước đó.

Bộ này có 1 Booking Confirmed A→C, 6 BookingSeat/allocations, mỗi ghế 250.000 VND,
tổng 1.500.000 VND. Gọi ba request bước 3: đều 200, cả sáu ghế UNAVAILABLE, expiry null.
Các ghế bị chặn bởi Confirmed, không phụ thuộc đồng hồ hoặc cleanup. Không nạp bộ hết ghế lên bộ chuẩn.

## 7. Reset và seed lại

Chỉ dừng đúng demo của hướng dẫn này:

```bash
docker stop team11-huy-h2-demo-api
docker compose down
```

DB dùng tmpfs nên bị bỏ cùng container; không thêm `-v`, không xóa volume phát triển.
Chạy lại khối demo bước 1 (không cần verify lại), copy fixtures và seed theo bước 2.
Mỗi DB mới phải copy fixtures lại. Chọn lại bộ chuẩn nếu vừa thử hết ghế.
Trip cũ không tự đổi sang ngày mai; reseed tạo ngày Trip và expiry mới.

## Kiểm chứng và người nhận

Tests ở `src/backend/src/test/java/vn/edu/team11/coach/booking/`; security chung ở
`identity/infrastructure/SecurityConfigurationTests.java`, HTTP Trip ở `trip/api/PublicTripsSecurityIT.java`.
Chạy full backend verify gồm unit + PostgreSQL integration; tests tắt scheduler tự động,
gọi service/job trực tiếp. Tests 503 dùng lỗi truy xuất riêng; không thêm nút giả lỗi vào API.
Checkpoint H2 trước ghép P4 ngày 18/11/2026: **467 tests PASS** (227 unit, 240 integration), không failure/error/skip.
Runtime HTTP thật đã PASS ba Segment chuẩn, expiry khi cleanup tắt, bật cleanup, ba Segment hết ghế,
private/write và reset/reseed với expiry mới. Request/response và kết quả CI được ghi ở PR bàn giao.

Bản ghép P4 (`fb28ece3`) + H2 (`47c21c6`), base main `0115a8c`: **587 tests PASS**
(299 unit, 288 integration), không failure/error/skip. Lệnh verify dùng project riêng
`team11-huy-booking-test` theo `compose.test.yaml`, sau đó `down` không `-v`.
HTTP thật đã PASS P4 → H2 cho ba Segment, cùng Trip/Stop/layout, eligibility/giá và
trạng thái ghế đúng seed; hai GET công khai, private/write/CSRF vẫn được bảo vệ.
Không chạy lại vòng chờ expiry/cleanup/hết ghế vì logic và fixtures giữ nguyên;
bằng chứng checkpoint H2 phía trên vẫn được giữ tại PR #14. P4 trả partial details khi
Route/Stop inactive vẫn là quyết định chờ Trung Hiếu xác nhận.

Hoàng đọc bước 1–4 để nối F4; Đức Hiếu dùng cả bộ chuẩn/hết ghế/cleanup/reset cho QA.
Phương rà UUID/layout/Segment, P3 và snapshot; Trung Hiếu rà security và điều phối merge.
Nội dung SAD/weekly Booking: GET chỉ đọc qua port/core; ba bảng V4; H3 ghi transaction riêng,
rollback khi lỗi; không suy dữ liệu thiếu thành FREE. Kết quả backend không thay báo cáo flow FE/QA.

Contract: OpenAPI, TripQueryPort, C1, UC-P07/BR-P07-01–04; manifest tại `docs/test/p1-trip-demo-manifest.md`.
PR #5 đã merge H1/V4/H2/H3 và tests; thay đổi này bàn giao public GET và các bước demo còn lại.

## S02/S03 — tra cứu Booking và check-in (CTMS-30/31, Đức Hiếu)

Contract: `pa/PA5/ctms-30-31-ticket-lookup-checkin-contract-proposal.md`. Đã chốt: 6.1 bảng vé/audit, mã, liên hệ,
`paymentStatus` (CTMS-9, 05/12); 6.2 Trip contract (Phương, 01/12, hiện thực ở PR #54); 6.3 phiên Staff (Trung Hiếu,
05/12); HTTP status (Trung Hiếu, 13/12); S02 dùng giờ vận hành hiện tại (phương án A, 15/12).

| Method/path | UC | Ghi chú |
|---|---|---|
| `GET /api/v1/staff/booking-lookup?bookingReference=\|ticketCode=\|contactPhone=` | S02 | Đúng một khóa; chỉ đọc; tối đa 50 Booking, `truncated` khi nhiều hơn. |
| `GET /api/v1/staff/trips/{tripId}/tickets/{ticketCode}/check-in-eligibility` | S03 bước 3–5, C01 lần 1 | Chỉ đọc; trả Stop lên đang lưu để Staff đối chiếu. |
| `GET /api/v1/staff/trips/{tripId}/bookings/{bookingReference}/tickets` | S03 A7 | Liệt kê vé để Staff chọn một vé; không check-in cả Booking. |
| `POST /api/v1/staff/trips/{tripId}/check-ins` | S03 bước 6–8, C01 lần 2 | Body `ticketCode`, `reviewedBoardingStopId`; cần CSRF; `200` khi ghi, `422` sai chuyến/điểm lên, `409` đã check-in. |

Controller → `StaffLookupService` / `TicketCheckInService` → `CheckInEligibilityPolicy` (C01, domain thuần)
→ port `StaffTicketRecords`. Quyền: route `/api/v1/staff/**` đã yêu cầu đăng nhập qua security chung;
controller kiểm tra authority `ROLE_STAFF` và principal name là `accountId` UUID (giả định chờ P02).

`PostgresStaffTicketRecords` là adapter PostgreSQL, đọc snapshot Booking V8 (`booking_reference`,
`contact_name`, `contact_phone`) và bảng `ticket`/`ticket_check_in_audit` V9 của P09:

- S02, C01 lần 1, A7: read-only `REPEATABLE_READ`. Trạng thái Trip, tên Stop, giờ hiện tại lấy qua
  `TripQueryPort.getOperationalTrip(s)Facts`. Sắp theo giờ lên hiện tại tại Stop lên rồi mã Booking **trước**
  khi cắt giới hạn. `paymentStatus` dùng chung `PaymentRepository.summaries` với P06/P09.
- Ghi check-in: `READ_COMMITTED`; `TripOperationsPort.lockTrip` → `booking FOR UPDATE` → `ticket FOR UPDATE`,
  đọc lại Trip bằng `readExistingBookingTripAfterLock`, chạy lại C01, rồi `UPDATE ticket … WHERE status = 'Valid'`
  và `INSERT ticket_check_in_audit` trong cùng transaction. Lỗi bất kỳ → rollback, `503`.
- Lỗi từ port Trip (`TripQueryException`, `TripOperationsException`) quy về `503`, không thành "không tìm thấy".

Tests: `CheckInEligibilityPolicyTests`, `TicketCheckInServiceTests`, `StaffLookupServiceTests`,
`StaffOperationsControllerTests` (vé fixture trong bộ nhớ, security thật) và `StaffCheckInPostgresIT`
(PostgreSQL thật, đăng nhập Staff thật: tra cứu theo giờ vận hành sau khi đổi lịch, check-in một vé, phiên
hết hạn `401`, check-in đồng thời, tranh chấp với hủy vé, rollback khi ghi audit lỗi, chuyến Departed).

## PA5 — CTMS-16: kiểm tra VNPay Sandbox

Phạm vi hiện tại chỉ là CTMS-16, reviewer đề xuất Trung Hiếu. P08/P09/P10 và các port
liên module chưa triển khai trong thay đổi này. Base `f0252e6`, nhánh
`CTMS-16-vnpay-sandbox-access`. Căn cứ: C1 PA5 do leader bàn giao, UC-P09/BR-P09-01–06
và [PAY 2.1.0 của VNPay](https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html).

### Đầu ra và giới hạn

- `infrastructure/VnpayGateway`: tạo URL thanh toán HMAC-SHA512, UTF-8, tham số sắp
  thứ tự; VND nguyên nhân 100 có giới hạn 12 chữ số phía provider. Ngày giờ VNPay
  dùng Asia/Ho_Chi_Minh; caller cung cấp reference/thời điểm, gateway không sinh dữ liệu demo.
- Xác minh callback phải đúng chữ ký, merchant, reference và amount đã biết trước.
  Tham số `vnp_*` lặp bị từ chối; thành công cần cả response/status `00`, số giao dịch
  hợp lệ và ngày trả tiền hợp lệ. Kết quả chưa rõ/không nhất quán không thành Succeeded.
- Không ghi Booking/Payment/Ticket, không chạy QueryDr hoặc hoàn tiền, không thêm migration,
  dependency hay route public. IPN production sẽ được tích hợp cùng P09 sau này.
- Probe `VnpaySandboxProbe` chỉ nằm trong `src/test/java`, không nằm trong JAR ứng dụng.
  `/ipn` và `/return` dưới đây là đường dẫn của server probe riêng, không phải API production.
  Return chỉ trả `RETURN_ONLY`, không xác nhận kết quả thanh toán.
- Probe trả `RspCode=00` cho callback nhận/xác minh hợp lệ, kể cả outcome Pending.
  ACK có thể khiến VNPay ngừng gửi lại; chỉ dùng giao dịch/tham chiếu Sandbox riêng
  cho phép thử này. ACK không chứng minh đã lưu thanh toán, xác nhận Booking hoặc phát vé.

### Cấu hình ngoài repo

| Biến | Mặc định / yêu cầu |
|---|---|
| `VNPAY_ENABLED` | `false`; chỉ bật khi thử Sandbox |
| `VNPAY_TMN_CODE` | Rỗng; merchant code 8 ký tự do VNPay cấp |
| `VNPAY_HASH_SECRET` | Rỗng; nhận riêng từ Trung Hiếu, không đưa vào chat/PR/log |
| `VNPAY_PAYMENT_URL` | Dùng URL checkout trong email merchant Sandbox. Hỗ trợ `sandbox.vnpayment.vn` và `sandbox.vnpaytest.vn`. |
| `VNPAY_QUERY_URL` | `https://sandbox.vnpayment.vn/merchant_webapi/api/transaction`; cấu hình dự phòng cho P09, chưa gọi QueryDr |
| `VNPAY_RETURN_URL` | Rỗng; HTTPS đã thống nhất, trỏ `/return` của probe khi thử |
| `VNPAY_TIMEOUT` | `PT10S`, phải dương; timeout kết nối/HEAD của probe |

Chỉ chấp nhận payment/query host Sandbox và URL HTTPS. Return URL không có credential,
query hoặc fragment. Thiếu credentials không làm backend ngừng khởi động; thao tác
gateway trả lỗi unavailable, không fallback sang mock. `VnpayProperties.toString()`
chỉ báo enabled/configured, không in credentials. `compose.yaml` truyền các biến này
vào backend; Compose test cần truyền rõ bằng `-e` như bên dưới.

### Chạy probe từ container Java 21

Các lệnh Bash chạy từ gốc repo, dùng project riêng. Build/tests không cần merchant thật:

```bash
docker compose -p team11-huy-pa5-test -f compose.test.yaml run --rm backend-test
docker compose -p team11-huy-pa5-test -f compose.test.yaml run --rm --no-deps \
  backend-test sh ./mvnw -B -ntp dependency:build-classpath \
  -Dmdep.outputFile=target/vnpay-probe-classpath.txt -DincludeScope=test
```

Khai báo hàm sau trong terminal để chuyển các biến môi trường đã export vào container:

```bash
vnpay_probe() {
  local ports=()
  if [ "${1:-check}" = listen ]; then
    ports=(-p "127.0.0.1:${VNPAY_PROBE_PORT:-18081}:${VNPAY_PROBE_PORT:-18081}")
  fi
  docker compose -p team11-huy-pa5-test -f compose.test.yaml run --rm --no-deps \
    "${ports[@]}" \
    -e VNPAY_ENABLED -e VNPAY_TMN_CODE -e VNPAY_HASH_SECRET \
    -e VNPAY_PAYMENT_URL -e VNPAY_QUERY_URL -e VNPAY_RETURN_URL -e VNPAY_TIMEOUT \
    -e VNPAY_PROBE_REFERENCE -e VNPAY_PROBE_AMOUNT_VND -e VNPAY_PROBE_IP \
    -e VNPAY_PROBE_CREATED_AT -e VNPAY_PROBE_EXPIRES_AT -e VNPAY_PROBE_OUTPUT \
    -e VNPAY_PROBE_CALLBACK_FILE -e VNPAY_PROBE_PORT -e VNPAY_PROBE_LISTEN_SECONDS \
    -e VNPAY_PROBE_BIND=0.0.0.0 \
    backend-test sh -c 'java -cp "target/classes:target/test-classes:$(cat target/vnpay-probe-classpath.txt)" vn.edu.team11.coach.booking.infrastructure.VnpaySandboxProbe "$@"' sh "$@"
}
vnpay_probe check
```

`check` chỉ báo cờ cấu hình và HTTP status tới checkout. HTTP 200 hoặc
`configured=true` không chứng minh merchant được cấp quyền hay IPN hoạt động.
Hàm không tự nạp `.env`; lấy secret vào biến môi trường qua cấu hình riêng của bạn.
Nếu nhập trực tiếp trong Bash, dùng `read -rs` để không ghi secret vào history:

```bash
read -r -p 'TmnCode: ' VNPAY_TMN_CODE
read -rs -p 'HashSecret: ' VNPAY_HASH_SECRET
export VNPAY_TMN_CODE VNPAY_HASH_SECRET
export VNPAY_ENABLED=true
```

Sau khi Trung Hiếu cung cấp HTTPS/tunnel và đăng ký IPN với VNPay, đặt
`VNPAY_RETURN_URL` bằng HTTPS đó cộng `/return`; IPN trỏ cùng probe tại `/ipn`.
Tunnel chuyển tới loopback port 18081, không đổi cấu hình security của ứng dụng chính.
Trong terminal có các biến trên, tạo tham chiếu tổng hợp và thời gian mới:

```bash
export VNPAY_PROBE_REFERENCE="$(tr -d '-' < /proc/sys/kernel/random/uuid)"
export VNPAY_PROBE_AMOUNT_VND=250000
export VNPAY_PROBE_IP=127.0.0.1
export VNPAY_PROBE_CREATED_AT="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
export VNPAY_PROBE_EXPIRES_AT="$(date -u -d "$VNPAY_PROBE_CREATED_AT +10 minutes" +%Y-%m-%dT%H:%M:%SZ)"
mkdir -p src/backend/tmp/vnpay
export VNPAY_PROBE_OUTPUT="/workspace/tmp/vnpay/checkout-$VNPAY_PROBE_REFERENCE.txt"
vnpay_probe checkout
vnpay_probe listen
```

Mở URL trong `src/backend/tmp/vnpay/checkout-<reference>.txt` bằng trình duyệt,
thanh toán bằng phương tiện test của VNPay. Probe nghe tối đa 600 giây; Ctrl+C để dừng.
Chỉ ghi đạt IPN khi log có `PROBE_IPN signatureVerified=true`, đã đối chiếu outcome,
reference/amount và có minh chứng callback thật. Không thay callback thật bằng vector unit test.
`checkout` không tự gọi merchant và không ghi đè file output đã tồn tại.

Muốn xác minh lại callback đã lưu, lưu **raw query string** (không phải toàn URL)
vào file trong `src/backend/tmp/vnpay/`, đặt `VNPAY_PROBE_CALLBACK_FILE` bằng đường dẫn
`/workspace/tmp/vnpay/<file>`, rồi chạy `vnpay_probe verify`. Giữ nguyên reference/amount
đã dùng khi tạo checkout. Không đính kèm raw callback, signed URL hoặc secret chưa rà vào PR.

Kết thúc phép thử, dừng probe bằng Ctrl+C rồi dọn đúng project:

```bash
docker compose -p team11-huy-pa5-test -f compose.test.yaml down
```

Không `down -v`, không xóa outputs hoặc volume phát triển. Sau `clean verify`, chạy lại
lệnh tạo classpath vì file classpath nằm trong `target/`. Outputs probe ở `tmp/vnpay/`
được gitignore và giữ qua các lần build.

### Minh chứng và testcase CTMS-16

Ngày ghi nhận: 29/11/2026, giờ Việt Nam. Môi trường thử Java 21/PostgreSQL 16 riêng.

| Ca | Kết quả đã kiểm tra | Giới hạn |
|---|---|---|
| Cấu hình thiếu / enabled nhưng thiếu merchant | Backend vẫn UP, gateway từ chối thao tác; callback production 401 | Không chứng minh merchant access |
| Ký/xác minh dữ liệu | Vector cố định đúng chữ ký/Unicode/giờ/amount; sửa chữ ký, trùng query, sai amount/reference/merchant bị từ chối | Dùng secret tổng hợp trong tests |
| Nhận kết quả HTTP | Server probe nhận IPN hợp lệ/lặp; từ chối query lặp; Return không xác nhận thanh toán | HTTP local, chưa phải VNPay gọi IPN thật |
| Mạng Sandbox | HEAD tới docs/merchant/checkout HTTPS đều 200 từ host | Chưa đăng nhập merchant, chưa thanh toán |

Tests: `VnpayGatewayTests`, `VnpaySandboxProbeTests`, hai ca mới trong
`BookingConfigurationTests`, `VnpayAccessIT`. Nhóm liên quan **32 tests PASS**
(31 unit, 1 integration). Lượt full verify cuối trên base `f0252e6` + diff CTMS-16:
**604/604 PASS** (315 Surefire, 289 Failsafe), không failure/error/skip; kết thúc
29/11/2026 lúc 17:03:19 giờ Việt Nam. Lệnh là `docker compose -p team11-huy-pa5-test
-f compose.test.yaml run --rm backend-test`, sau đó `down` không `-v`.
Người chạy: Codex trong workspace Huy; chưa phải QA thực thi giao dịch thật.

Probe Java 21 từ container ghi `configured=false`, kết nối TLS checkout được,
HTTP 302 khi không tự theo redirect, `merchantAuthenticated=false`, `ipnVerified=false`.
HTTP probe tests dùng dữ liệu/chữ ký tổng hợp; không dùng kết quả 587 tests PA4
thay bằng chứng CTMS-16. Frontend checks không chạy lại vì không sửa frontend.
Review độc lập không phát hiện blocker trong phạm vi CTMS-16.

**Chưa đủ điều kiện đóng CTMS-16:** chưa có TmnCode/HashSecret/tài khoản merchant thực,
Return URL và IPN HTTPS đã đăng ký; chưa chạy giao dịch Sandbox/IPN thật.
Chưa cập nhật Jira; chưa đủ minh chứng để đóng CTMS-16.

Nội dung báo Trung Hiếu (đã soạn, chưa tự gửi):

> CTMS-16: Huy đã làm gateway ký/xác minh và probe nhận IPN, kiểm tra được đường mạng
> HTTPS Sandbox. Hiện cần Hiếu bàn giao tài khoản merchant/TmnCode/HashSecret qua kênh
> riêng, xác nhận Return URL và IPN HTTPS đã đăng ký trong ngày 29/11 để chạy giao dịch
> test và chụp minh chứng. Chưa có các đầu vào này nên chưa xác nhận quyền merchant
> hoặc kết quả VNPay gọi về thật, chưa đóng ticket. Phần code/tests độc lập vẫn làm được;
> P08/P09/P10 tạm để ngoài phạm vi theo chỉ dẫn Huy.

## CTMS-17 — P08: xem lại và giữ ghế

### Trạng thái và giới hạn

Base `f0252e6`, nhánh `CTMS-17-p08-hold-seat`. Phần Booking đã có domain,
application, JDBC persistence, HTTP và tests. **Chưa nghiệm thu tích hợp P08**:

- PR #30 (FE), #31 (login), #24 (demo) và #32 (A01) vẫn chưa merge tại lần đối chiếu 05/12/2026.
- Chưa thấy port production cho giờ/giá/khóa Trip và liên hệ Passenger, hoặc version migration P08 được cấp trên repo/Jira.
- `BookingInputs.Trips` và `BookingInputs.Passengers` là yêu cầu đầu vào của Booking,
  chưa phải contract Trip/Identity đã được owner công bố. Adapter sau này gọi port
  công bố của owner; Booking không query trực tiếp bảng Trip/Identity.
- Thiếu adapter trả `503 BOOKING_UNAVAILABLE`, không dùng dữ liệu demo/fake production.
- Flyway nạp `V8__booking_hold_snapshots.sql` cho P08. Test nâng cấp tạo dữ liệu cũ
  trước khi chạy migration và kiểm tra mã Booking được backfill.
  Sau khi Trung Hiếu cấp version, chuyển DDL này thành migration mới và cho IT dùng
  migration đó; không giữ hai bản DDL hoặc sửa V1–V4.
- Chưa sửa FE: các file P08 của Hoàng chưa có trên main; không copy PR chưa merge.
  Vì vậy client hiện tại trong PR #30 chưa gửi header key mới.

### API

Cả hai POST yêu cầu session `ROLE_PASSENGER` và CSRF. Controller lấy account UUID
qua `Authentication.getName()` của backend, không nhận accountId/contact từ request.
Anonymous có CSRF hợp lệ: 401; thiếu/sai CSRF: 403; Staff/Admin: 403.

```http
POST /api/v1/bookings/preview
Content-Type: application/json
X-CSRF-TOKEN: <token cùng session>
```

```json
{
  "tripId": "<UUID Trip>",
  "fromStopId": "<UUID Stop lên>",
  "toStopId": "<UUID Stop xuống>",
  "seats": [{"physicalSeatId": "<UUID ghế>", "travellerName": "Nguyễn Văn Huy"}]
}
```

Preview trả 200: Trip/Stop IDs, `boardingTime`, `alightingTime`, `contactFullName`,
`contactEmail`, `contactPhone`, danh sách ghế gồm ID/label/travellerName/fareAmountVnd,
`totalAmountVnd`, `serverTime`. Giá và liên hệ lấy từ backend; không ghi Booking/hold.

Confirm dùng cùng JSON, thêm `expectedTotalAmountVnd` nguyên VND và header
`Idempotency-Key: <UUID của lần xác nhận>`, gọi `POST /api/v1/bookings`.
Lần đầu trả 201 với `bookingId`, `bookingReference`, `status: Pending`,
`totalAmountVnd`, `serverTime`, `expiresAt`. Reference là `BK-` + Booking UUID
bỏ dấu gạch nối, viết hoa. Không phát vé hoặc mở thanh toán tại bước này.

- Chỉ nhận 1–6 ghế khác nhau, tên không trắng; UUID và JSON phải đúng kiểu.
- Preview: read-only REQUIRED/REPEATABLE_READ, một asOf UTC microsecond.
- Confirm: REQUIRED/READ_COMMITTED; port khóa Trip rồi Vehicle hiện tại trong cùng
  DataSource/transaction, giữ đến commit. Đọc lại facts/giá/allocations sau khóa.
  A01 deactivate và các thay đổi Trip phải dùng protocol tương thích.
- Booking, ghế, allocations và key được ghi nguyên tử; thời điểm bắt đầu hold lấy
  sau khóa, ngay trước ghi; expiry = thời điểm đó + 10 phút. Đây không phải timestamp commit DB.
- Contact, giờ lên/xuống, nhãn ghế và giá là snapshots. Không giả snapshot liên hệ
  quá khứ khi nâng cấp dữ liệu PA4.
- Cùng account/key/payload trả 201 với Booking/trạng thái hiện tại và expiry cũ,
  kể cả Booking đã Expired/Cancelled/Confirmed. Không tạo hoặc gia hạn hold.
- Hash bind Trip, Stop, ID/tên ghế đã strip và expected total; thứ tự ghế không đổi
  định danh request. Key của account khác độc lập. Không có TTL tự xóa key.
- Pending với expiresAt đã qua vẫn không đủ điều kiện thanh toán, dù cleanup chưa
  kịp cập nhật status. P08 không thay thế bước xác minh lại của P09.
- Mọi response P08 có Cache-Control no-store; lỗi không lộ SQL, hash hoặc dữ liệu người khác.

| HTTP | Code |
|---|---|
| 400 | INVALID_REQUEST: thiếu/sai key, UUID, JSON hoặc expected total |
| 401 / 403 | UNAUTHENTICATED / ACCESS_DENIED theo session/role; CSRF giữ security hiện có |
| 404 | TRIP_NOT_FOUND |
| 422 | INVALID_SELECTION, SEAT_NOT_IN_LAYOUT, STOP_NOT_SERVED, INVALID_SEGMENT, CONTACT_DETAILS_INCOMPLETE |
| 409 | PRICE_CHANGED, SEAT_CONFLICT, TRIP_NOT_BOOKABLE, ESSENTIAL_DATA_INCOMPLETE, IDEMPOTENCY_CONFLICT |
| 503 | BOOKING_UNAVAILABLE |
| 500 | INTERNAL_ERROR |

Error envelope: `{code, message, fieldErrors}`. Không tự retry bằng key mới khi mất
response; dùng lại payload/key cũ. Khi người dùng chủ động đổi nội dung thì bắt đầu
lần xác nhận mới.

### Thứ tự ghép và bàn giao

1. Trung Hiếu bàn giao port contact và cấp version migration; Phương bàn giao
   facts + khóa Trip/Vehicle. Dùng cùng DataSource/transaction; không mở POST công khai.
2. Ghép prerequisites đã merge từ main, kích hoạt migration chính thức và adapter thật.
3. Khi FE #30 có trên main: thêm key trong BookingDraftProvider bằng crypto.randomUUID(),
   giữ qua lỗi mạng/CSRF retry, xóa khi logout/đổi account; không lưu PII vào localStorage.
   Mở rộng status response thành Pending/Confirmed/Expired/Cancelled, xử lý
   IDEMPOTENCY_CONFLICT, chỉ đi tiếp P09 nếu Pending và chưa tới expiry.
4. Hoàng nối P07 → preview → confirm; Phương review dữ liệu/khóa, Trung Hiếu review
   migration/security. Đức Hiếu nhận reference/contact snapshots; Ticket/Payment
   chưa có trong CTMS-17.

Chưa chạy login/FE E2E hoặc P08 với hai mẫu xe PA5 do các prerequisites chưa có
trên main. Test inputs chỉ nằm trong tests: contact/giá giả lập; facts layout P3
và khóa PostgreSQL được dùng để kiểm tra hợp đồng, không phải adapter P08 thật.

### Kiểm tra và ca nghiệm thu

Các test mới: BookingSelectionTests, BookingHoldServiceTests,
BookingHoldControllerTests, BookingHoldIT. IT dùng PostgreSQL 16/schema
booking_p08_test riêng; thread đồng bộ bằng latch, Clock kiểm soát, không sleep.

```bash
docker compose -p team11-huy-ctms17-test -f compose.test.yaml run --rm backend-test
docker compose -p team11-huy-ctms17-test -f compose.test.yaml down
```

Kết quả thực tế ngày 05/12/2026, source chưa commit trên base `f0252e6`:
full Docker backend verify **610/610 PASS** (315 Surefire + 295 Failsafe), 0 failures,
0 errors, 0 skipped, BUILD SUCCESS. Riêng tests P08 mới: 16 unit/MVC + 7 PostgreSQL IT.
Có review độc lập; đã sửa và kiểm chứng lỗi retry khi contact tài khoản đổi sau khi
Booking được tạo. Lượt full verify sau sửa là bằng chứng cho source cuối.
Log giữ ngoài repo tại `/tmp/ctms17-final-verify-after-review.log`; XML trong
`src/backend/target/surefire-reports/` và `failsafe-reports/`, không commit outputs.
FE checks chưa chạy vì không sửa FE; các file P08 cần sửa chưa có trên main.

| Ca | Dữ liệu/bước chạy trên bản tích hợp | Expected | Actual / Status / Tester / Tested date |
|---|---|---|---|
| P08-01 | Passenger đăng nhập; chọn 2 ghế FREE cùng Segment; preview rồi confirm và gửi lại cùng key | Preview không ghi; 201 Pending, đủ 2 Hold, tổng đúng; retry 201 cùng ID/expiry | Chưa chạy tích hợp; không dùng unit tests thay nghiệm thu |
| P08-02 | Preview; đổi giá leg tại môi trường QA theo công cụ Trip; confirm giá cũ | 409 PRICE_CHANGED, không có Booking/hold mới; xem lại rồi xác nhận được | Chưa chạy tích hợp |
| P08-03 | Hai Passenger giữ cùng ghế trên Segment giao nhau; gửi đồng thời; thử lại sau expiry | Một 201, một 409 SEAT_CONFLICT; sau expiry ghế có thể giữ lại dù job trễ | Chưa chạy tích hợp |
| P08-04 | Chạy P07/P08 với 16 và 34 ghế, gửi ID ghế xe còn lại, deactivate trước confirm | Layout đúng xe; ghế sai bị từ chối; inactive chặn tạo mới, giữ Booking cũ | Chưa chạy tích hợp |

Khi chạy các ca trên, ghi commit tích hợp, actual, Pass/Fail, người chạy, ngày,
minh chứng và link lỗi nếu có. Chưa commit/push/mở PR hoặc đổi trạng thái Jira.


## CTMS-17 — đồng bộ replay P08 trả 201 (08/12/2026)

Theo review leader trên PR #26, `POST /api/v1/bookings` trả **201 cả tạo mới lẫn
retry cùng account/key/payload**. Response vẫn giữ Booking ID/reference và expiry
ban đầu, trả trạng thái Booking hiện tại; không tạo Booking/hold khác hoặc gia hạn.
Khác payload với cùng key tiếp tục trả `409 IDEMPOTENCY_CONFLICT`.
`POST .../payment-attempts` của P09 vẫn trả 201 lần đầu, 200 khi replay.

Đã sửa controller, kỳ vọng API/tests và hướng dẫn P08 trong README này. Không đổi
service giữ ghế, schema, transaction, Trip/Identity hay frontend. Hoàng cần đồng bộ
FE P08 theo status 201; vẫn giữ cùng key/payload qua lỗi mạng hoặc refresh CSRF.

Kiểm chứng trên Java 21/PostgreSQL 16 riêng, project `team11-huy-ctms17-test`:

- RED: test replay nhận 200 trong khi kỳ vọng 201.
- GREEN: **24 tests PASS**: 16 unit (controller/service/selection) + 8 PostgreSQL IT,
  không failure/error/skip. IT mới gọi qua HTTP MVC/security filters thật, xác nhận
  mới/retry/Expired đều 201, cùng ID/expiry, DB chỉ một Booking/ghế/allocation và
  payload khác trả 409. Các ca concurrency, rollback và expiry P08 hiện có vẫn pass.
- Lệnh mục tiêu: `sh ./mvnw -B -ntp -Dtest=BookingHoldControllerTests,BookingHoldServiceTests,BookingSelectionTests -Dit.test=BookingHoldIT test-compile surefire:test failsafe:integration-test failsafe:verify`.
  Lượt chạy dùng Maven cache và settings Central ngoài repo như checkpoint P06.
- Minh chứng ngoài source: `/tmp/ctms17-replay-fix/red.log`, `green.log`.
  Không chạy lại full backend hoặc FE cho thay đổi response nhỏ này; số 721 phía trên
  là checkpoint trước sửa replay, không được báo thành kết quả mới.

Còn chờ port Trip/contact Identity, version migration và ghép session/FE thật như
đã liệt kê. Phiên HTTP trong IT dùng authentication test; chưa nghiệm thu P02/P08 E2E.
Kết quả trên là checkpoint trước khi tách PR; xem mô tả PR để biết kiểm chứng trên nhánh tách.

## CTMS-19 — P06: lịch sử Booking và vé điện tử (08/12/2026)

Checkpoint mới này bổ sung P06 sau checkpoint CTMS-18/20 ở trên. Phạm vi là
**backend, port và demo HTTP**, chưa gồm giao diện `my-bookings`. P06 không tạo vé,
không cleanup, không gọi VNPay và không thay trạng thái khi đọc.

### Người nhận bắt đầu từ đâu

1. Đọc hai API dưới đây và schema `BookingHistory*` trong
   [OpenAPI](../../../../../../../../../../docs/contracts/openapi.yaml).
2. Dựng demo theo mục P09/P10 phía trên: DB tmpfs riêng, seed Account → Trip → Booking;
   schema V1–V4 → P08 → P09 → P09 contract upgrade. P06 không thêm DDL/migration.
3. Dùng phiên Passenger thử nghiệm, tạo Booking và thanh toán qua provider HTTP giả lập.
4. Gọi danh sách → chi tiết → thử Passenger khác → thử lịch sử rỗng/lỗi đọc.
5. Hoàng dùng JSON cho slot `my-bookings`; Đức Hiếu rà vé và ba ca P06.

Code chính: [controller](api/BookingHistoryController.java),
[application](application/BookingHistoryService.java),
[truy vấn Booking](infrastructure/BookingRepository.java),
[port](contract/BookingQueryPort.java) và
[PostgreSQL IT](../../../../../../../test/java/vn/edu/team11/coach/booking/infrastructure/BookingHistoryIT.java).

### API cho Passenger

| API | Kết quả |
|---|---|
| `GET /api/v1/bookings?page=0&size=20` | `{items, page, size, totalItems, serverTime}`; chỉ Booking của phiên hiện tại |
| `GET /api/v1/bookings/{bookingId}` | `{booking, seats, refunds, reconciliation, serverTime}`; toàn bộ ghế/vé của Booking sở hữu |

Danh sách sắp `hold_created_at DESC, booking_id DESC`; page từ 0, size 1–100.
Từ chối query lạ, tham số lặp, số không hợp lệ và UUID sai bằng `400 INVALID_REQUEST`.
Không tồn tại và không sở hữu cùng `404 BOOKING_INACCESSIBLE`. Phiên thiếu/hết hạn:
401 theo security chung; sai role: 403. Lỗi nguồn/DB hoặc thiếu dữ liệu thiết yếu:
`503 BOOKING_HISTORY_UNAVAILABLE`; lỗi nội bộ khác: `500 INTERNAL_ERROR`.
Tất cả response của hai GET có `Cache-Control: no-store`, kể cả bị security từ chối.
Không mở thêm matcher công khai hoặc sửa mã lỗi của Identity.

`booking`/mỗi `items[]` gồm ID/reference, Booking status, Trip và tên hành trình/Stop,
giờ lên/xuống, số ghế, tổng VND, thời điểm tạo/expiry và trạng thái Payment/Refund/
Reconciliation riêng. Giờ lên/xuống là snapshot, xuất ISO-8601 với offset Việt Nam
`+07:00`; ngày lên thuộc Stop đã chọn, không phải mặc định ngày ở Stop đầu tuyến.

`seats[]` gồm `physicalSeatId`, `label`, `travellerName`, `fareAmountVnd`, `ticket`.
`ticket` là null nếu chưa phát; nếu đã phát gồm `ticketCode`, `status`, `issuedAt`,
`checkedInAt`. Vé CheckedIn đã dùng; vé Cancelled vẫn giữ mã và lịch sử. Không trả
Staff ID, thông tin gateway hoặc liên hệ tài khoản qua P06.

Payment summary dùng chung P09: tiền đã xác minh → Succeeded; chưa rõ → Unknown;
còn lượt chưa kết thúc → Pending; sau đó trạng thái terminal đã lưu; chưa thử → null.
Không suy Succeeded thành vé hợp lệ. `refundStatuses`/`reconciliationStatuses` là các
trạng thái thực tế riêng, không có bản ghi tương ứng thì `["NotRequired"]`. Chi tiết
`refunds`/`reconciliation` giữ từng nghĩa vụ/trường hợp, không gộp tiền dư vào giá vé.

### Cách thử HTTP

Dùng cùng API/provider của demo P09 trên loopback 18089/18090, có thể đổi port bằng
các biến môi trường Compose hiện có. Phiên dưới đây chỉ có trong test classpath,
không phải API đăng nhập production. `P09_DEMO_KEY` lấy từ môi trường, không commit.

```bash
API=http://127.0.0.1:18089
curl -sS -c /tmp/p06-x.cookies -X POST \
  -H "X-Demo-Key: $P09_DEMO_KEY" \
  "$API/__demo/session?accountId=aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1"
curl -sS -c /tmp/p06-y.cookies -X POST \
  -H "X-Demo-Key: $P09_DEMO_KEY" \
  "$API/__demo/session?accountId=aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2"

curl -i -b /tmp/p06-x.cookies "$API/api/v1/bookings?page=0&size=20"
curl -i -b /tmp/p06-x.cookies "$API/api/v1/bookings/$BOOKING_ID"
curl -i -b /tmp/p06-y.cookies "$API/api/v1/bookings/$BOOKING_ID"
```

Lấy `BOOKING_ID` từ create P08 hoặc `items[]`, không đặt ID mới tùy ý. Tạo/thanh toán
Booking theo curl P09 phía trên, nhớ CSRF cho các POST. GET P06 không cần CSRF.
Khách X thấy Booking/vé của X; Y nhận 404 giống UUID không tồn tại; Y chưa có Booking
nhận `items: []`. Không đăng nhập nhận 401. Query `?size=1&size=2` nhận 400.

Sau khi ghép nhánh CTMS-20, có thể gọi P10 khi preview cho phép rồi đọc lại P06: Booking/
Ticket Cancelled, mã vé cũ giữ nguyên và nghĩa vụ hoàn riêng. Chọn Trip còn **ít nhất
12 giờ** tại Stop lên để thử hủy Confirmed. Trong lượt chạy đầu Trip 501 chỉ còn dưới
12 giờ nên P10 từ chối đúng quy tắc; đã chuyển kịch bản sang Trip 503, không nới policy.
Dùng control Clock/provider test của P09 để gửi tiền sau expiry: Payment Succeeded,
không có Ticket mới, có ReviewRequired/Refund Pending. P06 không tự đổi Pending sang
Expired nếu cleanup chưa chạy.

Reset chỉ DB demo tmpfs theo hướng dẫn P09, không dùng `down -v` hoặc DB phát triển.
Các điều khiển lỗi/thời gian và adapter đọc chéo bảng chỉ nằm trong tests/demo.

### Port và dependency còn lại

`BookingQueryPort.getOwnedBookingFacts(reference, Requester)` tra reference không
phân biệt hoa/thường, tự kiểm tra Passenger/ownership. `Requester(accountId, role)` là
context consumer tạm do backend dựng từ session, không bind JSON. Khi Identity công
bố context chung, adapter ánh xạ tại ranh giới; không import principal private.

Facts chỉ gồm reference, hành trình/giờ, nhãn ghế và trạng thái riêng. Không trả tên,
contact, account/session ID, mã/token vé hoặc dữ liệu VNPay. Lỗi có kiểu
`BookingReadException`: LOGIN_REQUIRED, ACCESS_DENIED, BOOKING_INACCESSIBLE,
BOOKING_HISTORY_UNAVAILABLE hoặc INVALID_REQUEST. Hoàng hiển thị facts trực tiếp,
không đưa facts/reference vào Gemini. Method đếm Ticket phục vụ S01 giữ nguyên.

`BookingInputs.HistoryTrips.getHistoryFacts(keys)` nhận các bộ Trip/fromStop/toStop
đã đọc từ Booking, trả tên hành trình/Stop đã xác minh theo lô, cùng transaction đọc.
Không dùng điều kiện mở bán P07/P08: Trip Departed/Completed/Cancelled hoặc xe inactive
vẫn có lịch sử. Production chưa có adapter Trip này: thiếu nguồn trả 503; chỉ lịch sử
rỗng thật mới trả rỗng. Không lấy giờ/giá hiện tại để vá snapshot cũ bị thiếu.

- **Phương:** bàn giao port lịch sử thật; phần sửa Trip có lịch sử trên CTMS-24 vẫn chờ
  leader, chưa coi là quyết định được duyệt.
- **Trung Hiếu:** ghép P02/session và điều phối schema/version; PR #31 `7c6a071` đã sửa
  field errors và CSRF, task này không triển khai lại phần đó.
- **Đức Hiếu:** reviewer P06; Ticket/audit dùng chung nền P09 và PR #27, không có nguồn vé thứ hai.
- **Hoàng:** nối `my-bookings` và nhánh Booking P12; task này chưa nghiệm thu UI/AI.

### Kiểm chứng thực tế

Ngày 08/12/2026; người chạy: Codex automation theo yêu cầu Huy.

- Nhóm `BookingHistoryIT`: **18/18 PASS**, PostgreSQL 16, security filters thật; có
  ownership, paging, lỗi DB/nguồn/snapshot, overnight, port loại PII và coherent snapshot
  khi xác nhận/hủy/check-in đồng thời. Gateway mock không có tương tác.
- Full backend trên snapshot **main `b95dd51` + toàn bộ sửa local**: **721/721 PASS**,
  gồm 330 unit + 391 integration, 0 failure/error/skip. Nhánh gốc vẫn `CTMS-17-p08-hold-seat`
  tại `f0252e6`, chưa commit; không merge PR hoặc đổi nhánh để chạy kiểm tra.
- Lệnh thực tế: Compose project `team11-huy-ctms19-test`, `backend-test`, mount snapshot
  backend vào `/workspace`, chạy `sh ./mvnw -B -ntp clean verify -DfailIfNoTests=true`.
  Có `-s /verification-settings.xml -Daether.artifactResolver.simpleLrmInterop=true` ngoài
  repo để dùng Maven Central/cache test; không đổi pom, dependency hoặc skip tests.
- OpenAPI: 13 paths, mọi local reference hợp lệ; bốn GET PA4 giữ nguyên cấu trúc.

| Ca | Actual | Kết quả |
|---|---|---|
| TC5-P06-01 | Tạo Booking 2 ghế, thanh toán HTTP giả lập, list/detail trả 2 mã vé khác nhau cùng đúng tên/ghế/giờ/giá và trạng thái riêng | Pass — demo |
| TC5-P06-02 | Passenger khác gọi Booking và UUID thiếu đều nhận cùng 404; anonymous nhận 401 | Pass — demo |
| TC5-P06-03 | Khách chưa có Booking nhận rỗng; lỗi bảng Ticket trả 503; sau phục hồi đọc lại được. Khoản tiền muộn không hiện Ticket giả | Pass — demo |

Ba ca chạy qua **25 HTTP requests**. Có thêm đọc lại sau hủy: giữ mã vé, Ticket Cancelled,
Payment Succeeded và Refund Pending. Minh chứng request/response, log và bản snapshot
nằm ngoài source tại `/tmp/ctms19-evidence/` trên máy chạy; không commit cookie, key hoặc log.

Đây là **backend/API testable**, dùng provider HTTP giả lập, phiên test và adapter Trip
trong test classpath; không phải nghiệm thu merchant VNPay, P02/Trip adapter production,
UI P06 hoặc bản tích hợp cuối của nhóm. Chưa đánh dấu CTMS-19 Done, chưa cập nhật Jira,
commit, push hoặc mở PR. Không chạy FE checks vì không sửa frontend.

## CTMS-16/18 — API VNPay và P09

Phần P09 hiện có API, JDBC persistence và recovery, phát triển trên working tree
CTMS-17. Đây chưa phải bản ghép production: P08/P09 đang dùng schema proposal,
chưa có version Flyway được maintainer cấp, PaymentTrips/Passengers chưa có adapter
production. Không nạp proposal vào DB phát triển hoặc DB thật. Tests nạp chúng trong
schema PostgreSQL riêng, dùng cùng V1–V4; không sửa các migration đã chia sẻ.

### API và thứ tự sử dụng

1. Đăng nhập Passenger, lấy CSRF qua `GET /api/session/csrf`.
2. Tạo Booking bằng P08; giữ nguyên Booking ID và expiry ban đầu.
3. `POST /api/v1/bookings/{bookingId}/payment-attempts`, body bỏ trống hoặc `{}`,
   header `Idempotency-Key: <UUID>` và `X-CSRF-TOKEN`. Không gửi account/số tiền.
   Trả 201 lần đầu, 200 khi retry; response gồm attemptId, reference, attemptOrdinal,
   amountVnd, status, expiresAt, checkoutUrl, checkoutMode=SANDBOX, created.
4. Chuyển trình duyệt tới checkoutUrl. Retry cùng key trả attempt cũ, không đổi URL,
   số tiền hoặc expiry; URL null khi attempt/Booking không còn đủ điều kiện.
5. `GET /api/v1/bookings/{bookingId}/payment-status` đọc bookingStatus, serverTime,
   expiresAt, paymentStatus, attempts, tickets, reconciliation và refunds; không gọi mạng provider.
6. `POST /api/v1/bookings/{bookingId}/payment-reconciliation`, body trống hoặc `{}`,
   session/CSRF hợp lệ; trả 202 và đưa Pending vào lịch QueryDr. Cần bật recovery job
   để xử lý. Không tạo attempt mới, không gia hạn, không đồng nghĩa đã xác minh.

Cả ba route kiểm tra role/ownership. Không tồn tại/không thuộc Passenger cùng trả 404.
GET không lộ contact, request key, địa chỉ IP hoặc dữ liệu người khác. Browser errors
có `{code,message,fieldErrors}`; response controller có `Cache-Control: no-store`.

| HTTP | Code chính |
|---|---|
| 400 | INVALID_REQUEST — UUID/key thiếu, sai, lặp hoặc gửi body không được hỗ trợ |
| 401/403 | Thiếu phiên, sai role hoặc CSRF; sử dụng security hiện có |
| 404 | BOOKING_NOT_FOUND |
| 409 | IDEMPOTENCY_CONFLICT, BOOKING_NOT_PAYABLE, PAYMENT_PENDING, PAYMENT_ATTEMPTS_EXHAUSTED, PAYMENT_AMOUNT_UNSUPPORTED |
| 503 | PAYMENT_UNAVAILABLE — thiếu config/port/schema hoặc không truy xuất được DB |

Tối đa ba attempts/Booking, một Pending; Pending không rõ kết quả không được đổi
thành Failed vì timeout. VNPay không hỗ trợ số tiền 0 ở luồng này; P08 vẫn cho phép
fare cấu hình bằng 0, P09 trả PAYMENT_AMOUNT_UNSUPPORTED thay vì tự giả thanh toán.

### IPN, Return và mất kết nối

Chỉ mở công khai đúng GET `/api/v1/payments/vnpay/ipn` và
`/api/v1/payments/vnpay/return`; method ghi, suffix `/private` và các route khác
không được mở rộng. IPN là server-to-server, không phụ thuộc session Passenger.
Return chỉ xác minh và trả `CHECK_PAYMENT_STATUS`, không ghi Payment hay phát vé.
Frontend phải đăng nhập và đọc status đã lưu; không tin query từ redirect.

IPN xác minh checksum trước khi tìm attempt, sau đó đối chiếu merchant/reference/
amount. Kết quả hợp lệ được lưu vào inbox trong transaction riêng. Transaction áp dụng
khóa Trip → Booking rồi ghi tiền, xác nhận Booking/allocations và một Ticket Valid cho
mỗi BookingSeat nguyên tử. Không gọi provider trong transaction giữ khóa.

IPN trả `{RspCode,Message}`: 00 mới xử lý, 02 lặp đã xử lý, 01 không tìm thấy,
04 sai tiền, 97 chữ ký/dữ liệu xác minh sai, 99 lỗi xử lý. Chỉ trả 00/02 sau commit;
lỗi ghi vé rollback tiền/Booking/vé của lần áp dụng, inbox vẫn còn để recovery thử lại.
Unique provider transaction ID và Ticket/BookingSeat bảo vệ xử lý lặp/đồng thời.

- Mất response tạo attempt: gửi lại cùng key; không tạo lượt thanh toán khác.
- Mất mạng/đóng tab/hết session: Booking/attempt trong DB vẫn còn. IPN/recovery tiếp tục;
  đăng nhập lại cùng tài khoản để đọc kết quả. Hết session không xóa Booking.
- Khi xử lý kết quả, dùng thời gian sau khóa; `asOf >= expiresAt` là không đủ điều kiện,
  kể cả cleanup trễ hoặc vnp_PayDate ghi trước expiry. Không khôi phục hold đã mất.
- Tiền muộn, Booking Cancelled, allocation mất/xung đột hoặc tiền dư: lưu khoản tiền,
  ReviewRequired và Refund Pending toàn bộ khoản chưa phục vụ, không phát vé.
- Callback Failed/Pending cũ không hạ Succeeded. Hoàn tiền thực hiện ngoài ứng dụng;
  Refund Pending chỉ là nghĩa vụ được ghi nhận, không phải đã chuyển tiền.

### Cấu hình và recovery

Dùng biến `VNPAY_ENABLED`, `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`,
`VNPAY_PAYMENT_URL`, `VNPAY_QUERY_URL`, `VNPAY_RETURN_URL`, `VNPAY_TIMEOUT`.
Không ghi secret vào repo/log. URL payment/query production code chỉ cho host Sandbox
và HTTPS; test sử dụng gateway riêng với HTTP server local, không nới validator runtime.
IPN HTTPS được đăng ký ở merchant VNPay, không phải tham số tùy ý trong checkout.

Worker mặc định tắt khi schema chưa sẵn sàng. Sau khi cấp migration và ghép ports thật,
bật `PAYMENT_RECOVERY_ENABLED=true`. Các mặc định:
`PAYMENT_RECOVERY_INTERVAL=PT30S`, `PAYMENT_RECOVERY_BATCH=20`,
`PAYMENT_RECOVERY_MAX_BACKOFF=PT5M`, `PAYMENT_REVIEW_AFTER=PT24H`,
`PAYMENT_REVIEW_INTERVAL=PT1H`, `VNPAY_TIMEOUT=PT10S`.

Worker xử lý inbox chưa hoàn tất, claim các Pending bằng SKIP LOCKED và lease trong
DB, commit claim rồi mới gọi QueryDr. Crash làm lease hết hạn và worker khác tiếp tục.
Timeout, HTTP lỗi, query không tìm thấy hoặc không xác minh được vẫn là Pending.
Sau 24 giờ chưa rõ, gắn ReviewRequired và giảm tần suất xuống mỗi giờ; không cho trả
lại song song. POST reconciliation chỉ lên lịch kiểm tra, GET status không có side effect.
QueryDr dùng checksum nối trường bằng `|`, khác canonical query PAY.

### Kiểm tra và giới hạn bàn giao

`VnpayGatewayTests` kiểm tra chữ ký/Unicode/amount/tamper/duplicate/config.
`PaymentWorkflowIT` dùng PostgreSQL thật, security filters và một HTTP provider local:
create/status/IPN qua HTTP, session JDBC bị xóa, retry, tranh attempts, callback lặp,
IPN/query đồng thời, query timeout/lỗi/chưa rõ, expiry trước/đúng/sau và lúc chờ khóa,
cleanup, mất allocation, xe inactive, lỗi ghi vé/rollback, inbox recovery, khoản dư,
ownership/CSRF, Return không ghi và unique constraints. Concurrency dùng latch/barrier.

```bash
docker compose -p team11-huy-payment-test -f compose.test.yaml run --rm backend-test
docker compose -p team11-huy-payment-test -f compose.test.yaml down
```

Trình tự nghiệm thu tối thiểu: (1) thành công + IPN lặp chỉ phát một bộ vé;
(2) mất phiên/response, cùng key và QueryDr phục hồi; (3) expiry khi query đang chờ,
ghi tiền/đối soát/hoàn nhưng không có vé. Ca thật phải ghi actual, Pass/Fail, người chạy,
ngày và minh chứng; kết quả giả lập không thay minh chứng merchant Sandbox.

Còn cần: Trung Hiếu cấp migration/config HTTPS và rà security; Phương triển khai
PaymentTrips khóa theo protocol chung và trả trạng thái Trip không đánh đồng xe inactive
với hủy chuyến; Đức Hiếu rà ticketCode/status/schema trước ghép S02/S03. Ticket dùng
`TK-` + UUID uppercase không dấu gạch, trạng thái Valid/CheckedIn/Cancelled; đây là
contract đề xuất của P09, chưa tuyên bố đã nối Staff adapter. Hoàng nhận API để ghép UI.
Ở checkpoint CTMS-18 chưa có P10; nhánh CTMS-20 bổ sung riêng P10/hook S04. Chưa làm UI, API check-in hoặc chuyển tiền hoàn; chưa chạy merchant Sandbox thật.

Tài liệu provider: https://sandbox.vnpayment.vn/apis/docs/thanh-toan-pay/pay.html và
https://sandbox.vnpayment.vn/apis/docs/truy-van-hoan-tien/querydr%26refund.html.

Kết quả thực thi ngày 07/12/2026, base `f0252e6` + working tree CTMS-17/P09:
full backend verify Java 21/PostgreSQL 16 **651 tests PASS** (328 unit + 323 integration),
0 failure/error/skip. Nhóm mới gồm 13 gateway tests và 28 PaymentWorkflowIT cases.
Lệnh Compose phía trên đã chạy và đã `down` đúng project test, không xóa volume.
Log máy chạy nằm ngoài commit tại `/tmp/ctms18-full-verify-final.log`; JUnit XML trong
`src/backend/target/surefire-reports` và `failsafe-reports`. Đây là kết quả HTTP provider
giả lập, không phải giao dịch Sandbox thật hoặc nghiệm thu adapter liên module.
Ghi nhận tại checkpoint 07/12: proposal S02/S03 đề xuất cột Booking/Trip/seat trên Ticket
và check-in audit. Bản đối chiếu contract bên dưới bổ sung Ticket/audit theo CTMS-9; vẫn cần Đức Hiếu ghép adapter.

## CTMS-18 — bản hoàn thiện backend và demo ngày 08/12/2026

### Những điểm ghép đã áp dụng

- Gateway được khai báo duy nhất tại `BookingConfiguration`, cùng vị trí CTMS-16/PR #25;
  `PaymentConfiguration` chỉ cấu hình recovery. Không thêm dependency hay Flyway version.
- Proposal P09 ràng buộc attempt với đúng account, amount và expiry của Booking;
  transaction phải khớp số tiền attempt. ID giao dịch VNPay là số nguyên dương được
  chuẩn hóa, nên `000123` và `123` không tạo hai khoản tiền.
- Sau khi lấy khóa và đọc facts, backend lấy lại thời gian ngay trước xác nhận.
  Đúng expiry không cấp vé. Inactive Vehicle không vô hiệu hold cũ; Trip Cancelled thì chặn.
- Inbox có `next_retry_at`, `retry_count`, `last_error_code`; lỗi áp dụng dùng mã
  `APPLY_FAILED` và backoff, không chiếm mãi đầu batch. Cả inbox/query dùng token + lease;
  chỉ worker còn đúng token được cập nhật lịch và xóa claim. Side effects vẫn được
  bảo vệ bằng khóa Booking, trạng thái inbox và unique transaction/Ticket.
- Ticket/audit tuân theo quyết định CTMS-9 comment 10025: Ticket giữ Booking/Trip/ghế
  và composite FK tới BookingSeat/Booking. Audit giữ Booking/Trip/Stop lên, composite FK
  tới Ticket và Stop lên lưu trong Booking. CheckedIn bắt buộc staff/time; Valid chưa check-in;
  Cancelled giữ lịch sử. P09 chỉ phát vé, Đức Hiếu sở hữu adapter/API check-in.
- Mã sinh mới `TK-` + UUID hex uppercase; lookup/unique không phân biệt hoa thường.
  Mã fixture cũ 1–64 ký tự `[A-Za-z0-9-]` vẫn hợp lệ, không bị ép đổi sang mã sinh mới.
- `BookingQueryPort.getTicketCountsByTripIds(List<UUID>)` và các DTO/exception giữ đúng
  proposal PR #35, head `6f0b7115`. Provider `BookingTicketQueries` tham gia transaction
  caller (`MANDATORY`), đếm Valid + CheckedIn, CheckedIn là tập con, bỏ Cancelled.
  Chỉ trả 0 sau truy vấn thành công; lỗi DB trả `BookingTicketRetrievalException`.
  Contract này còn provisional bên S01; không ghép nguyên PR #35 hoặc tuyên bố đã nối S01.
- OpenAPI: `docs/contracts/openapi.yaml` bổ sung năm path P09, quyền, lỗi và DTO;
  giữ nguyên bốn GET PA4. P08 replay 201 theo review PR #26 là prerequisite CTMS-17
  riêng ở checkpoint này; đã được sửa trong cập nhật CTMS-17 bên dưới.

### Dựng demo API riêng

Chạy từ **root repo**, cần Docker Compose và Python 3 để đọc JSON trong các lệnh dưới.
Runner `src/backend/src/test/java/vn/edu/team11/coach/booking/demo/PaymentApiDemo.java`
và `DemoVnpayProvider.java` chỉ thuộc test classpath, không đóng vào JAR production.
Demo dùng phiên Passenger thử nghiệm qua X-Demo-Key, **không phải login thật**:
Account fixture vẫn disabled và không có mật khẩu sử dụng được.
Các adapter đọc Trip/Identity bằng JDBC trong runner là doubles của demo, không phải
implementation production hoặc bàn giao thay owner.

```bash
export P09_DEMO_KEY="$(python3 -c 'import secrets; print(secrets.token_hex(16))')"
export P09_DEMO_API_PORT=18089
export P09_DEMO_PROVIDER_PORT=18090
export API="http://127.0.0.1:$P09_DEMO_API_PORT"
export PROVIDER="http://127.0.0.1:$P09_DEMO_PROVIDER_PORT"
mkdir -p /tmp/ctms18-api-demo

docker compose -p team11-huy-p09-demo -f compose.p09-demo.yaml up -d
docker compose -p team11-huy-p09-demo -f compose.p09-demo.yaml logs -f api
```

Dừng theo dõi logs bằng Ctrl+C sau `Started PaymentApiDemo`. API/provider chỉ publish
loopback; PostgreSQL dùng tmpfs, không mở port DB. `P09_DEMO_DB_PASSWORD` đổi được
qua môi trường, mật khẩu mặc định chỉ cho DB demo biệt lập này. Hai port bên host đổi
bằng biến trên; port nội bộ giữ cố định. Chưa có UI.

Runner nạp schema proposal và **Account → Trip PA5** trong cùng transaction trên DB
mới; Booking được tạo qua API P08 phía dưới. Fixture PA5 lấy nguyên từ main `b95dd51`
(`fixtures/pa5_trip_demo.sql`): 29/45/16/34 ghế, tổng 124, giữ UUID của Phương.
Restart API giữ DB và không seed lặp; Clock được khởi tạo lại theo thời gian máy.
Để lặp ca test expiry nên reset toàn bộ demo theo cuối mục này.

### Luồng curl: session → Booking → attempt → kết quả → status

```bash
curl -fsS -c /tmp/ctms18-api-demo/cookies -H "X-Demo-Key: $P09_DEMO_KEY" \
  -X POST "$API/__demo/session?accountId=aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1"
curl -fsS -b /tmp/ctms18-api-demo/cookies -c /tmp/ctms18-api-demo/cookies \
  "$API/api/session/csrf" > /tmp/ctms18-api-demo/csrf.json
export CSRF="$(python3 -c 'import json; print(json.load(open("/tmp/ctms18-api-demo/csrf.json"))["token"])')"
curl -fsS -H "X-Demo-Key: $P09_DEMO_KEY" "$API/__demo/catalog"

# Xe 16 ghế; chọn hai ghế đầu theo manifest PA5, chặng đầu đến cuối.
cat > /tmp/ctms18-api-demo/selection.json <<'JSON'
{"tripId":"21000000-0000-4000-8000-000000000503","fromStopId":"21000000-0000-4000-8000-000000000101","toStopId":"21000000-0000-4000-8000-000000000104","seats":[{"physicalSeatId":"21000000-0000-4000-8000-000000001075","travellerName":"Demo One"},{"physicalSeatId":"21000000-0000-4000-8000-000000001076","travellerName":"Demo Two"}]}
JSON
curl -fsS -b /tmp/ctms18-api-demo/cookies -H "X-CSRF-TOKEN: $CSRF" \
  -H 'Content-Type: application/json' --data-binary @/tmp/ctms18-api-demo/selection.json \
  "$API/api/v1/bookings/preview" > /tmp/ctms18-api-demo/preview.json
python3 - <<'PY'
import json
p='/tmp/ctms18-api-demo/'
s=json.load(open(p+'selection.json'))
s['expectedTotalAmountVnd']=json.load(open(p+'preview.json'))['totalAmountVnd']
json.dump(s,open(p+'create.json','w'))
PY
curl -fsS -b /tmp/ctms18-api-demo/cookies -H "X-CSRF-TOKEN: $CSRF" \
  -H "Idempotency-Key: $(python3 -c 'import uuid; print(uuid.uuid4())')" \
  -H 'Content-Type: application/json' --data-binary @/tmp/ctms18-api-demo/create.json \
  "$API/api/v1/bookings" > /tmp/ctms18-api-demo/booking.json
export BOOKING_ID="$(python3 -c 'import json; print(json.load(open("/tmp/ctms18-api-demo/booking.json"))["bookingId"])')"
export PAYMENT_KEY="$(python3 -c 'import uuid; print(uuid.uuid4())')"

curl -fsS -b /tmp/ctms18-api-demo/cookies -H "X-CSRF-TOKEN: $CSRF" \
  -H "Idempotency-Key: $PAYMENT_KEY" -X POST \
  "$API/api/v1/bookings/$BOOKING_ID/payment-attempts" > /tmp/ctms18-api-demo/attempt.json
export REFERENCE="$(python3 -c 'import json; print(json.load(open("/tmp/ctms18-api-demo/attempt.json"))["reference"])')"
export CHECKOUT_URL="$(python3 -c 'import json; print(json.load(open("/tmp/ctms18-api-demo/attempt.json"))["checkoutUrl"])')"
curl -fsS "$CHECKOUT_URL"
curl -fsS -H "X-Demo-Key: $P09_DEMO_KEY" -H 'Content-Type: application/json' \
  --data "{\"reference\":\"$REFERENCE\",\"outcome\":\"success\",\"delivery\":\"duplicate\"}" "$PROVIDER/control"
curl -fsS -b /tmp/ctms18-api-demo/cookies "$API/api/v1/bookings/$BOOKING_ID/payment-status"
```

Expected: create Booking/attempt 201, payment replay cùng key 200; Confirmed, hai Ticket
Valid; provider trả lần đầu RspCode 00, lần lặp 02. Retry không đổi attempt/expiry;
sau Confirmed checkoutUrl null. GET status không có contact/key/IP.

### Cách thử các lỗi, expiry và recovery

Tạo **Booking mới với ghế FREE khác** hoặc reset demo giữa các ca; không tái dùng
Booking đã Confirmed để thử thành công lần đầu. Dùng catalog/P07 để lấy ghế xe 34
(Trip `...000504`); không gửi ghế xe 16 cho xe 34.

Điều khiển provider `POST $PROVIDER/control` với X-Demo-Key, JSON có reference:

| Trường | Giá trị và tác dụng |
|---|---|
| outcome | success / failure / cancel / unknown |
| delivery | send / duplicate / drop; drop giữ kết quả cho QueryDr, không gửi IPN; gửi lại bằng send để mô phỏng IPN trễ |
| query | normal / error (503) / timeout / malformed; không đổi Pending thành Failed vì không rõ kết quả |
| badSignature | Chuỗi `"true"`: IPN chữ ký sai, RspCode 97, không cập nhật tiền/vé |
| amount | Chuỗi đơn vị VNPay VND×100; sai tiền trả 04, không xác nhận Booking |
| transactionNo | Chuỗi số dương, dùng để thử trùng giao dịch hoặc tiền dư |

Provider ký PAY/QueryDr thật bằng secret tổng hợp trong test, backend đi qua HTTP và
bộ xác minh thật. Các control này không tồn tại trong production.

```bash
# Bỏ IPN nhưng provider đã ghi thành công.
curl -fsS -H "X-Demo-Key: $P09_DEMO_KEY" -H 'Content-Type: application/json' \
  --data "{\"reference\":\"$REFERENCE\",\"outcome\":\"success\",\"delivery\":\"drop\"}" "$PROVIDER/control"
curl -fsS -b /tmp/ctms18-api-demo/cookies -H "X-CSRF-TOKEN: $CSRF" -X POST \
  "$API/api/v1/bookings/$BOOKING_ID/payment-reconciliation"
curl -fsS -H "X-Demo-Key: $P09_DEMO_KEY" -X POST "$API/__demo/recover"
curl -fsS -b /tmp/ctms18-api-demo/cookies "$API/api/v1/bookings/$BOOKING_ID/payment-status"

# Ca riêng: vừa tạo Booking/attempt mới, tăng Clock đúng 600 giây trước khi gửi success.
curl -fsS -H "X-Demo-Key: $P09_DEMO_KEY" -X POST "$API/__demo/clock?seconds=600"
```

Clock demo đứng yên giữa các lệnh; advance nhận 0..86400 giây, không chỉnh lùi.
Tại/sau expiry: có tiền thì Succeeded ở attempt, Booking không Confirmed, không Ticket,
có ReviewRequired và đúng một Refund Pending toàn bộ tiền chưa phục vụ. Cleanup mặc
định tắt để chứng minh không phụ thuộc job. `/__demo/recover` chạy worker trực tiếp,
không chờ lịch. Timeout simulator chủ động trì hoãn response để tạo lỗi mạng; tests
concurrency nghiệp vụ vẫn dùng latch/barrier, không sleep tạo race.

Đóng terminal/mất cookie không xóa Booking; dùng cùng account tạo session thử lại rồi
lấy CSRF mới. Gửi lại create attempt bằng **PAYMENT_KEY cũ** sau mất response: cùng ID,
không tính thêm lượt. Một Pending chặn key mới; sau ba attempts kết thúc thì không tạo
lượt thứ tư. Không mở attempt mới khi kết quả còn unknown.

### Reset và bàn giao

```bash
docker compose -p team11-huy-p09-demo -f compose.p09-demo.yaml down
docker compose -p team11-huy-p09-demo -f compose.p09-demo.yaml up -d
```

Tmpfs mất theo container DB; dựng lại tự migrate/seed và sinh ngày Trip mới. Không dùng
`down -v`, không đụng project/volume phát triển. File JSON/cookie/log giữ ngoài source;
không đưa cookie hoặc secret merchant vào PR.

| Người nhận | Đầu ra / phần còn cần ghép |
|---|---|
| Trung Hiếu | Proposal P08/P09, callback matcher và OpenAPI; cần version migration, Identity contact adapter, session thật, merchant + IPN HTTPS |
| Phương | Consumer `BookingInputs.PaymentTrips`; cần adapter khóa Trip→Vehicle trong transaction caller, facts P09 giữ hold cũ khi Vehicle inactive, đồng bộ đổi/hủy Trip |
| Đức Hiếu | Ticket/audit DDL, mã TK, status, vé phát qua simulator và counts đúng chữ ký #35; cần ghép adapter S01/S02/S03, không đọc Succeeded như vé hợp lệ |
| Hoàng | Năm API P09, key/replay/status trong OpenAPI; cần nối payment slot sau khi session/ports thật sẵn sàng, không có UI mới trong task này |

Chưa nghiệm thu Sandbox merchant/IPN HTTPS thật, chưa tích hợp ports production,
chưa đóng CTMS-18. Schema proposal không tự nạp khi khởi động ứng dụng production;
recovery mặc định tắt. Không có fake-success fallback trong JAR production.

### Kết quả kiểm chứng bản 08/12/2026

- Người chạy: **Codex trên máy Huy**, ngày **08/12/2026**; đây là thực thi tự động
  bằng API, không ghi thay kết quả QA thủ công của thành viên khác.
- Branch làm việc vẫn `CTMS-17-p08-hold-seat`, HEAD `f0252e6`, toàn bộ sửa chưa commit.
  Main xác minh được là `b95dd51db80f124ec2cbb59686970d562ae2e179`.
  `git fetch` gặp ref checkpoint local hỏng, nên không sửa ref/merge nhánh: tạo bản
  tương thích riêng từ `git archive b95dd51`, chép diff + file mới vào, rồi verify.
- Lệnh full đã chạy trên bản tương thích main tại `/tmp/ctms18-main-compat-20261208`:

  ```bash
  docker compose -p team11-huy-payment-test -f /tmp/ctms18-main-compat-20261208/compose.test.yaml run --rm backend-test
  docker compose -p team11-huy-payment-test -f /tmp/ctms18-main-compat-20261208/compose.test.yaml down
  ```

  **669 tests PASS: 328 unit + 341 integration, 0 failures/errors/skips, BUILD SUCCESS**.
  Java 21, PostgreSQL 16; gồm `PaymentWorkflowIT` 36 ca và `PaymentSchemaUpgradeIT`
  2 ca DB mới/V4 có lịch sử. Tất cả source backend trong working tree hiện tại đã có
  trong bản tương thích này; sau verify chỉ bổ sung ví dụ OpenAPI/README.
- TDD: bốn test mới ban đầu thất bại đúng nguyên nhân ID giao dịch/expiry trong lúc
  đọc facts/amount-account FK/check-in constraints; sau sửa đều pass. Có thêm claim
  token cũ/mới, backoff inbox, counts và lỗi DB không trả 0.
- Demo reset/reseed thành công, giữ nguyên dữ liệu ngoài project demo; thực thi 39
  requests trên hai xe 16 và 34 ghế, dùng provider HTTP giả lập:

| Ca | Actual | Kết quả |
|---|---|---|
| TC5-P09-01 | Booking/attempt 201; replay 200 giữ ID/expiry; success Confirmed + 2 Valid Ticket; callback lặp 02 không thêm vé | PASS |
| TC5-P09-02 | Sai chữ ký 97, sai amount 04, redirect giả bị từ chối; không phát vé; drop IPN → reconciliation 202 → QueryDr qua HTTP → Confirmed + 2 vé | PASS |
| TC5-P09-03 | Advance đúng 600 giây rồi success lặp: Booking không Confirmed, 0 vé, đúng 1 Refund Pending toàn bộ khoản chưa phục vụ | PASS |

- Anonymous status 401, write không CSRF 403, suffix callback `/private` 401.
  Tests PostgreSQL/security còn kiểm tra role/ownership, mất session, giới hạn attempts,
  IPN/query đồng thời, lỗi phát vé rollback, recovery và trước/đúng/sau expiry.
- OpenAPI parse được, các `$ref` nội bộ resolve; đối chiếu cấu trúc bốn GET cũ không đổi.
  `git diff --check` sạch; file cá nhân `OngSuSu.md` giữ nguyên bytes. Không sửa frontend,
  không chạy FE checks. Không commit/push/mở PR hoặc đổi Jira.

Minh chứng ngoài source trên máy chạy:
`/tmp/ctms18-hardening-red.log`, `/tmp/ctms18-hardening-green.log`,
`/tmp/ctms18-full-verify-20261208.log`,
`/tmp/ctms18-main-compat-20261208/src/backend/target/{surefire-reports,failsafe-reports}`,
`/tmp/ctms18-acceptance-final-20261208/{http-evidence.json,summary.json,database.txt}`,
`/tmp/ctms18-demo-reset.log`. Các bằng chứng lần đầu vẫn giữ tại
`/tmp/ctms18-acceptance-20261208/`. Đây là local artifacts, cần đính kèm đã làm sạch
khi được giao xuất bản; chưa phải evidence trên GitHub/Jira.

Mức đạt: **backend/API testable với PostgreSQL và provider HTTP giả lập**.
Chưa có giao dịch merchant Sandbox/IPN HTTPS thật, production adapters hoặc migration
được cấp version; chưa đánh dấu tích hợp production hoặc CTMS-18 Done.

## CTMS-20 — Hủy Booking P10 và hook Booking S04

### API, luồng xử lý và chính sách

Hai POST dưới `/api/v1/bookings/{bookingId}`, yêu cầu Passenger sở hữu Booking,
session và CSRF như P08/P09. Không mở thêm matcher công khai. Mọi response controller
có `Cache-Control: no-store`; không nhận account, role hoặc số tiền thanh toán từ client.

| API | Request | Response |
|---|---|---|
| `/cancellation-preview` | Body trống hoặc `{}` | 200: Booking/reference/status, serverTime, boardingTime, toàn bộ ghế/vé, eligible/reasonCodes, paidFareAmountVnd, refundAmountVnd, cancellationChargeVnd |
| `/cancel` | Xác nhận và quote expected bên dưới | 200 lần đầu/lặp: Booking Cancelled, cancellationId/cancelledAt/source, snapshot fare/refund/phí, refundStatus và refunds hiện tại |

```json
{
  "confirmed": true,
  "expectedBookingStatus": "Confirmed",
  "expectedRefundAmountVnd": 270000,
  "expectedCancellationChargeVnd": 30000
}
```

Luồng: session/ownership → đọc preview cùng snapshot → người dùng xác nhận → khóa
Trip qua port → Booking → Ticket tăng dần → đọc lại và tính tiền phía server → so quote
→ hủy Booking/vé, release đúng allocations, ghi cancellation/refund → kiểm tra lại thời
điểm → commit. Không gọi VNPay trong luồng hủy. Preview không ghi hoặc chạy cleanup.

- Pending còn hiệu lực hủy được; chưa thanh toán thì hoàn/phí 0. Đúng expiry đã hết
  hiệu lực dù status còn Pending vì cleanup chưa chạy. Không gia hạn hold khi hủy.
- Confirmed cần còn **ít nhất 12 giờ tại Stop lên đã chọn**, không có vé CheckedIn.
  Giờ hiện tại lấy qua consumer port vận hành, không dùng P07 gate hoặc giờ Stop đầu
  để thay mốc này; xe inactive không tự cấm hủy Booking.
- `eligible=false` trong preview vẫn 200 với `BOOKING_EXPIRED`,
  `CANCELLATION_CUTOFF_PASSED`, `TICKET_ALREADY_CHECKED_IN` hoặc `ALREADY_CANCELLED`.
  Thiếu dữ liệu để xác minh trả 503, không tạo quote có giá giả.
- Nếu Pending vừa chuyển Confirmed giữa preview/cancel, trả 409 và yêu cầu xem lại;
  không tự áp phí 10% mà khách chưa đồng ý. Expected chỉ là điều kiện đối chiếu,
  không phải số tiền đáng tin. Gửi lại khi đã Cancelled trả kết quả đã lưu, không cần key mới.
- Chỉ hủy cả Booking. Payment Succeeded vẫn giữ Succeeded; Ticket riêng chuyển Cancelled.
  Không xóa inbox hoặc dừng đối soát attempt unknown. Tiền tới sau hủy qua P09,
  không cấp vé và có nghĩa vụ hoàn toàn bộ khoản chưa phục vụ.

| HTTP | Code |
|---|---|
| 400 | INVALID_REQUEST — JSON/UUID/kiểu sai, duplicate key, trường lạ, thiếu quote hoặc confirmed không phải true |
| 401/403 | UNAUTHENTICATED / ACCESS_DENIED / CSRF theo cấu hình chung |
| 404 | BOOKING_NOT_FOUND — không tồn tại và không thuộc Passenger cùng kết quả |
| 409 | CANCELLATION_PREVIEW_CHANGED hoặc CANCELLATION_NOT_ALLOWED |
| 503 | CANCELLATION_UNAVAILABLE — thiếu schema/adapter hoặc dữ liệu không xác minh được |
| 500 | INTERNAL_ERROR |

### Nguồn tiền và schema proposal

Thứ tự proposal trong DB test/demo: **V1–V4 → P08 → P09 → P09 contract upgrade → P10**.
P09 gồm `fixtures/booking_p09_schema_proposal.sql` rồi `fixtures/booking_p09_contract_upgrade.sql`; P10 thêm `fixtures/booking_p10_schema_proposal.sql`. Chưa có Flyway version chính thức.
Không sửa các migration đã chia sẻ; không nạp proposal vào DB phát triển/thật.

- `booking.fulfilled_by_transaction_id` liên kết đúng khoản tiền đã xác nhận Booking/
  phát vé, được P09 lưu trong cùng transaction. Khoản thành công dư không ghi đè liên kết.
  Confirmed thiếu nguồn, nguồn sai Booking/amount hoặc thiếu bộ vé hợp lệ trả unavailable;
  không chọn attempt mới nhất hay suy giá vé bằng tổng tất cả khoản tiền.
- `booking_cancellation` unique theo Booking, lưu source Passenger/Operator, actor,
  lý do, thời điểm và snapshot tiền. Hủy lặp không tạo event/refund mới.
- Hoàn Passenger = `floor((9 × F + 5) / 10)` trên **cả Booking**; implementation chia
  thương/dư để tránh overflow. Tổng 100.005 → hoàn 90.005, phí 10.000; không làm tròn
  từng ghế. Quy tắc 12 giờ/90% là nghiệp vụ UC, không cấu hình tùy ý bằng môi trường.
- RefundRequest chuyển từ unique một row/source sang unique `idempotency_key` của
  nghĩa vụ. Repository dùng chung cho P09/P10/S04 khóa nguồn tiền, cộng mọi nghĩa vụ
  Pending/Completed/Failed đã ghi, rồi chỉ thêm phần thiếu tới target; không vượt tiền gốc.
  Failed vẫn là nghĩa vụ, không được xóa để tạo lại. Completed không bị sửa amount/status.
- Row hoàn cũ được thêm key `LEGACY:<refundId>`, giữ nguyên tiền/trạng thái. Không
  backfill nguồn phát vé cho Booking cũ bằng suy đoán. Không có nghĩa vụ thì NotRequired,
  không tạo row hoàn 0 VND. Không có API thực thi hoặc đánh dấu hoàn tiền xong.

Trong response cancel, `refundAmountVnd`/phí là snapshot của **lần hủy ban đầu**;
`refunds` gồm cả nghĩa vụ tiền muộn/thừa được P09 ghi sau đó. `refundStatus` là trạng
thái hiện tại: không row → NotRequired; có Failed → Failed; còn Pending → Pending;
còn lại → Completed. Cancelled không đồng nghĩa đã chuyển tiền hoàn.

### Hook S04 và phối hợp module

`BookingOperationsPort.cancelForOperatorTripCancellation(tripId, reason, requester)`
chỉ là port backend, không có HTTP S04 mới.

- Staff đã xác thực; `OperatorRequester` là DTO consumer tạm do backend dựng, không
  deserialize từ request Passenger và không thay thế contract Identity-owned chính thức.
- Caller Trip kiểm tra Scheduled, giữ khóa Trip, đổi Trip sang Cancelled rồi gọi hook
  trong **cùng transaction ghi/DataSource/manager**. Hook MANDATORY, từ chối read-only;
  kiểm tra lại Trip qua `BookingInputs.CancellationTrips`, không query bảng Trip production.
- Khóa các Booking theo UUID tăng dần, hủy Pending/Confirmed và release đúng allocations.
  Hủy cả Ticket CheckedIn nhưng giữ checked_in_at/staff/audit; hoàn 100% nguồn fare
  của Booking bị ảnh hưởng. Caller phải rollback cả thay đổi Trip khi hook lỗi.
- Booking Passenger đã hủy trước S04 không còn là Pending/Confirmed bị ảnh hưởng;
  giữ nguyên nghĩa vụ 90% đã ghi, không tự bù thêm 10%. Tiền mới tới muộn có nguồn
  transaction riêng và được P09 ghi nghĩa vụ hoàn 100% riêng.
- Result gồm tripId và số Booking/Ticket/allocation **mới thay đổi**; replay không ghi gì
  nên các counts mới là 0. Không sửa API check-in, trip status hoặc quyền A04.

| Người nhận | Phần đã có và phần ghép còn thiếu |
|---|---|
| Hoàng | Hai API P10, quote expected, 200 replay và refund tách biệt; chưa có UI P10/E2E giao diện |
| Phương | CancellationTrips: lockForCancellation, status, getCancellationFacts; hook S04 MANDATORY; cần adapter vận hành; caller S04 thật thuộc Trung Hiếu |
| Đức Hiếu | Ticket Cancelled bị loại counts; audit check-in được giữ; cần adapter/check-in thật cùng protocol khóa để nghiệm thu S03/P10/S04 |
| Trung Hiếu | Proposal P10 và nguồn tiền/refund idempotency; cần cấp version, ghép Identity context/session, caller S04 và review contract |

### Demo/curl P10

Dùng lại `compose.p09-demo.yaml`, project `team11-huy-p09-demo`, API 18089/provider 18090
và biến môi trường/lệnh session/CSRF ở phần CTMS-18. Không có UI hay fake-success bean
production. Demo nâng P09/P10 cũ bằng `booking_p09_contract_upgrade.sql`, rồi bổ sung bảng hủy nếu thiếu; Booking Confirmed cũ chưa có
chứng cứ liên kết phát vé vẫn không được suy nguồn tiền tự động.

Fixture riêng `fixtures/booking_p10_demo.sql` thêm hai Trip test, dùng lại xe/Stop/ghế
của Phương; **không sửa** giá hoặc UUID bốn Trip PA5 chuẩn:

| Trip test | Xe | Giá Stop0→Stop3 | Dùng cho |
|---|---|---:|---|
| `ca190000-0000-4000-8000-000000000701` | Xe 16 ghế PA5 | 150.000/ghế | Hai ghế trả 300.000, hoàn 270.000; thử biên 12 giờ |
| `ca190000-0000-4000-8000-000000000702` | Xe 34 ghế PA5 | 33.335/ghế | Ba ghế tổng 100.005, hoàn 90.005 |

Tạo Booking qua P08 rồi thanh toán qua provider demo như phần P09; giữ BOOKING_ID,
API, CSRF và cookie jar. Dùng catalog/P07 lấy ID ghế đúng Trip, không tự tính fare ở client.
Sau khi đã Confirmed:

```bash
curl -fsS -b /tmp/ctms18-api-demo/cookies -H "X-CSRF-TOKEN: $CSRF" -X POST \
  "$API/api/v1/bookings/$BOOKING_ID/cancellation-preview" > /tmp/ctms18-api-demo/cancellation-preview.json
python3 - <<'PY'
import json
p='/tmp/ctms18-api-demo/'
q=json.load(open(p+'cancellation-preview.json'))
json.dump({'confirmed':True,'expectedBookingStatus':q['bookingStatus'],
           'expectedRefundAmountVnd':q['refundAmountVnd'],
           'expectedCancellationChargeVnd':q['cancellationChargeVnd']},open(p+'cancel.json','w'))
PY
curl -fsS -b /tmp/ctms18-api-demo/cookies -H "X-CSRF-TOKEN: $CSRF" \
  -H 'Content-Type: application/json' --data-binary @/tmp/ctms18-api-demo/cancel.json \
  "$API/api/v1/bookings/$BOOKING_ID/cancel"
curl -fsS -b /tmp/ctms18-api-demo/cookies "$API/api/v1/bookings/$BOOKING_ID/payment-status"
```

Gửi lại cùng cancel.json: cùng cancellationId/thời điểm/snapshot tiền, không thêm refund.
P07 thấy ghế FREE nếu không có Booking khác chặn; payment-status giữ Succeeded và trả
Ticket Cancelled. Nếu cần tìm case mới, reset đúng project như phần trước hoặc chọn
Booking/ghế FREE khác; không xóa volume phát triển hoặc output đã thu thập.

Clock demo khởi tạo UTC tới giây để tái hiện đúng mốc 12 giờ bằng `/__demo/clock?seconds=N`.
Tạo/pay các Booking cần thử trước; tính N từ boardingTime − 12 giờ − serverTime; tại mốc
preview eligible, thêm 1 giây thì không eligible. Clock không chỉnh lùi; reset demo để lặp.
Ca CheckedIn chuẩn bị bằng fixture Ticket/audit trên DB demo, không gọi một API check-in
fake. Đó không phải nghiệm thu adapter Staff. Hook S04 được thực thi qua caller test trong
transaction PostgreSQL; không thêm endpoint S04 chỉ phục vụ demo.

### Kiểm chứng ngày 08/12/2026

Người chạy: **Codex trên máy Huy**. Branch vẫn `CTMS-17-p08-hold-seat`, HEAD `f0252e6`
cùng toàn bộ working tree chưa commit. Main đã xác minh `b95dd51`; dùng bản tương thích
riêng `/tmp/ctms19-main-compat-20261208` để giữ nguyên nhánh và các sửa local, không
merge/cherry-pick PR. Tất cả source Java/SQL/properties hiện tại khớp bản full verify.

```bash
docker compose -p team11-huy-payment-test -f /tmp/ctms19-main-compat-20261208/compose.test.yaml run --rm backend-test
docker compose -p team11-huy-payment-test -f /tmp/ctms19-main-compat-20261208/compose.test.yaml down
```

**698 tests PASS — 330 unit + 368 integration, 0 failures/errors/skips, BUILD SUCCESS**.
Nhóm liên quan: 2 CancellationPolicyTests, 25 BookingCancellationIT, 38 PaymentWorkflowIT,
2 upgrade cases. Lượt đầu hai test hoàn tiền RED đã tái hiện thiếu khoản bù và thiếu cap
trên tiền gốc; sau sửa cùng các tests mới đều đạt. Không sửa FE, không chạy FE checks.

IT PostgreSQL kiểm tra preview không ghi; ownership/security; half-up; biên theo Stop lên;
xe inactive; nguồn phát vé thiếu; rollback khi cancellation/refund lỗi; hai request hủy;
P10 tranh IPN và check-in cả hai chiều; cleanup thắng trước; S04/P10 cả hai chiều;
hook MANDATORY/role/read-only; S04 giữ audit và rollback Trip + nhiều Booking; tiền muộn;
counts S01 và nâng cấp giữ Account/session/Trip/Booking cùng lịch sử Refund Completed.
Peer check-in/Trip caller trong tests là doubles theo protocol, chưa phải adapter #27/Trip thật.

Demo qua HTTP dùng PostgreSQL thật, session thử nghiệm và provider HTTP giả lập, 57 requests:

| Ca | Actual | Kết quả |
|---|---|---|
| TC5-P10-01 | Trả 300.000, hủy cả 2 vé, ghế FREE, Refund Pending 270.000/phí 30.000; replay cùng cancellationId, một refund | PASS |
| TC5-P10-02 | Còn đúng 12:00:00 hủy được; 11:59:59 trả 409; Ticket CheckedIn làm preview ineligible và cancel 409 | PASS — CheckedIn chuẩn bị bằng SQL fixture |
| TC5-P10-03 | Ba ghế tổng 100.005 → hoàn 90.005/phí 10.000, replay không hoàn trùng | PASS |

Minh chứng ngoài source: `/tmp/ctms19-red.log`, `/tmp/ctms19-targeted-green.log`,
`/tmp/ctms19-full-verify.log`, `/tmp/ctms19-main-compat-20261208/src/backend/target/`,
`/tmp/ctms19-demo-acceptance.log`, `/tmp/ctms19-acceptance-20261208/`
(request/response, summary và checked-in fixture). Không thay bằng chứng tự động thành
kết quả manual QA hoặc Sandbox merchant thật.

Mức đạt: **backend/API và Booking hook S04 testable**. Còn cần migration được cấp version,
ports/session production, S04 caller và S03 adapter thật, UI/QA tích hợp; không đánh dấu
CTMS-20 Done. Không commit/push, gửi thông báo hoặc đổi Jira trong lần triển khai này.

## Feedback leader 10/12/2026 — CTMS-16

Huy phụ trách merchant Sandbox và IPN HTTPS. Lần thực thi này theo yêu cầu mới chỉ mô phỏng local; chưa xác minh merchant/IPN HTTPS và chưa nạp cấu hình thật. Không gửi HashSecret qua chat, log hoặc PR. Nạp `VNPAY_ENABLED`, `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_RETURN_URL` qua môi trường riêng. IPN đăng ký với merchant là `https://<host>/api/v1/payments/vnpay/ipn`; đây không phải tham số tự thêm vào PAY checkout. Return URL phải trỏ đúng môi trường frontend/backend đã thống nhất.

Dùng HTTPS hiện có; local + tunnel chỉ là dự phòng. Tunnel chỉ proxy ứng dụng production, không proxy runner `p09-demo` hoặc `/__demo/**`. Không có credentials/IPN được nạp thì chỉ kiểm chứng kỹ thuật, chưa nghiệm thu Sandbox.

Minh chứng giao dịch thật cần: commit, URL môi trường, thời điểm, reference, số tiền, kết quả xác minh IPN, Booking/Ticket và kết quả khách đọc lại sau đăng nhập. Lưu output ngoài source, loại secret/PII. Không coi Return hoặc checkout URL là bằng chứng đã nhận tiền.

### Kiểm chứng local sau feedback 10/12/2026

Bản tích hợp thử gồm CTMS-16/17/18/19/20 trên main `c408807` (các sửa local chưa commit): full Java 21/PostgreSQL 16 verify **391 unit + 471 integration = 862 PASS**, không failure/error/skip. Sau khi chuyển workflow tests sang P09 consolidated DDL, chạy lại 92 ca liên quan, PASS; không cộng chúng thành các ca mới khác nhau. FE Node 24.19.0: 85 tests PASS, lint/typecheck/build PASS; kiểm tra cuối P08 8 tests và build PASS. Đây là kết quả bản tích hợp local, không phải kết quả CI mới của từng PR.

Login/session/CSRF thật đã kiểm chứng bằng hai Passenger; Trip/contact và provider vẫn dùng doubles/HTTP test. Chưa nghiệm thu Sandbox merchant, UI P09, caller S04/A04 hoặc DB chung. Tests/logs chỉ giữ local theo yêu cầu Huy; không commit/push. Bằng chứng ngoài repo: `/home/nagahuy/Documents/Project/.ctms-contract-evidence-20261210/`.

## Feedback leader 10/12/2026 — CTMS-17

Main đã có Login/session, shared FE và A01. P08 lấy UUID từ `Authentication.getName()` và kiểm tra `ROLE_PASSENGER`; không import principal private hoặc đọc bảng Identity. Chưa có contract contact Identity/Trip P08 production trên main.

Contract đề xuất gửi Identity xác nhận: account không tồn tại → 401 `UNAUTHENTICATED`; disabled → 403 `ACCOUNT_DISABLED`; sai role → 403 `ACCESS_DENIED`; thiếu full name/email/phone → 422 `CONTACT_DETAILS_INCOMPLETE`; sai account ID hoặc nguồn lỗi → 503 `BOOKING_UNAVAILABLE`. Port `Passengers.getContact` trả null chỉ khi account thực sự không tồn tại; không dùng null để che lỗi DB.

FE giữ UUID `Idempotency-Key` trong bộ nhớ provider theo account/payload. Mất response và refresh CSRF giữ key cũ; sửa nội dung, logout hoặc đổi account bỏ key cũ. Create và replay P08 cùng trả 201, giữ ID/expiry; nhận Pending/Confirmed/Expired/Cancelled và không cho sang thanh toán khi không còn Pending hoặc đã hết hạn. Replay P09 vẫn 200. Không lưu PII trong localStorage.

Migration V8 (`V8__booking_hold_snapshots.sql`) dùng dữ liệu từ V2 Account, V3 Trip và V4 Booking. Chuỗi tích hợp giữ V7 cho A02 trước V8. Caller tích hợp P08 cần nối Trip Operations (#48) với thứ tự khóa Vehicle → Trip và nối nguồn contact từ Identity. Các adapter fixture vẫn thuộc phạm vi test.

### Kiểm chứng local sau feedback 10/12/2026

Bản tích hợp thử gồm CTMS-16/17/18/19/20 trên main `c408807` (các sửa local chưa commit): full Java 21/PostgreSQL 16 verify **391 unit + 471 integration = 862 PASS**, không failure/error/skip. Sau khi chuyển workflow tests sang P09 consolidated DDL, chạy lại 92 ca liên quan, PASS; không cộng chúng thành các ca mới khác nhau. FE Node 24.19.0: 85 tests PASS, lint/typecheck/build PASS; kiểm tra cuối P08 8 tests và build PASS. Đây là kết quả bản tích hợp local, không phải kết quả CI mới của từng PR.

Login/session/CSRF thật đã kiểm chứng bằng hai Passenger; Trip/contact và provider vẫn dùng doubles/HTTP test. Chưa nghiệm thu Sandbox merchant, UI P09, caller S04/A04 hoặc DB chung. Tests/logs chỉ giữ local theo yêu cầu Huy; không commit/push. Bằng chứng ngoài repo: `/home/nagahuy/Documents/Project/.ctms-contract-evidence-20261210/`.

## P08 Trip Operations isolated integration (13/12/2026)

The local integration branch uses Vehicle -> Trip locking and the production Trip Operations adapter for Booking P08. Preview remains read-only REPEATABLE_READ; confirm uses READ_COMMITTED and an asOf captured after locks. The complete P07 layout and selected Trip Operations seat facts are compared before Booking checks allocations. See docs/contracts/p08-trip-integration-addendum.md for the additive Trip preview contract and review requirements. Identity contact still uses a test double in PostgreSQL integration tests; production acceptance remains open.

## Feedback leader 10/12/2026 — CTMS-18

### Năm API P09 (prefix `/api/v1`)

| Method/path | Mục đích và response tiêu biểu | Lỗi chính |
|---|---|---|
| POST `/bookings/{id}/payment-attempts` | Passenger + CSRF + key; 201 mới/200 replay; `{attemptId,reference,attemptOrdinal,amountVnd,status,expiresAt,checkoutUrl,checkoutMode,created}` | 400 input/key, 401/403, 404 ownership, 409 Pending/limit/expiry/key conflict, 503 gateway/nguồn |
| GET `/bookings/{id}/payment-status` | Passenger sở hữu; 200 `{bookingId,bookingStatus,paymentStatus,attempts,tickets,refunds,reconciliation,expiresAt,serverTime}`; chỉ đọc DB | 400, 401/403, 404, 503 |
| POST `/bookings/{id}/payment-reconciliation` | Passenger + CSRF; 202 body rỗng, lên lịch đối soát bền vững | 400, 401/403, 404, 503 |
| GET `/payments/vnpay/ipn` | Public server-to-server; xác minh rồi commit; 200 `{"RspCode":"00","Message":"Confirm success"}` | Provider codes: 02 đã xử lý, 01 không thấy, 04 sai tiền, 97 sai chữ ký, 99 lỗi xử lý |
| GET `/payments/vnpay/return` | Public; xác minh, 200 `{"status":"CHECK_PAYMENT_STATUS"}`; không ghi tiền/phát vé; UI đọc status có ownership | 400/503 theo dữ liệu/cấu hình |

Hai callback chỉ mở đúng GET; mọi browser write giữ xác thực/CSRF. Không nhận account, giá hoặc kết quả thanh toán từ client. Return không lộ Booking/PII; không xem redirect là thanh toán thành công.

### Danh sách migration gửi duyệt

| Đề xuất | Nội dung và phụ thuộc |
|---|---|
| V8 P08 | Reference/contact/time/key/hash, seat label; cần Account/Trip/Booking V2–V4 |
| V9 P09 | `src/backend/src/main/resources/db/migration/V9__booking_payment_ticket.sql`: attempts → transactions → liên kết fulfilment → Ticket/audit, inbox, reconciliation, refund; cần P08/BookingSeat |
| V10 P10 | Cancellation; cần Booking, Ticket và nguồn tiền P09; thuộc PR CTMS-20 |

V7 đã dành cho A02, V8 cho P08 và V9 cho P09. Flyway áp dụng V9 sau V8. Các fixture P09 cũ giữ lại để kiểm thử lịch sử. `refund_request.source_transaction_id` trỏ `payment_transaction.transaction_id`; `idempotency_key` chống trùng nghĩa vụ. Khóa nguồn tiền rồi kiểm tra tổng nghĩa vụ không vượt tiền nhận, kể cả Pending/Completed/Failed. Không sửa migration đã chia sẻ.

### Mẫu bàn giao A04 — chờ owner xác nhận và leader duyệt

Đây là mẫu dữ liệu nội bộ cần thống nhất, không phải API Admin mới hoặc thay response Passenger:

```json
{"bookingReference":"BK-<UUID_HEX>","payments":[{"reference":"<attempt-reference>","providerTransactionId":"<provider-id>","status":"Succeeded","amountVnd":300000,"paidAt":"<UTC>","verifiedAt":"<UTC>"}],"refunds":[{"refundId":"<UUID>","sourceTransactionId":"<payment-transaction-UUID>","requestedAmountVnd":270000,"completedAmountVnd":0,"status":"Pending"}],"reconciliation":[]}
```

Payment lấy `payment_attempt`/`payment_transaction`; Refund lấy từng `refund_request` theo giao dịch gốc; completedAmount bằng requestedAmount chỉ khi nghĩa vụ Completed, không hỗ trợ suy đoán hoàn một phần. Reconciliation lấy từng `reconciliation_case` (reason/status/affectedAmountVnd), không suy Resolved từ Payment Succeeded. Chưa phát sinh: mảng rỗng và payment summary null; nguồn đọc lỗi: unavailable, không trả mảng rỗng/0. Chưa có luồng A04 tiếp nhận/cập nhật hoàn ngoài ứng dụng.

Phiên kiểm thử thật phải gọi Login rồi P08/P09, kiểm tra account thứ hai bị 404; test doubles Trip/contact vẫn phải ghi rõ. Sandbox thật cần credentials/HTTPS được nạp, không dùng provider giả lập làm bằng chứng merchant.

Các query đọc mẫu cho owner A04, chạy cùng transaction read-only REPEATABLE READ trên schema đã được duyệt (không truy cập Identity/Trip):

```sql
SELECT b.booking_reference, a.reference, t.transaction_id, t.provider_transaction_id,
       CASE WHEN t.transaction_id IS NOT NULL THEN 'Succeeded'
            WHEN a.status='Pending' AND (a.result_unknown OR a.expires_at<=CURRENT_TIMESTAMP) THEN 'Unknown'
            ELSE a.status END AS status,
       a.amount_vnd, t.paid_at, t.verified_at
FROM booking b JOIN payment_attempt a USING (booking_id)
LEFT JOIN payment_transaction t USING (attempt_id);

SELECT b.booking_reference, r.refund_id, r.source_transaction_id, t.provider_transaction_id,
       r.requested_amount_vnd,
       CASE WHEN r.status='Completed' THEN r.requested_amount_vnd ELSE 0 END AS completed_amount_vnd,
       r.status, r.created_at
FROM refund_request r JOIN booking b USING (booking_id)
JOIN payment_transaction t ON t.transaction_id=r.source_transaction_id;

SELECT b.booking_reference, c.reconciliation_id, c.source_transaction_id,
       c.reason, c.status, c.affected_amount_vnd, c.created_at
FROM reconciliation_case c JOIN payment_attempt a USING (attempt_id)
JOIN booking b USING (booking_id);
```

Các hàng Payment theo từng attempt/khoản tiền, không phải summary lấy lần thử cuối. Chỉ hiển thị tổng hợp theo quy tắc P09 đã chốt. Query lỗi phải báo unavailable; không dùng catch trả mảng rỗng. SQL là mẫu đối chiếu cho owner A04, chưa phải adapter/query contract production.

### Kiểm chứng local sau feedback 10/12/2026

Bản tích hợp thử gồm CTMS-16/17/18/19/20 trên main `c408807` (các sửa local chưa commit): full Java 21/PostgreSQL 16 verify **391 unit + 471 integration = 862 PASS**, không failure/error/skip. Sau khi chuyển workflow tests sang P09 consolidated DDL, chạy lại 92 ca liên quan, PASS; không cộng chúng thành các ca mới khác nhau. FE Node 24.19.0: 85 tests PASS, lint/typecheck/build PASS; kiểm tra cuối P08 8 tests và build PASS. Đây là kết quả bản tích hợp local, không phải kết quả CI mới của từng PR.

Login/session/CSRF thật đã kiểm chứng bằng hai Passenger; Trip/contact và provider vẫn dùng doubles/HTTP test. Chưa nghiệm thu Sandbox merchant, UI P09, caller S04/A04 hoặc DB chung. Tests/logs chỉ giữ local theo yêu cầu Huy; không commit/push. Bằng chứng ngoài repo: `/home/nagahuy/Documents/Project/.ctms-contract-evidence-20261210/`.

### Flyway V9

V9 tạo bảng Payment, Ticket, Inbox, đối soát và nghĩa vụ hoàn tiền sau V8. `refund_request.source_transaction_id` liên kết giao dịch thanh toán gốc. Fixture P09 cũ chỉ dùng cho kiểm tra tương thích schema thử nghiệm.

## Feedback leader 10/12/2026 — CTMS-19

P06 dùng session Login thật; list/detail chỉ đọc Booking của Passenger. UUID không tồn tại và đơn của account khác cùng 404 `BOOKING_INACCESSIBLE`. Booking/vé lịch sử không phụ thuộc xe active hoặc điều kiện mở bán P07.

Main chưa có requester context Identity công bố. Mapping tạm cần Identity xác nhận: `Requester.accountId` ← parse `Authentication.getName()`; `Requester.role` ← authority đã xác thực `ROLE_PASSENGER`, chuyển thành `PASSENGER`. Hook S04 ánh xạ Staff tương tự, authenticated lấy từ backend. Không nhận requester/role/account từ JSON, không import principal private. Không phát triển một context chung cạnh tranh với Identity.

Owned facts cho AI không gồm contact, traveller name, account/session ID, mã vé hoặc dữ liệu VNPay. GET không sửa Booking, không cleanup, không gọi provider. P06 không có migration riêng; cần chuỗi P08/P09 được leader cấp version. Chưa áp dụng lên DB chung khi chưa duyệt thứ tự. Còn cần Trip adapter đọc tên hành trình lịch sử và xác nhận mapping Identity.

## Feedback leader 10/12/2026 — CTMS-20

Ba ca đều cần thành viên review, tests pass không thay cho duyệt nghiệp vụ:

| Ca | Code/test hiện có | Hành vi cần review |
|---|---|---|
| Quote hủy thay đổi | `BookingCancellationService.cancel`; `paymentBetweenPreviewAndConfirmationRequiresNewConsent` | 409 CANCELLATION_PREVIEW_CHANGED; không ghi hủy/hoàn bằng quote cũ |
| Hai yêu cầu hủy | `simultaneousCancellationCreatesOneRecordAndRefund` | Cùng cancellationId, một cancellation và nghĩa vụ hoàn; không release trùng |
| Passenger đã hủy 90% rồi S04 | `operatorCancellationKeepsCheckInAuditAndDoesNotUpgradePriorPassengerCancellation`, `passengerWinsAgainstOperatorCancellationKeepsOriginalPolicy` | Đã chốt giữ 90%, không bù thêm 10% |

`BookingOperationsPort.cancelForOperatorTripCancellation` yêu cầu transaction ghi MANDATORY, cùng DataSource với caller. Caller S04 khóa/đổi Trip rồi gọi Booking; lỗi Booking phải rollback cả Trip. `failureInOperatorHookRollsBackTripAndAllBookings` chứng minh bằng test caller; chưa phải API S04 production. Không đổi xe inactive thành hủy Booking.

Flyway V10 dùng `V10__booking_cancellation.sql` sau V9. P10 áp mốc 12 giờ theo giờ lên xe vận hành hiện tại tại điểm đã chọn; snapshot Booking vẫn giữ nguyên.

Mẫu bàn giao hoàn ngoài ứng dụng (không phải endpoint mới):

```json
{"bookingReference":"BK-<UUID_HEX>","refundId":"<UUID>","sourceTransactionId":"<payment-transaction-UUID>","providerTransactionId":"<provider-id>","requestedAmountVnd":270000,"status":"Pending"}
```

Mẫu kết quả đầu mối gửi lại: refundId, sourceTransactionId, kết quả Completed/Failed, số tiền thực tế, thời điểm và mã chứng từ ngoài ứng dụng. Cần owner/leader xác nhận quyền ghi và cách xử lý số tiền lệch trước khi thêm luồng cập nhật. Không suy đã hoàn khi mới tạo nghĩa vụ, không đưa HashSecret/PII vào bàn giao.


### Giao diện hành khách P08 → P09 → P06/P10

- Mở ứng dụng qua cùng một địa chỉ web trong suốt phiên thử. Đăng nhập, chọn ghế, xác nhận giữ chỗ rồi chọn **Chuyển sang thanh toán**.
- Giữ nguyên cấu hình URL IPN và Return của backend. Đặt thêm `VNPAY_PAYMENT_UI_URL` thành địa chỉ frontend đúng origin với hậu tố `#payment`, ví dụ `http://localhost:8088/#payment`. Với môi trường dùng chung, dùng URL HTTPS frontend tin cậy. Biến trống giữ phản hồi JSON của Return.
- Sau khi VNPay chuyển hướng, trình duyệt đọc trạng thái từ API với phiên hành khách. Nếu mở từ tab khác hoặc đăng nhập bằng tài khoản khác, vào **Đặt chỗ của tôi** để chọn lại Booking.
- Vào chi tiết đặt chỗ để xem mã vé hoặc chọn **Xem điều kiện hủy**. Số tiền hiển thị lấy từ báo giá của backend. Theo dõi khoản hoàn riêng trong chi tiết sau khi hủy.
