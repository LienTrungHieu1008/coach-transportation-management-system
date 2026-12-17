# PA5 — Báo cáo kiểm thử và minh chứng (CTMS-35)

**Người lập:** Đinh Đức Hiếu · **Ngày chạy/lập:** 16/12/2026 · **Phiên bản:** 0.4 (18/12: S02/S03/C01 trên nhánh #27 tách khỏi lượt `main`; dẫn lượt 2–3 ở #61; #35, #47 đã merge)

Báo cáo tổng hợp kết quả **đã thực thi thật** cho CTMS-32 (hồi quy P04/P05/P07), CTMS-33 (Katalon), các ca
seed PA5 của CTMS-21 sau merge, và S02/S03 (CTMS-30/31). Bộ 70 ca PA5 và bảng theo dõi theo từng ca nằm ở
[`pa5-test-cases.md`](pa5-test-cases.md) (PR #26). Ca của UC chưa có trong bản tích hợp hoặc do owner khác chạy
vẫn là **Not Run**; báo cáo không suy diễn Pass.

## 1. Bản và môi trường

| Mục | Giá trị |
|---|---|
| Commit tích hợp | `main` `1b72532` (16/12/2026), gồm P01–P03, P04/P05/P07, P08 (#38), A01, A02, Trip Operations (#48), P06 Trip facts (#53). CI run [49588728385](https://github.com/LienTrungHieu1008/coach-transportation-management-system/actions/runs/49588728385) xanh. |
| Môi trường | Docker Compose `compose.yaml`, project riêng `team11-qa-main`, DB PostgreSQL 16 dùng một lần; Flyway V1–V8 |
| Dữ liệu | Nạp chung một transaction: `identity_accounts.sql`, `trip_demo_runtime.sql`, `booking_availability_runtime.sql`, `pa5_trip_demo.sql` lúc 2026-12-16T14:00:41Z; D = 17/12/2026 |
| Công cụ | Runner Python gọi API thật ([`pa5_regression.py`](evidence/pa5-regression-main/pa5_regression.py)); trình duyệt cho các bước UI; Katalon Studio 11.7.0 + Chrome 159 |
| Tester | Đinh Đức Hiếu |

Mọi trạng thái đổi trong DB để thử (trạng thái Trip, xóa leg fare B→C, bộ Booking hết ghế) đều làm trên DB dùng
một lần này và được khôi phục ngay sau ca. Minh chứng từng request: `evidence/pa5-regression-main/*.json`
(URL, status, `Cache-Control`, body) và [`run-log.txt`](evidence/pa5-regression-main/run-log.txt).

## 2. Tổng hợp

| Hạng mục | Ticket | Kết quả |
|---|---|---|
| Hồi quy 30 ca PA4 (P04/P05/P07) | CTMS-32 | 26 Pass runtime · 3 Pass bằng test tự động (như PA4) · 1 Not Run runtime · 0 Fail |
| 15 ca seed PA5 của PR #24, chạy lại trên `main` | CTMS-21/32 | 11 Pass · 4 không chạy lại (lý do ở mục 4) · 0 Fail |
| Katalon P04/P07 trên `main` | CTMS-33 | 5/5 Passed (41,9 s) |
| S02/S03/C01 — **trên nhánh PR #27** (chưa phải `main`) | CTMS-30/31 | Adapter PostgreSQL đã vào #27 ngày 17/12. QA HTTP 10 ca trên nhánh #27 (`9a67e8c`): **7 Pass, 3 Pass (một phần)**, 0 Fail. Test tự động: xem mục 6 |
| S02/S03/C01 — **trên `main`** | CTMS-30/31 | Chưa chạy. Sẽ chạy lại 10 ca sau khi #27 merge; đến lúc đó bảng theo dõi vẫn ghi Blocked |
| Ca TC5 của UC đã merge (P01–P03, P07-02, P08, A01, A02), chạy trên `main` `02d525e` | CTMS-34 | 22/22 Pass (chi tiết ở PR #26, `docs/test/evidence/pa5-tc5-main/`) |
| Hồi quy + ca seed PA5 chạy lại trên `main` `02d525e` (sau khi #54 merge) | CTMS-32 | 41/41 kiểm tra Pass. Kết quả lượt này: [`evidence/pa5-tc5-main/regression-results.json`](evidence/pa5-tc5-main/regression-results.json), log [`regression-run-log.txt`](evidence/pa5-tc5-main/regression-run-log.txt) (vào `main` qua #26). Minh chứng lượt `1b72532` giữ riêng ở [`evidence/pa5-regression-main/`](evidence/pa5-regression-main/) |
| Bảng 70 ca PA5 — lượt 1, `main` `02d525e` (16/12) | CTMS-34 | 15 Pass · 17 Pass (API) · 38 Blocked (UC chưa merge, ghi rõ PR) · 0 Fail · 0 Not Run |
| Bảng 70 ca PA5 — lượt 2, `main` `4a5a067` (17/12), PR #61 | CTMS-34 | 16 ca P06, P09, P10, P11-03, S04, A03: 11 ca đạt trong phạm vi đã chạy (6 Pass + 5 Pass (API)), 5 Pass (một phần). Sau lượt 2: 22 Blocked |
| Bảng 70 ca PA5 — lượt 3, `main` `f2850f9` (18/12), PR #61 | CTMS-34 | 5 ca S01, P12-02, P12-04: 3 Pass, 1 Pass (API), 1 Pass (một phần). P12-01/03 vẫn Blocked (không có `GEMINI_API_KEY`). Sau lượt 3: 70 ca = 24 Pass · 23 Pass (API) · 6 Pass (một phần) · 17 Blocked · 0 Fail |
| Lỗi mới | CTMS-34 | Không phát hiện lỗi mới; chưa mở ticket `[BUG]` |

## 3. CTMS-32 — hồi quy PA4 trên `main` `1b72532`

| Ca | Status | Actual (rút gọn) |
|---|---|---|
| TC-P04-01 | Pass | 200, Trip ngày 09:00 và qua đêm 22:30 ngày D; `Cache-Control: no-store`. UI: Katalon KAT-P04-01 |
| TC-P04-02 | Pass | A→C cả hai chuyến 250.000đ |
| TC-P04-03 | Pass | B→C ngày D+1 chỉ chuyến qua đêm lên 00:30, 150.000đ; ngày D chỉ chuyến ngày |
| TC-P04-04 | Pass | 422 `PAST_BOARDING_DATE` |
| TC-P04-05 | Pass | A→A, C→A: 422 `INVALID_SEGMENT`; Stop lạ: 422 `STOP_NOT_SERVED`. UI: KAT-P04-02/03 |
| TC-P04-06 | Pass | D+5: 200, `totalElements=0` |
| TC-P04-07 | Pass (test tự động) | Đúng mốc cutoff chỉ kiểm chứng bằng test đồng hồ điều khiển (CI `1b72532`), không quan sát runtime — như PA4 |
| TC-P04-08 | Pass | Trip ngày Cancelled/Departed/Completed: A→C chỉ còn chuyến qua đêm |
| TC-P04-09 | Pass | UUID sai, thiếu ngày, `size=101`: đều 400 `INVALID_REQUEST` |
| TC-P04-10 | Pass | Xóa leg fare B→C: tìm A→B trả 503 `TRIP_DATA_UNAVAILABLE`, không trả rỗng giả |
| TC-P05-01 | Pass | 200, 3 Stop, giá A→C 250.000, `allowed=true` |
| TC-P05-02 | Pass | Không chọn Segment: `selectedSegment=null`, vẫn `allowed=true` |
| TC-P05-03 | Pass | Chỉ có `fromStopId`: 400 `INVALID_REQUEST` |
| TC-P05-04 | Pass | Trip lạ: 404 `TRIP_NOT_FOUND` |
| TC-P05-05 | Pass | Cancelled/Departed/Completed: 200, `allowed=false`, `TRIP_NOT_SCHEDULED` |
| TC-P05-06 | Pass (test tự động) | Sau cutoff: test đồng hồ điều khiển trong CI |
| TC-P05-07 | Pass | Thiếu fare B→C: chi tiết A→B vẫn giữ 100.000, `allowed=false`, `ESSENTIAL_DATA_INCOMPLETE` |
| TC-P05-08 | Pass | `description=null`, `allowed=true` |
| TC-P05-09 | Pass | B→A: 422 `INVALID_SEGMENT` |
| TC-P05-10 | Pass (test tự động) | Lỗi truy xuất chỉ có test inject lỗi trong CI |
| TC-P07-01 | Pass | A→B: A1/B2/C1/C2 FREE, A2/B1 UNAVAILABLE, `no-store`. UI: KAT-P07-01 |
| TC-P07-02 | Pass | B→C: A2 FREE, B1 UNAVAILABLE, B2 UNAVAILABLE có `expiresAt`; A→C: A2 UNAVAILABLE. UI: KAT-P07-02 |
| TC-P07-03 | Pass | Sau `expiresAt` của B2 (cleanup tắt): B2 FREE, `expiresAt=null`, DB vẫn Pending |
| TC-P07-04 | Pass | Bộ hết ghế: 3 Segment đều 200, 6 ghế UNAVAILABLE. UI: "Đoạn này đã hết ghế trống" + 2 nút gợi ý ([ảnh](evidence/pa5-regression-main/TC-P07-04_sold-out-ui.jpg)) |
| TC-P07-05 | Pass | B→A 422; thiếu `fromStopId` 400; Trip lạ 404 |
| TC-P07-06 | Pass | Cancelled/Departed/Completed: 409 `TRIP_NOT_BOOKABLE` |
| TC-P07-07 | Pass | Biến thể thiếu fare B→C: 409 `ESSENTIAL_DATA_INCOMPLETE`. Biến thể xóa ghế C2 không chạy vì DB tích hợp có Booking tham chiếu ghế |
| TC-P07-08 | Pass | Dừng backend: "Không thể tải dữ liệu" + "Thử lại", 6 ghế "Chưa xác minh", không ghế nào FREE ([ảnh](evidence/pa5-regression-main/TC-P07-08_backend-down_UNKNOWN.jpg)); bật lại thì tự phục hồi, nút "Tiếp tục giữ ghế" bị khóa khi hết ghế |
| TC-P07-09 | Not Run (runtime) | Chu kỳ làm mới và chống ghi đè response cũ chưa đo lại trên `main`; FE test `useSeatAvailability.test.tsx` vẫn chạy trong CI |
| TC-P07-10 | Pass | Số Booking/BookingSeat/allocation trước và sau toàn bộ GET: 5/5/5 không đổi |

## 4. Ca seed PA5 (PR #24) sau merge, trên `main`

| Ca | Status | Actual |
|---|---|---|
| P04-TC-01…04 | Pass | 4 chuyến 501–504, giá 225.000/210.000/325.000/265.000, nhãn DEMO ONLY; Stop1→3 ngày D: 501–503; D+1: chỉ 504 lên 00:30, cutoff D 22:00; đảo Segment 422 |
| P05-TC-01…04 | Pass | 4 Stop, 225.000, `allowed=true`; 504 Stop1→3: 185.000, cutoff D 22:00; đảo Segment 422; Trip lạ 404 |
| P07-TC-01, 02, 04 | Pass | Sức chứa 29/45/16/34, 124 ID ghế khác nhau; Segment kề nhau cùng layout, tất cả FREE; đảo Segment 422 |
| P07-TC-03 | Not Run | Cần đúng mốc D 22:00 hoặc đồng hồ điều khiển; chỉ có `Pa5TripDemoIT` |
| SEED-TC-01…03 | Không chạy lại | Seed SQL không đổi kể từ lượt chạy trên PR head `2044534` (01/12) và lượt chạy nguyên văn seed guide `1cbb640` (03/12), cả hai Pass. Lần này seed kết hợp trên `main` exit 0 |

## 5. CTMS-33 — Katalon trên `main`

Suite `TS_CTMS33_P04_P07` chạy 16/12/2026 21:07:43 (giờ VN), Katalon 11.7.0, Chrome 159.0.8154.59, Web phục vụ
từ stack `main` `1b72532`: **5/5 Passed** (KAT-P04-01 10,2 s; KAT-P04-02 6,2 s; KAT-P04-03 6,2 s; KAT-P07-01 9,6 s;
KAT-P07-02 8,9 s). Minh chứng: [`evidence/pa5-ctms33-main/`](evidence/pa5-ctms33-main/) gồm CSV, JUnit (che tên máy/IP)
và ảnh Log Viewer. Lượt đầu 01/12 trên `f0252e6` cũng 5/5 (PR #28).

## 6. S02/S03/C01 (CTMS-30/31)

Trạng thái merge: Trip read contract #54 vào `main` ngày 16/12; P09 #39 vào `main` ngày 17/12. Ngày 17/12 adapter
PostgreSQL của S02/S03 được gộp từ Draft #56 vào **PR #27**, kèm `main`. #27 **chưa merge**, nên mọi kết quả dưới đây
là trên nhánh #27, chưa phải trên `main`.

**Kết quả chạy trên nhánh #27** (QA HTTP, 17/12, head `9a67e8c`, stack Compose dùng một lần):

- Vé do code P09 thật phát sau IPN ký HMAC giả lập. Staff đăng nhập thật.
- 10 ca TC5-S02-01…04, TC5-S03-01…05, TC5-C01-01: **7 Pass, 3 Pass (một phần)**, 0 Fail.
  - S02-02, S02-04: chưa có giao diện S02.
  - S03-02: "Booking Pending có vé" và "Trip Cancelled còn vé Valid" không tạo được bằng luồng thật, mới có unit test.
- Phát hiện về hợp đồng: phiên Staff hết hạn giữa lúc xem và lúc lưu thì POST đầu nhận `403 CSRF_INVALID`. `httpClient`
  dùng chung lấy token mới rồi gửi lại, lần đó nhận `401`. Đã ghi vào hợp đồng #27 mục 3 và nêu để Trung Hiếu quyết.
- Minh chứng trên nhánh #27: `docs/test/evidence/pa5-s02-s03-pr27/`.

**Kết quả test tự động trên nhánh #27:**

- Head `9a67e8c`: Surefire 532/532, Failsafe 625/625, `StaffCheckInPostgresIT` 7/7.
- 18/12, theo review #27 của Phương và Trung Hiếu, thêm `StaffCheckInCancellationRaceIT` (5 ca). Vé đều phát qua P09.
  - S03 tranh khóa với P10 và S04 thật, cả hai thứ tự:
    - Hủy trước thì check-in bị từ chối, không thêm audit.
    - Check-in trước thì P10 từ chối khách tự hủy.
    - Check-in trước rồi S04 hủy chuyến: vẫn hủy theo nghiệp vụ và giữ audit check-in.
  - S02 sau khi dời giờ Trip: sắp theo giờ mới trước giới hạn, snapshot Booking giữ giờ cũ.
- Head `8ce3499` (thêm `main` `f2850f9`): Surefire 557/557, Failsafe 655/655, BUILD SUCCESS.

**Kết quả chạy trên `main`:** chưa chạy. Sau khi #27 merge, Đức Hiếu chạy lại 10 ca trên `main` và cập nhật bảng theo
dõi (CTMS-34). Đến lúc đó 10 ca này vẫn là Blocked trong bảng.

## 7. Rủi ro và việc còn lại

1. **S02/S03 chưa có trên `main`:** adapter đã vào #27 ngày 17/12. Việc còn lại: review và merge #27 (maintainer
   Trung Hiếu), rồi Đức Hiếu chạy lại 10 ca S02/S03/C01 trên `main` và cập nhật bảng theo dõi. Sau đó đóng Draft #56.
2. **Ca Blocked:** lượt 1 (`02d525e`) có 38 ca Blocked, gồm P06 (#40), P09 (#39), P10 (#41), P11 (#45), P12 (#47),
   S01 (#35), S02/S03/C01 (#27), S04 (#52), A03 (#55), A04 (Draft PR #59).
   - #39, #40, #41, #45, #52, #55 merge ngày 17/12, nên lượt 2 (#61, `4a5a067`) chạy được P06, P09, P10, P11-03, S04, A03.
     Còn 22 Blocked.
   - #35 (S01) và #47 (P12) merge ngày 17/12, nên lượt 3 (#61, `f2850f9`) chạy S01-01…03, P12-02, P12-04. Còn 17 Blocked.
   - Trạng thái từng ca lấy theo kết quả thực tế trong bảng theo dõi, không suy ra từ việc PR đã merge.
   - 17 ca còn Blocked:
     - S02/S03/C01 (10 ca), chờ #27 merge.
     - A04 (3 ca), chờ #59.
     - P11-01/02 và P12-01/03 (4 ca), cần `GEMINI_API_KEY` cho môi trường QA.
3. **Pass (một phần):** 6 ca còn phần ghi **Chưa chạy** trong bảng theo dõi: P06-03, P10-02, P11-03, A03-02, A03-03, S01-01.
   Chưa tính là hoàn tất.
4. **Chưa chạy runtime:** TC-P07-09 (đo chu kỳ làm mới), P07-TC-03 PA5 (đúng mốc 22:00), biến thể xóa ghế của TC-P07-07.
5. Bản này chưa chạy lại toàn bộ trên commit khóa bản demo (CTMS-15). Khi Trung Hiếu khóa bản, chạy lại runner và Katalon.
