# CTMS-28 — Kiểm thử Gợi ý chuyến bằng AI (UC-P11)

- **Nhánh:** `CTMS-28-p11-trip-suggestion`
- **Use case:** `UC-P11 Get AI Trip Recommendations` (phối hợp `PA5-AI-ACCESS`, `TripQueryPort` contract 0.2 từ `CTMS-26`, tái dùng luồng `UC-P04`/`UC-P05`).
- **Reviewer đề xuất:** Minh Phương.
- **Ngày kiểm thử:** 10/12/2026 (giờ Việt Nam).
- **Môi trường kiểm thử:**
  - Backend: Docker Compose `compose.test.yaml` (Java 21 + PostgreSQL 16.16 trên tmpfs, Flyway V1–V6).
  - Frontend: Node.js + Vitest 5.1.0 / Testing Library / TypeScript / ESLint / Vite.

## 1. Bảng các ca kiểm thử bàn giao (UC-P11)

| Mã ca | Dữ liệu kiểm thử | Bước chạy | Actual Result | Status | Tester | Tested Date | Lỗi tương ứng (nếu Failed) |
|---|---|---|---|---|---|---|---|
| **TC-P11-01** — Gợi ý chuyến thật & mở chi tiết P05 (Basic Flow) | Fixture `/fixtures/trip_demo.sql` (`Demo Stop A`, `Demo Stop C`, chuyến `DAY` giá đoạn `250.000đ`, xe `Demo coach`). Câu tiếng Việt: `"Tìm xe Demo coach từ Demo Stop A đi Demo Stop C ngày 20/11/2026 buổi sáng dưới 300k"`. | 1. Lấy `SESSION` cookie & CSRF token tại `GET /api/session/csrf` (phiên ẩn danh).<br>2. Gửi `POST /api/v1/ai/trip-recommendations` với câu mô tả trên.<br>3. Mở chi tiết chuyến `GET /api/v1/trips/{tripId}?fromStopId=...&toStopId=...` (và trên UI `#assistant` bấm **Xem chi tiết →**). | BE (`AiTripRecommendationIT.recommendsRealTripsFromPostgresAndCanOpenP05TripDetails`): trả `200`, `status="Success"`, `sourceType="TRIP_QUERY_PORT"`, trả đúng 1 chuyến thật `DAY` giá `250000đ`; gọi P05 `GET /api/v1/trips/{tripId}` trả `200`, khớp `fareAmountVnd=250000` và `bookingEligibility.allowed=true`. FE (`AiTripAssistantPage.test.tsx`): hiển thị thẻ chuyến thật + giá và mở đúng màn hình chi tiết P05. | **PASS** | Antigravity (auto) | 10/12/2026 | — |
| **TC-P11-02** — Thiếu dữ liệu bắt buộc & `intent = UNCLEAR` (`A1`) | (a) Câu thiếu điểm trả và ngày lên xe: `"Tìm xe xuất phát từ Demo Stop A"`.<br>(b) Draft có đủ trường nhưng Gemini đánh dấu `intent = "UNCLEAR"` kèm `clarificationNote`. | 1. Gửi `POST /api/v1/ai/trip-recommendations` với câu thiếu dữ liệu.<br>2. Kiểm tra `TripCriteriaValidatorTest.asksClarificationWhenIntentIsUnclearEvenIfAllFieldsArePresent` và UI `#assistant`. | BE (`AiTripRecommendationIT.asksClarificationWhenRequiredCriteriaMissing` & `TripCriteriaValidatorTest`): trả `200`, `status="Clarification"`, `reason="INVALID_CRITERIA"`, hiển thị `understoodCriteria` (`Demo Stop A`), liệt kê `missingFields=["toStop","boardingDate"]`, `trips=[]`, `suggestedUseCase="UC-P04"`. Với `intent="UNCLEAR"` dù đủ trường vẫn trả `ClarificationNeeded` kèm `invalidFields=["intent"]`, không tự suy diễn truy vấn chuyến. FE: hiển thị panel làm rõ và nút chuyển sang UC-P04. | **PASS** | Antigravity (auto) | 10/12/2026 | — |
| **TC-P11-03** — Provider không phản hồi / timeout > 10s (`A4`) | Câu hợp lệ `"Tìm xe từ Demo Stop A đi Demo Stop C ngày 20/11/2026"` khi `LlmGateway` ném `AiProviderAccessException(PROVIDER_TIMEOUT)`. | 1. Giả lập Gemini quá hạn 10 giây.<br>2. Gửi `POST /api/v1/ai/trip-recommendations`.<br>3. Trên UI `#assistant`, bấm **Mở tìm chuyến thủ công (UC-P04)**. | BE (`AiTripRecommendationIT.returns503FallbackWhenProviderDoesNotRespond` & `TripRecommendationServiceTest`): trả `503`, `code="AI_TIMEOUT"`, `status="Fallback"`, `reason="TIMEOUT"`, `suggestedUseCase="UC-P04"`, `fieldErrors=[]`, không có `retryAfterSeconds`, không bịa chuyến. FE: hiển thị cảnh báo quá thời gian và chuyển về trang tìm chuyến UC-P04 khi bấm nút. | **PASS** | Antigravity (auto) | 10/12/2026 | — |
| **TC-P11-04** — Chạm hạn mức 5 yêu cầu/60 giây (`A4`, `BR-P11-06`) | 6 yêu cầu liên tiếp trong 60 giây trên cùng 1 phiên ẩn danh (`SESSION` cookie) với câu hợp lệ. | 1. Gửi 5 yêu cầu `POST /api/v1/ai/trip-recommendations` liên tiếp.<br>2. Gửi yêu cầu thứ 6.<br>3. Kiểm tra HTTP status, header `Retry-After`, JSON fallback và UI. | BE (`AiTripRecommendationIT.returns429WithRetryAfterWhenPerMinuteQuotaExceeded` & `InMemoryAiQuotaRepositoryTest`): 5 yêu cầu đầu trả `200`, yêu cầu thứ 6 trả `429`, header `Retry-After > 0`, `code="AI_LIMIT_REACHED"`, `status="Fallback"`, `reason="LIMIT_REACHED"`, `suggestedUseCase="UC-P04"`, `retryAfterSeconds > 0`. FE: hiển thị cảnh báo kèm số giây chờ và nút mở UC-P04. | **PASS** | Antigravity (auto) | 10/12/2026 | — |
| **TC-P11-05** — Thiếu dữ liệu chuyến thiết yếu (`A5`) & bộ lọc giá sai định dạng | (a) Xóa `leg_fare` trên DB test khiến mọi chuyến ứng viên thiếu dữ liệu thiết yếu (`ESSENTIAL_DATA_INCOMPLETE`).<br>(b) Response Gemini trả `maxFareAmountVnd` sai kiểu/định dạng (`"350k"`, `350000.5`, `true`, `{}`, `[]`). | 1. Xóa giá chặng trong DB test rồi gửi yêu cầu tìm chuyến A→C.<br>2. Chạy `TripCriteriaDraftParserTest` và `TripRecommendationServiceTest` với `maxFareAmountVnd` sai định dạng. | BE (`AiTripRecommendationIT.returns503FallbackWhenAllCandidateTripsHaveIncompleteEssentialData`): trả `503 AI_SERVICE_UNAVAILABLE`, `status="Fallback"`, `suggestedUseCase="UC-P04"`, không hiển thị chuyến chưa xác thực. `TripCriteriaDraftParserTest` & `TripRecommendationServiceTest`: từ chối giá sai kiểu bằng `PROVIDER_INVALID_RESPONSE` → `503 AI_SERVICE_UNAVAILABLE` và tuyệt đối không gọi `TripQueryPort.findSellableTrips` với ngân sách bị bỏ qua. | **PASS** | Antigravity (auto) | 10/12/2026 | — |

## 2. Kết quả chạy kiểm thử tự động

- **Backend (Docker Java 21 + PostgreSQL 16.16):**
  - Bộ test AI tập trung (`TripCriteriaDraftParserTest`, `TripRecommendationServiceTest`, `TripCriteriaValidatorTest`, `InMemoryAiQuotaRepositoryTest`, `AiTripRecommendationIT`): **18/18 unit tests PASS**, **5/5 integration tests PASS** (`BUILD SUCCESS`).
  - Lần chạy toàn backend (`verify` trước khi sửa 5 test `AiTripRecommendationIT`): toàn bộ các unit test hiện có và **370/370** integration test hiện có của các module khác đều **PASS**.
- **Frontend (`src/frontend/`):**
  - `npm.cmd run lint`: **PASS** (0 errors, 0 warnings)
  - `npm.cmd run typecheck`: **PASS**
  - `npm.cmd test`: **PASS** (**13/13** test files, **88/88** tests, gồm 4 test UC-P11 trong `AiTripAssistantPage.test.tsx`)
  - `npm.cmd run build`: **PASS**

## 3. Lệnh tái lập kiểm thử

### Backend
```powershell
docker compose -f compose.test.yaml run --rm backend-test sh ./mvnw -B -ntp verify '-Dit.test=AiTripRecommendationIT' '-Dtest=TripCriteriaDraftParserTest,TripCriteriaValidatorTest,TripRecommendationServiceTest,InMemoryAiQuotaRepositoryTest' '-DfailIfNoTests=true'
docker compose -f compose.test.yaml down
```

### Frontend
```powershell
Set-Location src/frontend
npm.cmd run lint
npm.cmd run typecheck
npm.cmd test
npm.cmd run build
```
