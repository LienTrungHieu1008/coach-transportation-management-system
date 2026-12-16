# TripQueryPort — điểm ghép P07, contract 0.1

## PA5 Operational read extension for S02/S03/C01 — contract 0.3 (16/12/2026)

Contract 0.1/P07, 0.2/AI, and P06 `getHistoryFacts` remain unchanged. This extension is owned by Trip & Operations for Staff Booking Lookup (UC-S02) and Passenger Check-in (UC-S03 / UC-C01). It exposes no HTTP endpoint and performs no writes.

```java
OperationalTripFacts getOperationalTripFacts(UUID tripId);

Map<UUID, OperationalTripFacts> getOperationalTripsFacts(Collection<UUID> tripIds);

public record OperationalTripFacts(UUID tripId, TripStatus status, List<Stop> stops) {
    public record Stop(
            UUID stopId,
            int index,
            String stopName,
            Instant plannedArrivalTime,
            Instant plannedDepartureTime) {}
}
```

- **Scope & independence:** Returns current `TripStatus` (`Scheduled`, `Departed`, `Completed`, `Cancelled`) and ordered `Stop`s (0-based `index` from `route_stop.stop_order`, current `stop_name`, `planned_arrival_time`, `planned_departure_time`). Does not apply P07/P08 sales cutoff, `is_active` flags on Route/Stop/Vehicle, `leg_fare`, Vehicle layout, or Seat Availability. First Stop may have `plannedArrivalTime == null`; last Stop may have `plannedDepartureTime == null`.
- **Transaction:** Both methods use `@Transactional(readOnly = true, propagation = Propagation.MANDATORY)` and require an active PostgreSQL `REPEATABLE_READ` read-only snapshot. For an empty batch, Spring transaction context (active, read-only, `REPEATABLE_READ`) is verified and `Map.of()` is returned with 0 JDBC queries. For a non-empty batch (including single-trip lookup), PostgreSQL `transaction_isolation` and `transaction_read_only` are also verified (2 metadata queries) before querying Trip data. Calling without a transaction, in a write transaction, or in a non-`REPEATABLE_READ` transaction throws `IllegalTransactionStateException`. Never opens `REQUIRES_NEW` and never locks Trip rows.
- **Batch semantics & SQL count:** `getOperationalTripsFacts` deduplicates `tripIds`, returns an empty map without querying DB for empty input, avoids N+1 queries (1–2 Trip data queries via `unnest(?::uuid[])`: 1 query when no Trip matches, 2 queries when Trips exist, in addition to the 2 snapshot-verification queries), and omits non-existent Trip IDs from the returned map. Existing Trips with incomplete or corrupt operational Stop/status data still throw `TripQueryException(ESSENTIAL_DATA_INCOMPLETE)`.
- **Error mapping:** Single lookup missing Trip throws `TripQueryException(TRIP_NOT_FOUND)`. Incomplete operational data throws `TripQueryException(ESSENTIAL_DATA_INCOMPLETE)`. Database access failure throws `TripQueryException(TRIP_DATA_UNAVAILABLE)`. Callers (S02/S03) must map `TRIP_DATA_UNAVAILABLE` / `ESSENTIAL_DATA_INCOMPLETE` / unexpected omitted Trips to their `503` unavailable error instead of fabricating facts or returning `TICKET_NOT_FOUND`.
- **S02 integration rule (mandatory):** Booking/Staff must use current `plannedDepartureTime` at `boardingStopId` from `OperationalTripFacts` for **both display and `ORDER BY (plannedBoardingTime, bookingReference)` before `LIMIT`**. Do **not** apply `LIMIT` using Booking's stored snapshot time first and re-sort afterward, and do **not** apply an arbitrary candidate cap before Trip-time sorting that could drop earlier departures from the top 50. P06 Booking History continues to use its stored Booking snapshot times.

Example S02/C01 read-only integration pattern (inside Booking's `@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)`):

```java
Map<UUID, OperationalTripFacts> trips = tripQueries.getOperationalTripsFacts(candidateTripIds);
// Resolve boardingStop.plannedDepartureTime() & stop names for each candidate,
// sort by (plannedDepartureTime, bookingReference) ascending, then apply LIMIT.
```

## PA5 AI read extension — contract 0.2 (05/12/2026)

Contract 0.1/P07 below remains unchanged, including the signature and behavior of
`getSeatAvailabilityFacts`. This extension is owned by Trip & Operations for
UC-P11 and UC-P12 A8. It exposes no HTTP endpoint and performs no writes.

```java
TripSearchCatalog getSearchCatalog();
List<SellableTrip> findSellableTrips(TripSearchCriteria criteria, int limit);
PublicTripFacts getPublicTripFacts(UUID tripId);
```

`TripSearchCatalog` contains immutable `stops` (`UUID id`, display `name`) and
immutable `vehicleTypes` (`String`). Stops are active and served by an active
Route, ordered by display name and ID. V3 has no canonical vehicle-type table;
types come from distinct, nonblank `vehicle.vehicle_type` on active Vehicles,
ordered lexically. This is a contract decision for maintainer confirmation.

`TripSearchCriteria` has required `fromStopId`, `toStopId` and `boardingDate`,
optional inclusive `earliestBoardingTime` and `latestBoardingTime` (`LocalTime`),
optional `maxFareAmountVnd` (`Long`, nonnegative VND), and optional exact
`vehicleType` from the catalog. A single time bound is allowed; when both are
present the start must not exceed the end. The local date and time are read at
the selected boarding Stop in `Asia/Ho_Chi_Minh`. A date before today's Vietnam
date, missing required criteria, invalid limit (valid range 1–5), invalid
budget, inverted time range or unsupported vehicle type is rejected as
`TripQueryException(INVALID_SEARCH_CRITERIA)`. Equal/reversed Stops use
`INVALID_SEGMENT`, and unserved Stops use `STOP_NOT_SERVED`.

`SellableTrip` contains `tripId`, route display name, selected Stop IDs/names,
verified boarding/alighting `Instant`s, vehicle type, verified consecutive-leg
segment fare (`long`, VND), and `bookingClosesAt`. The result is immutable and
contains at most `limit` (never more than five) actual Scheduled Trips. The
whole Trip must pass `TripSearchPolicy` essential-data verification, and
every Stop on its Route must be active, including outside the selected segment. The
booking cutoff is first-Stop departure minus 30 minutes; exact cutoff is
excluded. Results sort by boarding time then canonical Trip UUID text.
Missing or invalid essential data excludes that Trip. If every candidate
remaining after the inactive-Stop exclusion fails essential-data verification,
the port throws `TripQueryException(ESSENTIAL_DATA_INCOMPLETE)`. With a mix of
complete and incomplete candidates, the port returns only verified matches.
No candidates or no matches after ordinary filtering returns an empty list.
These AI-specific semantics do not alter P04's public response.

`getPublicTripFacts` identifies one Trip by UUID and returns `PublicTripFacts`:
Trip ID, current `TripStatus`, route display name, verified active vehicle
type when available, ordered verified Stop IDs/names/indices and planned
`Instant`s, verified adjacent-leg fares, cutoff when verifiable, and immutable
booking reasons (`TRIP_NOT_SCHEDULED`, `BOOKING_CLOSED`,
`ESSENTIAL_DATA_INCOMPLETE`). It uses P05 `TripDetailsPolicy`, so a closed or
incomplete Trip can still disclose verified partial facts. Missing Trip maps to
`TRIP_NOT_FOUND`; read failure maps to `TRIP_DATA_UNAVAILABLE`. Whether a route
name on an inactive Route should be returned as a historical fact needs
maintainer confirmation.

All three reads enter a read-only PostgreSQL `REPEATABLE_READ` transaction at
the application service and repositories join that snapshot; no
`REQUIRES_NEW`. The 0.1 availability method still joins its caller's
transaction with `MANDATORY`. DTOs exclude vehicle code/plate, physical seats
and layout, passenger and account data, Booking/Hold/Ticket/Payment/Refund, and
all persistence entities. Infrastructure errors are wrapped, not returned as
SQL or stack traces. AI callers must treat results as a snapshot, not a seat
reservation or guarantee.

Trạng thái cập nhật 16/11/2026: **leader Trung Hiếu đã duyệt contract 0.1 tại C1**, cùng [OpenAPI](openapi.yaml) và [quyết định C1](../../pa/PA4/C1_DECISIONS.md). Interface/DTO production đã merge qua PR #3; schema V3 và manifest đã merge qua PR #4. Adapter PostgreSQL nằm ở PR #6, còn chờ review/merge; chưa coi P3 runtime hoặc H2 đã hoàn thành. Không ghi approval thay thành viên. Phương sở hữu port tại `vn.edu.team11.coach.trip.contract`; Huy chỉ import contract, không entity/repository Trip. Tên `TripQueryPort` theo SAD, chưa mở rộng sang AI ngoài task.

## Giao diện cần thống nhất

Chữ ký Java dùng cho triển khai:

```java
TripSeatFacts getSeatAvailabilityFacts(
    UUID tripId, UUID fromStopId, UUID toStopId, Instant asOf);
```

`asOf` do application P07 lấy từ clock server/DB có thẩm quyền, không nhận từ query/client. Cùng một asOf dùng cho eligibility, kiểm tra hold và `serverTime` response. Caller không tự lấy lại thời gian khác cho từng ghế. Không dùng kết quả port để đảm bảo tạo hold trong tương lai; P08 phải kiểm tra lại trong transaction riêng khi được triển khai.

`TripSeatFacts` là immutable DTO gồm:

| Trường | Kiểu/ý nghĩa |
|---|---|
| tripId | UUID Trip đã xác minh |
| fromStopId, toStopId | UUID các Stop của Trip |
| fromStopIndex, toStopIndex | int thứ tự Trip, 0-based; `from < to`; Segment `[from,to)` |
| status | enum Trip `Scheduled/Departed/Completed/Cancelled` |
| bookingClosesAt | Instant, giờ rời Stop đầu trừ 30 phút |
| seatLayout | DTO tương đương OpenAPI `SeatLayout`; chứa UUID vật lý thật, label, deck/row/column; không entity/proxy |
| asOf | Instant chính caller cung cấp để xác nhận snapshot tính toán |

Port chỉ trả facts thành công nếu Trip Scheduled, `asOf < bookingClosesAt`, Segment hợp lệ và đủ essential data theo BR-P05-01. Không trả facts có layout rỗng hoặc Stop indices chưa xác minh. Không trả allocations hoặc Booking vì đó không thuộc ownership Trip.

## Mapping layout đã chốt — 16/11/2026

- `Vehicle.seatLayoutId` và DTO `SeatLayout.id` cùng lấy từ `vehicle.seat_layout_id` trong V3; một layout ID riêng cho mỗi Vehicle theo unique constraint hiện tại.
- V3 không có bảng `seat_layout` riêng. Adapter đọc Vehicle và các `physical_seat` của Vehicle để dựng DTO; không tạo UUID mới khi đọc và không dùng `layout_template` làm ID.
- `LayoutSeat.physicalSeatId` lấy từ `physical_seat.physical_seat_id`; `row`/`column` lấy từ `seat_row`/`seat_column`, giữ `deck` và label. Không suy ID từ nhãn hoặc tọa độ.
- H2 ánh xạ DTO này sang OpenAPI `SeatLayout` bằng cùng ID/ghế; không đổi schema HTTP. Bộ ID/layout dùng chung ở [manifest P1](../test/p1-trip-demo-manifest.md).
- Đây là chốt mapping hiện có, không sửa migration V3 đã chia sẻ; thay đổi schema sau này phải thêm migration mới.

## Kết quả lỗi có kiểu

Phương công bố `TripQueryException` cùng `TripQueryErrorCode` trong `trip.contract` để caller không bắt persistence exception của Trip:

| Code | Trường hợp | P07 ánh xạ HTTP |
|---|---|---|
| TRIP_NOT_FOUND | UUID đúng format nhưng không tồn tại Trip | 404 |
| STOP_NOT_SERVED | Stop không tồn tại/không được phục vụ | 422 |
| INVALID_SEGMENT | Stop không thuộc Trip, bằng nhau hoặc đảo thứ tự | 422 |
| TRIP_NOT_BOOKABLE | Không Scheduled hoặc tại/sau cutoff | 409 |
| ESSENTIAL_DATA_INCOMPLETE | Dữ liệu cấu hình bắt buộc thiếu/không hợp lệ | 409 |
| TRIP_DATA_UNAVAILABLE | Không thể đọc/xác minh facts vì lỗi hạ tầng | 503 `AVAILABILITY_UNAVAILABLE` khi qua API P07 |

P07 validate format trước khi gọi port (400). Nếu nhiều lỗi cùng tồn tại, thứ tự dùng theo C1: format → Trip tồn tại → đủ dữ liệu để xác minh Segment → Segment → eligibility. Thiếu cấu hình khiến không xác minh được Segment là ESSENTIAL_DATA_INCOMPLETE, không đoán là INVALID_SEGMENT. Không đính kèm SQL/stack hoặc dữ liệu nhạy cảm vào HTTP response.

## Transaction và consistency

- Application P07 điều phối trong transaction read-only REQUIRED cùng DataSource/transaction manager; dùng snapshot nhất quán cho Trip/layout/allocations (PostgreSQL REPEATABLE READ theo C1). Trip implementation tham gia transaction caller, không REQUIRES_NEW và không gọi provider.
- Không khóa ghế khi xem và không ghi Booking. Availability là snapshot informational; không cam kết còn ghế khi request sau bắt đầu.
- Huy truy vấn allocations thuộc Booking và kiểm tra điều kiện hiệu lực, overlap trên indices đã được port xác minh. Không truy vấn trực tiếp bảng Trip để tìm layout/thứ tự.
- Job cleanup thuộc Booking thực hiện transaction ghi riêng, idempotent; không được phụ thuộc việc người dùng mở trang. Nếu job trễ, query vẫn loại hold có `asOf >= expiresAt`.

## Các test contract hai phía cần có khi triển khai

- Phương: Stop order/Trip existence/layout thật; Scheduled ở đúng cutoff bị từ chối; missing essential vs lỗi truy xuất; facts/asOf/IDs đúng input đã xác minh.
- Huy: A→B và B→C không giao nhau, A→C và B→C giao nhau; Confirmed/hold hiệu lực; hold tại expiry không chặn; cancelled/released không chặn; một-to-một ID ghế; lỗi port được map đúng và không giả FREE.
- Tích hợp thật: port tham gia snapshot cùng transaction, chạy với PostgreSQL test riêng. DTO không lộ entity/lazy proxy; không chỉ mock port rồi coi persistence consistency đã kiểm chứng.
