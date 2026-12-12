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

Contract đề xuất: `pa/PA5/ctms-30-31-ticket-lookup-checkin-contract-proposal.md` (chờ Huy/Phương/Trung Hiếu xác nhận).

| Method/path | UC | Ghi chú |
|---|---|---|
| `GET /api/v1/staff/booking-lookup?bookingReference=\|ticketCode=\|contactPhone=` | S02 | Đúng một khóa; chỉ đọc; tối đa 50 Booking, `truncated` khi nhiều hơn. |
| `GET /api/v1/staff/trips/{tripId}/tickets/{ticketCode}/check-in-eligibility` | S03 bước 3–5, C01 lần 1 | Chỉ đọc; trả Stop lên đang lưu để Staff đối chiếu. |
| `GET /api/v1/staff/trips/{tripId}/bookings/{bookingReference}/tickets` | S03 A7 | Liệt kê vé để Staff chọn một vé; không check-in cả Booking. |
| `POST /api/v1/staff/trips/{tripId}/check-ins` | S03 bước 6–8, C01 lần 2 | Body `ticketCode`, `reviewedBoardingStopId`; cần CSRF; `200` khi ghi, `422` sai chuyến/điểm lên, `409` đã check-in. |

Controller → `StaffLookupService` / `TicketCheckInService` → `CheckInEligibilityPolicy` (C01, domain thuần)
→ port `StaffTicketRecords`. Quyền: route `/api/v1/staff/**` đã yêu cầu đăng nhập qua security chung;
controller kiểm tra authority `ROLE_STAFF` và principal name là `accountId` UUID (giả định chờ P02).

**Chưa có adapter PostgreSQL** vì bảng `ticket` thuộc migration P09 của Huy. Khi chưa có bean
`StaffTicketRecords`, các endpoint trả `503 LOOKUP_UNAVAILABLE` / `CHECK_IN_UNAVAILABLE`, không bịa dữ liệu.
Tests dùng vé fixture trong bộ nhớ `StaffTicketFixture` (Trip/Stop của seed PA5, mã Booking/vé tổng hợp):
`CheckInEligibilityPolicyTests`, `TicketCheckInServiceTests`, `StaffLookupServiceTests`,
`StaffOperationsControllerTests` (security thật: 401/403/CSRF).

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
| `VNPAY_PAYMENT_URL` | `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html` |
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

## Feedback leader 10/12/2026 — CTMS-16

Huy phụ trách merchant Sandbox và IPN HTTPS. Lần thực thi này theo yêu cầu mới chỉ mô phỏng local; chưa xác minh merchant/IPN HTTPS và chưa nạp cấu hình thật. Không gửi HashSecret qua chat, log hoặc PR. Nạp `VNPAY_ENABLED`, `VNPAY_TMN_CODE`, `VNPAY_HASH_SECRET`, `VNPAY_RETURN_URL` qua môi trường riêng. IPN đăng ký với merchant là `https://<host>/api/v1/payments/vnpay/ipn`; đây không phải tham số tự thêm vào PAY checkout. Return URL phải trỏ đúng môi trường frontend/backend đã thống nhất.

Dùng HTTPS hiện có; local + tunnel chỉ là dự phòng. Tunnel chỉ proxy ứng dụng production, không proxy runner `p09-demo` hoặc `/__demo/**`. Không có credentials/IPN được nạp thì chỉ kiểm chứng kỹ thuật, chưa nghiệm thu Sandbox.

Minh chứng giao dịch thật cần: commit, URL môi trường, thời điểm, reference, số tiền, kết quả xác minh IPN, Booking/Ticket và kết quả khách đọc lại sau đăng nhập. Lưu output ngoài source, loại secret/PII. Không coi Return hoặc checkout URL là bằng chứng đã nhận tiền.

### Kiểm chứng local sau feedback 10/12/2026

Bản tích hợp thử gồm CTMS-16/17/18/19/20 trên main `c408807` (các sửa local chưa commit): full Java 21/PostgreSQL 16 verify **391 unit + 471 integration = 862 PASS**, không failure/error/skip. Sau khi chuyển workflow tests sang P09 consolidated DDL, chạy lại 92 ca liên quan, PASS; không cộng chúng thành các ca mới khác nhau. FE Node 24.19.0: 85 tests PASS, lint/typecheck/build PASS; kiểm tra cuối P08 8 tests và build PASS. Đây là kết quả bản tích hợp local, không phải kết quả CI mới của từng PR.

Login/session/CSRF thật đã kiểm chứng bằng hai Passenger; Trip/contact và provider vẫn dùng doubles/HTTP test. Chưa nghiệm thu Sandbox merchant, UI P09, caller S04/A04 hoặc DB chung. Tests/logs chỉ giữ local theo yêu cầu Huy; không commit/push. Bằng chứng ngoài repo: `/home/nagahuy/Documents/Project/.ctms-contract-evidence-20261210/`.
