# Bàn giao khung Frontend PA5 — Session/CSRF, Điều hướng, Trạng thái chung & Nối P07 → P08

Tài liệu này hướng dẫn các owner nối UI của từng UC vào khung Frontend dùng chung trên nhánh `feat/pa5-fe-session-routing` (tách từ `main`).

## 1. Thành phần đã bàn giao

| Thành phần | Vị trí | Trách nhiệm |
|---|---|---|
| HTTP Client + CSRF | `src/frontend/src/shared/api/httpClient.ts` | Gọi API cùng origin (`credentials: 'same-origin'`), tự lấy/đính kèm `X-CSRF-TOKEN` từ `GET /api/session/csrf` cho `POST`/`PUT`/`PATCH`/`DELETE`, tự làm mới CSRF 1 lần nếu gặp `403` do token cũ, phân biệt `401` (`unauthenticated`) vs `403` (`forbidden`/`csrf`). |
| Auth API & Session State | `src/frontend/src/shared/session/` | Khôi phục phiên khi tải lại trang qua `GET /api/v1/auth/session`, cung cấp `useSession()` (`status`, `user`, `notice`, `login`, `logout`, `hasRole`), tự làm mới CSRF sau `login`/`logout`, tự xóa phiên & bật thông báo khi có request trả `401`. |
| Điều hướng & Guard | `src/frontend/src/shared/navigation/` | `NavigationProvider`, `useNavigation()`, `APP_ROUTES` và `RouteGuard` phân tách rõ `401` (chưa đăng nhập, giữ `returnTo`) và `403` (sai vai trò). |
| Trạng thái chọn ghế & Nối P07 → P08 | `src/frontend/src/shared/booking/` + `src/frontend/src/features/booking/BookingHoldHandoffPage.tsx` | Lưu nháp chọn 1–6 ghế từ `SeatsPage` (P07) qua `BookingDraftProvider` (giữ nguyên khi bị chuyển sang đăng nhập), gọi P08 hai bước `POST /api/v1/bookings/preview` → `POST /api/v1/bookings`, xử lý `401`, `403`, `409 PRICE_CHANGED`, `409 SEAT_CONFLICT`. |

## 2. Cách mỗi owner nối UI cho UC của mình

### Gọi API có ghi dữ liệu (POST/PUT/PATCH/DELETE)
Không tự gọi `fetch` trực tiếp hay lưu token vào `localStorage`. Dùng `apiRequest`:

```ts
import { apiRequest } from '../../shared/api/httpClient'

const data = await apiRequest<MyDto>('/bookings/123/cancel', {
  method: 'POST',
  body: { reason: 'USER_REQUEST' },
})
```

### Đọc phiên và phân quyền theo vai trò
```ts
import { useSession } from '../../shared/session/sessionContext'

const { user, status, hasRole, logout } = useSession()
```

### Gắn màn hình feature vào route có sẵn
Mở `src/frontend/src/App.tsx` và thay `<FeatureSlotPage routeId="..." />` bằng component của UC tương ứng:
- **Trung Hiếu (P01/P02/P03)**: mở rộng `src/frontend/src/features/auth/AuthSlotPage.tsx` (đã nối sẵn `useSession().login` và điều hướng `returnTo`).
- **Huy (P08/P09)**: kiểm tra DTO của `bookingHandoffApi.ts` khớp JSON thực tế của BE P08; thay slot `payment` cho P09 (đọc `useBookingDraft().lastBooking`).
- **Đức Hiếu (S02/S03/C01)**: thay slot `staff-checkin` (đã bọc sẵn `RouteGuard allowedRoles={['STAFF', 'ADMINISTRATOR']}`).
- **Phương & owner quản trị (A01–A04/S04)**: thay slot `admin-dashboard` (đã bọc sẵn `RouteGuard allowedRoles={['ADMINISTRATOR']}`).
- **Owner P06/P10**: thay slot `my-bookings` (đã bọc sẵn `RouteGuard allowedRoles={['PASSENGER']}`).
- **Owner P11/P12**: thay slot `ai-assistant`.

## 3. Điều kiện merge & tích hợp E2E (Integration Gate)

> [!IMPORTANT]
> **Branch này chỉ chứa phần Frontend** (`feat/pa5-fe-session-routing`) và **chưa có implementation Backend** cho các endpoint PA5 dưới đây:
> - `POST /api/v1/auth/login`, `GET /api/v1/auth/session`, `POST /api/v1/auth/logout` (**P02 — Trung Hiếu**)
> - `POST /api/v1/bookings/preview`, `POST /api/v1/bookings` (**P08 — Huy**)
>
> Do đó, riêng branch này **không thể chứng minh đăng nhập thật hoặc giữ ghế thật end-to-end**; các test hiện tại kiểm chứng hành vi contract/UI với HTTP mock. Việc nghiệm thu E2E bắt buộc thực hiện ở bước tích hợp khi merge/chạy chung với nhánh BE của Trung Hiếu (P02) và Huy (P08).

### Lưu ý phối hợp cần khớp với BE
- **P02 (Trung Hiếu)**:
  - Khớp 3 endpoint auth và đúng tên vai trò `PASSENGER | STAFF | ADMINISTRATOR`.
  - `GET /api/v1/auth/session` trả `401` khi thiếu/hết phiên (FE chỉ coi `401` là chưa đăng nhập; `404`/`5xx`/lỗi mạng được giữ ở trạng thái `error` có nút `Thử lại`).
  - Trong `SecurityConfiguration`, nếu muốn FE tự động refresh CSRF và retry 1 lần khi CSRF token hết hạn, BE cần trả mã lỗi riêng cho CSRF (ví dụ `CSRF_INVALID` thay vì dùng chung `ACCESS_DENIED`); với `403 ACCESS_DENIED` do sai quyền/vai trò, `httpClient` trả lỗi ngay và không retry.
- **P08 (Huy)**:
  - Khớp JSON của `POST /api/v1/bookings/preview`, `POST /api/v1/bookings` và mã lỗi `PRICE_CHANGED`, `SEAT_CONFLICT`, `TRIP_NOT_BOOKABLE`.
- **Phạm vi đồng bộ phiên**:
  - `sessionEvents.ts` hiện đồng bộ trạng thái phiên và `BookingDraftProvider` trong **cùng một tab** (và bỏ qua `401` trả về trễ từ request của phiên trước khi người dùng đã đăng nhập mới). Nếu team yêu cầu đồng bộ tức thì giữa nhiều tab (logout/đổi tài khoản ở tab khác), có thể bổ sung `BroadcastChannel` hoặc kiểm tra lại `GET /api/v1/auth/session` khi `visibilitychange` sang `visible`.
