# BusTrip — Context UI Chung & Chuẩn Đồng Bộ Giao Diện (MASTER)

> **Phạm vi:** Toàn bộ 16 màn hình Frontend của hệ thống Quản lý Vận tải Hành khách **BusTrip** (Team 11).  
> **Phương pháp:** Kết hợp chuẩn **UI/UX Pro Max** (Three-Layer Token Architecture, Priority Rule Categories P1–P4, Anti-Patterns, Pre-Delivery Checklist) với **Design System thực tế đang chạy** tại `src/frontend/src/index.css`, `src/frontend/src/features/journey/journey.css`, `src/frontend/src/App.tsx`, `src/frontend/src/features/auth/` và `src/frontend/src/features/ai/aiChatbot.css`.  
> **Mục tiêu:** Mọi thành viên (và AI agent hỗ trợ) khi thiết kế mới hoặc chỉnh sửa màn hình đều tạo ra giao diện **cùng một ngôn ngữ thị giác, cùng token, cùng chuẩn UX/A11y**, không bị lệch phong cách giữa Passenger / Auth / Booking / AI / Staff / Admin.

---

## 0. Hướng dẫn sử dụng nhanh cho Thành viên & AI Agent

### Khi giao việc cho AI Agent (copy-paste vào prompt)
```text
Đọc kỹ file UI_DESIGN_CONTEXT.md ở thư mục gốc repo trước khi sửa/tạo UI.
Tuân thủ tuyệt đối:
1. Chỉ dùng design tokens đã định nghĩa trong src/frontend/src/index.css (không tạo biến CSS mới trùng nghĩa hoặc hardcode màu lệch palette).
2. Tái sử dụng component/class chuẩn từ journey.css và icon từ JourneyIcon.tsx (không dùng emoji làm UI icon).
3. Đáp ứng đủ các trạng thái (Loading / Empty / Error / Blocked) và Pre-Delivery Checklist ở Mục 9.
4. Không thêm thư viện UI/state mới, không đổi API contract hoặc business rules trong docs/contracts/.
```

### Ràng buộc kỹ thuật từ Contract repo
- **Stack cố định:** React 19 + TypeScript + Vite + Tailwind CSS v4 + CSS Custom Properties (`src/frontend/src/index.css`). Không cài thêm UI library thứ hai (MUI, AntD, Chakra...) khi chưa thống nhất nhóm.
- **Shell dùng chung:** Mọi màn hình được render bên trong `<main id="main-content">` của `App.tsx` (đã có Floating Glass Header, Session Banner, Footer và Floating AI Chatbot). **Không tự tạo lại Header/Navbar/Footer riêng trong từng trang.**
- **Nghiệp vụ & Dữ liệu hiển thị:**
  - Thời gian luôn hiển thị theo múi giờ **`Asia/Ho_Chi_Minh` (UTC+7)**.
  - Tiền tệ VND luôn là số nguyên, định dạng `new Intl.NumberFormat('vi-VN').format(amount) + 'đ'` (hoặc `₫`), dùng font số thẳng hàng (`tabular-nums`).
  - Không tin giá/quyền/kết quả thanh toán do client tự tính; mọi thanh toán mock/sandbox phải gắn nhãn rõ ràng (**MÔ PHỎNG** hoặc **VNPay Sandbox**).

---

## 1. Bản sắc thương hiệu & Định hướng thẩm mỹ (Style Archetype)

| Thuộc tính | Chuẩn BusTrip |
| --- | --- |
| **Tên thương hiệu** | **BusTrip** — Tagline: *"Hành trình của bạn"* / Auth slogan: *"Sẵn sàng vi vu cùng chúng tôi!"* |
| **Phong cách chủ đạo** | **Alpine Glass & Precision Timetable UI** (lấy cảm hứng từ giao diện du lịch Alpine hiện đại kết hợp bảng giờ tàu/xe chuẩn xác kiểu Thụy Sĩ). |
| **Phân sắc độ theo ngữ cảnh** | - **Trang chủ (`#home`)**: Hero ảnh toàn màn hình + thanh tìm chuyến kính mờ xanh Navy + các section xen kẽ nền sáng `#EEF2F4` và nền tối `#101828`.<br>- **Trang chức năng bên trong (`.main-inner`)**: Nền gradient xanh băng dịu (`#DCE9F7 → #EAF2FA → #E3EEF9`), thẻ/panel sáng rõ viền xanh nhạt `#BFD5EE`, độ tương phản chữ cao để dễ thao tác nhanh.<br>- **Trang xác thực (`#login`, `#register`)**: Split-card 2 cột (trái: Brand Pane + ảnh xe khách; phải: Form trắng tinh gọn).<br>- **Trang vận hành Staff & Admin**: Dùng chung hệ màu & bề mặt `.main-inner` + `.panel`, ưu tiên mật độ thông tin gọn, bảng/thẻ dễ quét, lọc nhanh, phân cấp hành động rõ ràng. |
| **Quy tắc tỷ lệ màu 60–30–10** | **60%** Nền sáng Alpine (`#EEF2F4` / gradient `#DCE9F7→#EAF2FA`) & Trắng (`#FFFFFF`) · **30%** Bề mặt panel xanh nhạt (`#F4F8FE→#E7F0FB`) & Chữ đen slate (`#101828`) · **10%** Nhấn thương hiệu **Alpine Navy (`#012651` / `#074785`)** và **Volt-Lime (`#D2ED3B`)**. |

---

## 2. Kiến trúc Design Token 3 tầng (Three-Layer Token Architecture)

Theo chuẩn `ui-ux-pro-max`, mọi màu sắc, khoảng cách, bo góc và đổ bóng phải đi qua 3 tầng token — **tuyệt đối lấy đúng tên biến đã khai báo trong `src/frontend/src/index.css`**.

### Tầng 1 & 2 — Color Tokens (Primitive → Semantic trong `index.css`)

#### Nền & Bề mặt (Surfaces)
| Token CSS | Giá trị | Mục đích sử dụng |
| --- | --- | --- |
| `--color-canvas` | `#eef2f4` | Nền tổng thể ứng dụng, nền ô phụ/tag nhạt |
| `--color-surface` | `#ffffff` | Nền form, input, modal, thẻ trắng sạch |
| `--color-surface-subtle` | `#f3f4f6` | Nền nút disabled, bề mặt phụ tĩnh |
| `--color-surface-frost` | `rgb(255 255 255 / 90%)` | Bề mặt kính mờ sáng trên nền ảnh |
| *(Inner page bg)* | `linear-gradient(180deg, #dce9f7 0%, #eaf2fa 55%, #e3eef9 100%)` | Đã áp dụng sẵn trên `.main-inner` cho mọi trang trong |
| *(Alpine Panel bg)* | `linear-gradient(180deg, #f4f8fe 0%, #e7f0fb 100%)` + border `#bfd5ee` | Bề mặt chuẩn của `.panel`, `.trip-card`, `.results-heading`, `.detail-heading` |

#### Chữ & Thương hiệu (Ink & Alpine Navy)
| Token CSS | Giá trị | Mục đích sử dụng |
| --- | --- | --- |
| `--color-ink` | `#101828` | Chữ chính (tiêu đề, nội dung quan trọng), nút chính `.sk-action-dark` / `.primary-button` |
| `--color-slate` | `#22282f` | Nền khối tối trung gian |
| `--color-slate-glass` | `rgb(34 40 47 / 82%)` | Floating Glass Header (kèm `backdrop-filter: blur(10px)`) |
| `--color-slate-deep` | `#0b111d` | Nền footer tối / khối nhấn sâu |
| `--color-navy` | `#012651` | Màu thương hiệu chủ đạo (giá tiền, hover nút tối, header AI chat, điểm nhấn chính) |
| `--color-navy-mid` | `#074785` | Kicker label, icon nhấn, hover border card, trạng thái active, focus ring |
| `--color-steel` | `#7794b4` | Điểm nhấn phụ nhẹ trên nền tối/xanh |
| `--color-muted-ink` | `#6a7282` | Chữ phụ, mô tả, metadata (luôn đạt ≥ 4.5:1 trên nền trắng `#FFFFFF`) |
| `--color-subtle-ink` | `#99a1af` | Chữ disabled hoặc placeholder tĩnh (không dùng cho nội dung cần đọc chính) |

#### Màu nhấn đặc trưng (Signature Accent — Volt-Lime)
| Token CSS | Giá trị | Quy tắc dùng |
| --- | --- | --- |
| `--color-volt` | `#d2ed3b` | **Dùng có tiết chế!** Nút tròn icon trong `.sk-action-icon`, điểm nhấn active trên nền tối (`#101828`/`#012651`), chấm trạng thái, highlight số lượng kết quả (`.results-count-pill`). **KHÔNG dùng Volt-Lime làm chữ trên nền trắng** (không đủ tương phản). |
| `--color-volt-hover` | `#c5e324` | Trạng thái hover của `.sk-action-icon` |
| `--color-volt-soft` | `rgb(210 237 59 / 22%)` | Highlight nhẹ hàng điểm xuống / nhãn phụ (luôn đi kèm chữ `--color-ink`) |

#### Viền & Chữ trên nền tối
| Token CSS | Giá trị | Mục đích |
| --- | --- | --- |
| `--color-border` | `#e5e7eb` | Đường kẻ chia phần tử bên trong panel |
| `--color-border-strong` | `#d1d5dc` | Viền nút `.outline-button`, viền khung rõ |
| `--color-dark-border` | `rgb(255 255 255 / 12%)` | Viền glass trên nền tối |
| `--color-on-dark` | `#ffffff` | Chữ chính trên nền `#101828` / `#012651` / `#074785` |
| `--color-on-dark-muted` | `rgb(255 255 255 / 72%)` | Chữ phụ trên nền tối |

#### Trạng thái ngữ nghĩa (Semantic Status — ≥ 4.5:1)
| Trạng thái | Màu chữ / viền | Màu nền | Ngữ cảnh áp dụng |
| --- | --- | --- | --- |
| **Success** | `--color-success` (`#0e6040`) | `--color-success-bg` (`#eaf7f1`) | Đang mở bán, Đã xác nhận (`Confirmed`), Đã hoàn thành (`Completed`), Vé hợp lệ (`Valid`), Đã check-in |
| **Warning** | `--color-warning` (`#8f4e0c`) | `--color-warning-bg` (`#fdf5e4`) | Đang giữ chỗ (`Pending`), Chờ đối soát (`ReviewRequired`), Sắp đóng bán, Lưu ý quan trọng |
| **Danger** | `--color-danger` (`#b42318`) | `--color-danger-bg` (`#fef2f1`) | Lỗi form/API, Hết hạn (`Expired`), Đã hủy (`Cancelled`), Thanh toán thất bại (`Failed`), Chặn mở bán |
| **Info / Active** | `--color-navy-mid` (`#074785`) | `#e8f1fb` | Đang chạy (`Scheduled`/`Departed`), Chế độ chỉ đọc AI, Thông tin hệ thống |
| **Focus Ring** | `--color-ring` (`#074785`) | — | Viền focus bàn phím `2.5px solid var(--color-ring); outline-offset: 2px;` |

#### Semantic Tokens riêng cho Sơ đồ ghế (Seat Map — Màu + Hình + Họa tiết + Chữ)
- **Ghế trống (`FREE`)**: `--seat-free-bg` (`#eef7f3`), `--seat-free-border` (`#12714c`), `--seat-free-text` (`#0b3d29`) — viền liền.
- **Ghế đang chọn (`SELECTED`)**: `.seat-selected` (`outline: 2.5px solid var(--color-navy-mid)`), nút `.seat-pick-active` nền `--color-navy-mid`, chữ `#ffffff`.
- **Ghế không khả dụng (`UNAVAILABLE`)**: `--seat-taken-bg` (`#f1f3f5`), `--seat-taken-border` (`#99a1af`), `--seat-taken-text` (`#475467`) + **sọc chéo hatch** `--seat-taken-hatch`.
- **Không xác minh được (`UNKNOWN`)**: `--seat-unknown-bg` (`#fdf5e4`), `--seat-unknown-border` (`#c5811c`), `--seat-unknown-text` (`#7a4908`) + **viền nét đứt `dashed`**.

---

### Cảnh báo đồng bộ Token (BẮT BUỘC DỌN DẸP khi đụng các file cũ)

Trong quá trình kiểm toán codebase hiện tại, một số file CSS của các feature khác đang gọi **tên biến không tồn tại trong `index.css`** nên rơi về màu fallback lệch hệ thống:

| File hiện tại | Token sai đang dùng | Thay bằng Token chuẩn trong `index.css` |
| --- | --- | --- |
| `upcomingDepartures.css`, `aiSupport.css` | `--color-foreground`, `--color-muted-foreground`, `--color-primary`, `--color-secondary`, `--color-muted` | `--color-ink`, `--color-muted-ink`, `--color-navy`, `--color-navy-mid`, `--color-surface-subtle` (hoặc `--color-canvas`) |
| `ai.css` | `--ink-muted`, `--border`, `--accent` (`#0f766e` xanh teal lạc tông), `--surface-soft` | `--color-muted-ink`, `--color-border`, `--color-navy-mid`, `--color-surface-subtle` |
| `admin.css` | Hardcode `#172b4d`, `#cbd5e1`, `#94a3b8`, `#e0f2fe`, nút thô chưa style | Dùng `.wrap`, `.page-section`, `.panel`, `.primary-button`, `.outline-button`, `.field`, và token `--color-*` |
| `journey.css` (`.empty-state`) | Lưu ý: `.empty-state` đang có nền gradient xanh đậm `#083d8c → #0f407b` nhưng `h2`/`p` mặc định là chữ tối (`--color-ink`/`--color-muted-ink`) | Với Empty/Error State trên `.main-inner`, **dùng nền sáng trắng/xanh băng** (`#ffffff` hoặc `#f4f8fe`) + chữ `--color-ink`/`--color-muted-ink`; chỉ dùng chữ `#ffffff` khi nền là xanh đậm. |

---

### Tầng 3 — Component Classes chuẩn có thể tái sử dụng ngay

Các class sau đã định nghĩa trong `src/frontend/src/features/journey/journey.css` (được import toàn cục tại `App.tsx`):

| Nhóm | Class chuẩn | Cách dùng |
| --- | --- | --- |
| **Khung trang** | `.page-section.wrap` | **Bắt buộc bọc ngoài cùng** của mọi trang nội dung (`max-width: 1200px`, gutter responsive `32/20/16px`). |
| **Tiêu đề trang** | `.results-heading` hoặc `.detail-heading` + `.section-kicker` + `<h1>` + `.page-subtitle` | Card đầu trang hiển thị ngữ cảnh UC, tên trang, mô tả ngắn, và badge/action bên phải. |
| **Nút quay lại** | `.back-link` + `<JourneyIcon name="arrowLeft" className="btn-arrow-left" />` | Đặt trên cùng trang con để quay về màn trước. |
| **Bề mặt khối** | `.panel` / `.panel-heading` / `.panel-tag` | Thẻ nội dung chính (padding `24px`, bo góc `16px`, viền `#bfd5ee`, bóng mềm). |
| **Layout 2 cột** | `.detail-grid` (`minmax(0, 1fr) 360px`) + `.detail-main` + `<aside className="panel fare-panel">` | Dùng cho trang có nội dung chính bên trái + khung tóm tắt/CTA dính (sticky) bên phải. |
| **CTA chính (Signature)** | `.sk-action.sk-action-dark` (hoặc `.sk-action-light` trên nền tối) + `.sk-action-icon` | Nút pill bo tròn có chấm tròn icon Volt-Lime `#D2ED3B` — dùng cho **1 hành động chính quan trọng nhất** trên màn hành khách. |
| **CTA chuẩn / Form** | `.primary-button` (nền `--color-ink`, pill `44px`) · `.auth-submit-btn` (gradient Navy full-width `48px` cho form Auth) | Nút chính gọn trong form, modal, thanh lọc Staff/Admin. |
| **CTA phụ / Hủy** | `.outline-button` (nền trắng, viền `--color-border-strong`, pill `44px`) | Hành động phụ, Đặt lại, Quay lại, Đóng. |
| **CTA nguy hiểm** | `.outline-button` biến thể danger (viền `--color-danger`, chữ `--color-danger`, hover nền `--color-danger-bg`) | Hủy đặt chỗ, Hủy chuyến, Xóa tuyến/trạm — **luôn đi kèm xác nhận rõ ràng**, không đặt ngang màu với nút Lưu/Tiếp tục. |
| **Form & Input** | `.field` (`label` + `input`/`select`/`textarea`), `.select-wrap`, `.field-error` | Input tối thiểu cao `46px–48px`, bo góc `12px`, `aria-invalid="true"` khi lỗi. |
| **Thông báo & Lỗi** | `.form-notice` (`role="alert"`), `.state-message` (`role="status"`), `.read-only-note`, `.eligibility-message` | Thanh thông báo viền trái `4px` theo màu ngữ nghĩa. |
| **Trạng thái Pill** | `.status-pill` (xanh lá), `.status-pill.status-blocked` (đỏ), `.results-count-pill` (Volt-Lime), `.inline-code` (monospace cho mã vé/UUID) | Luôn có chấm màu hoặc icon + chữ tiếng Việt rõ nghĩa. |
| **Tiến trình** | `.journey-progress` (`.step-done`, `.step-current`) | Stepper 3–4 bước cho luồng đặt vé hành khách. |

---

## 3. Typography, Spacing, Radius, Elevation & Motion

### Typography (đã nạp sẵn trong `src/frontend/index.html` — không thêm font mới)
- **Display / Headings / Buttons / Kicker:** `--font-display` (`"Space Grotesk", "Be Vietnam Pro", sans-serif`)
- **Body / Form / Table / UI Copy:** `--font-text` (`"Be Vietnam Pro", system-ui, sans-serif`) — tối ưu dấu tiếng Việt.
- **Brand Hero Wordmark (Auth Pane):** `"Outfit", var(--font-display)` (700/800).
- **Editorial Script (chỉ dùng cho trang marketing Home):** `--font-script` (`"Caveat", cursive`).
- **Mã đặt chỗ / Mã vé / UUID:** `--font-mono` (`ui-monospace, Menlo, Consolas, monospace`).

| Cấp độ chữ | Font & Weight | Cỡ chữ | Line-height & Tracking |
| --- | --- | --- | --- |
| **Page Title (`h1` trang trong)** | Display · 600–700 | `clamp(26px, 2.8vw, 34px)` | `1.15` · `-0.025em` |
| **Section / Panel Title (`h2`)** | Display · 600 | `20px` | `1.25` · `-0.02em` |
| **Card Title (`h3`)** | Display · 600 | `17px–18px` | `1.3` · `-0.015em` |
| **KPI / Giá nổi bật / Giờ chạy** | Display · 600–700 + `tabular-nums` | `26px–36px` | `1.08–1.12` · `-0.03em` |
| **Body chuẩn** | Text · 400–500 | `15px–16px` | `1.5–1.6` (độ rộng dòng tối đa `62–68ch`) |
| **Label Form / Metadata** | Display/Text · 600 | `13px–14px` | `1.35` |
| **Kicker / Overline** | Display · 700 · Uppercase | `12px` | `1.3` · `+0.08em` · màu `--color-navy-mid` |

### Spacing, Geometry & Shadow Scale
- **Spacing scale (bội số 4px/8px):** `--s-1: 4px`, `--s-2: 8px`, `--s-3: 12px`, `--s-4: 16px`, `--s-5: 24px`, `--s-6: 32px`, `--s-7: 48px`, `--s-8: 64px`, `--s-9: 96px`.
- **Container & Gutter:** `--wrap-max: 1200px`, `--wrap-gutter: 32px` (Desktop) → `20px` (`≤ 960px`) → `16px` (`≤ 600px`).
- **Border Radius:** `--radius-sm: 8px` (chip nhỏ/inline code), `--radius-md: 12px` (input, inner card, icon badge), `--radius-card: 16px` (panel/card chính), `24px` (Auth split-card), `--radius-nav: 28px` (floating nav), `--radius-pill: 80px` (CTA buttons, badges, pills).
- **Elevation:** `--shadow-card` (card tĩnh), `--shadow-hover` (card hover), `--shadow-dock` (split card / thanh nổi), `--shadow-modal` (hộp thoại modal & chat window).
- **Motion:** `--m-fast: 200ms`, `--m-base: 280ms`, `--m-slow: 360ms`, `--m-ease: cubic-bezier(0.22, 1, 0.36, 1)`. Chỉ animate `transform`, `opacity`, `background-color`, `border-color`, `box-shadow` — **không animate `width`/`height`/`top`/`left`**. Tôn trọng `@media (prefers-reduced-motion: reduce)`.

---

## 4. Iconography & Media

- **Chuẩn Icon duy nhất:** Dùng `<JourneyIcon name="..." />` tại `src/frontend/src/features/journey/JourneyIcon.tsx` (`viewBox="0 0 24 24"`, `strokeWidth="1.8"`, `strokeLinecap="round"`, `strokeLinejoin="round"`, `aria-hidden="true"`).
  - Bộ icon hiện có: `bus`, `search`, `pin`, `clock`, `seat`, `spark`, `steering`, `refresh`, `info`, `alert`, `arrowRight`, `arrowLeft`, `arrowUpRight`, `calendar`, `bell`, `reset`, `check`, `close`, `swap`, `user`, `menu`, `play`, `plus`, `eye`, `eyeOff`.
  - Khi màn hình mới (ví dụ Thanh toán, Soát vé QR, Quản trị) cần icon mới (như `ticket`, `qr`, `wallet`, `shield`, `trash`, `edit`, `filter`, `download`), **bổ sung trực tiếp SVG path chuẩn 24×24 vào `JourneyIcon.tsx`** để cả nhóm dùng chung.
- **KHÔNG dùng emoji (`🚌`, `✅`, `⚠️`, `💳`, `←`, `→`) làm UI icon** (ngoại lệ duy nhất là emoji picker trong tin nhắn chat của `AiChatbotWidget`).
- **Hình ảnh:** Lưu trong `src/frontend/public/images/`, luôn khai báo `width`, `height`, `object-fit: cover` và `alt` tiếng Việt có ý nghĩa.

---

## 5. Quy tắc ưu tiên UI/UX Pro Max (Priority P1 → P4)

Khi thiết kế hoặc review PR, kiểm tra theo đúng thứ tự ưu tiên sau (không đánh đổi P1/P2 lấy trang trí P3/P4):

### Priority 1 — CRITICAL: Accessibility, Contrast & Touch
1. **Độ tương phản ≥ 4.5:1** cho chữ thường, **≥ 3:1** cho chữ lớn/icon/viền control. Không đặt chữ tối trên nền Navy, không đặt chữ Volt-Lime trên nền trắng.
2. **Vùng chạm tối thiểu `44×44px`** cho mọi nút, tab, checkbox label, link hành động.
3. **Điều hướng bàn phím đầy đủ:** Mọi control có `:focus-visible` (`2.5px solid var(--color-ring)`), Modal có focus trap + phím `Escape` để đóng + trả focus về nút mở (như Guide Modal trong `App.tsx`).
4. **Không chỉ dựa vào màu sắc:** Mọi trạng thái (ghế, vé, thanh toán, chuyến) phải có **Màu + Nhãn chữ tiếng Việt + Icon/Họa tiết**.
5. **Form & Feedback ngữ nghĩa:** Mọi `<input>`/`<select>` có `<label htmlFor>`, lỗi field nối bằng `aria-invalid` + `aria-describedby`, thông báo lỗi dùng `role="alert"`, trạng thái tải/thành công dùng `role="status"`.

### Priority 2 — HIGH: Layout, Responsive & Không vỡ khung
1. **Breakpoints chuẩn:** Desktop (`≥ 1180px`), Tablet ngang (`960px–1179px`), Tablet dọc (`640px–959px`), Mobile (`320px–639px`).
2. **Không tràn ngang** ở bất kỳ viewport nào từ `375px` đến `1440px` (`min-width: 0` trên mọi grid/flex child; `overflow-wrap: anywhere` cho tên tuyến/UUID dài; bảng rộng đặt trong wrapper `overflow-x: auto`).
3. **Không nhồi màn dữ liệu vào `.handoff-card`:** `.handoff-card` có `max-width: 560px` — chỉ dùng cho thẻ xác nhận ngắn hoặc trạng thái phiên, **tuyệt đối không dùng** cho Admin/Staff table hay dashboard (phải dùng `.page-section.wrap` rộng `1200px`).
4. **Khoảng thở với Floating Chatbot (`z-index: 80`):** Góc dưới bên phải màn hình có nút AI Chatbot (`60×60px` cách lề `22px`). Mọi trang phải giữ `padding-bottom: var(--s-8)` (`64px`) trở lên để nút hành động cuối trang không bị chatbot che khuất.

### Priority 3 — MEDIUM: Visual Hierarchy & Consistency
1. **Phân cấp hành động rõ ràng:** Mỗi khu vực tối đa **1 nút Primary** (`.sk-action-dark` hoặc `.primary-button`), các hành động phụ dùng `.outline-button`.
2. **Không lặp lại cấu trúc thừa:** Dùng chung cấu trúc đầu trang chuẩn:
   `Back Link (nếu trang con)` → `Page Header Card (.results-heading / .detail-heading)` → `Inline Alert/Notice (nếu có)` → `Main Content (.panel / .detail-grid / Data Table)`.
3. **Ngôn ngữ & định dạng thống nhất:** 100% tiếng Việt tự nhiên, không trộn lẫn enum tiếng Anh thô (`Pending`, `Confirmed`, `ReviewRequired`, `Scheduled`) ra UI mà không map sang nhãn tiếng Việt.

### Priority 4 — LOW: Data Density, Empty/Loading & Polish
1. **4 trạng thái bắt buộc cho mọi màn có API:** `Loading` (`.loading-indicator` 3 chấm hoặc skeleton giữ chiều cao tránh layout shift) · `Empty` (icon + tiêu đề + hướng dẫn + CTA) · `Error` (`role="alert"` + lý do rõ + nút Thử lại/Quay lại) · `Blocked/Read-only` (giải thích quy tắc nghiệp vụ rõ ràng).
2. **Hành động không thể hoàn tác** (Hủy đặt chỗ, Hủy chuyến, Xóa trạm/tuyến): Luôn có bước xác nhận rõ hậu quả nghiệp vụ (ví dụ: hiển thị số tiền hoàn 90% hoặc lý do hủy bắt buộc), tránh `window.confirm()` mặc định của trình duyệt khi hoàn thiện UI — dùng inline confirmation panel hoặc `.modal-card` chuẩn.

---

## 6. Context UI chi tiết cho TỪNG MÀN HÌNH (16 Routes)

Tất cả các route hiện khai báo tại `src/frontend/src/shared/navigation/navigationTypes.ts`.

### Nhóm A — Luồng công khai Hành khách *(Chuẩn tham chiếu — Reference UI)*

| Route / UC | Vai trò | Kiến trúc Layout & Component chuẩn | Ghi chú đồng bộ |
| --- | --- | --- | --- |
| `#home` · **P04** (`HomePage`) | Public | Full-bleed `.sk-hero` + Glass `.search-card` (Điểm đón ⇄ Điểm trả + Ngày + Nút Tìm chuyến) + các section giới thiệu/tuyến nổi bật/dịch vụ/FAQ xen kẽ `#eef2f4` và `#101828`. | Đã chuẩn. Giữ làm chuẩn thẩm mỹ cho toàn hệ thống. |
| `#results` · **P04** (`ResultsPage`) | Public | `.page-section.wrap` → `.journey-progress` (bước 1) → `.back-link` → `.results-heading` (có `.results-count-pill` Volt-Lime) → danh sách `.trip-card` (`.trip-top` + `.trip-timing` 4 cột giờ đi–thời lượng–giờ đến–giá `.trip-price` + `.trip-bottom` cutoff & `.sk-action-dark`) → `.search-pagination`. | Đã chuẩn. Mọi danh sách chuyến ở màn khác nên tham khảo nhịp thẻ này. |
| `#details` · **P05** (`DetailsPage`) | Public | `.page-section.wrap` → `.journey-progress` (bước 2) → `.detail-heading` + `.status-pill` → `.detail-grid` (trái: `.route-timeline` đánh dấu `.route-stop-boarding` / `.route-stop-alighting`, `.vehicle-panel`, `.leg-fare-list`; phải: sticky `.fare-panel` + `.sk-action-dark.full-button`). | Đã chuẩn. |
| `#seats` · **P07** (`SeatsPage`) | Public | `.page-section.wrap` → `.journey-progress` (bước 3) → `.detail-heading` → `.seat-legend` (Trống / Không khả dụng / Không xác minh) → `.seat-layout` (trái: `.bus-map` theo tầng + `.seat-grid` + `.seat-bottom` thời điểm cập nhật; phải: sticky `.seat-summary` đếm ghế đã chọn tối đa 6 ghế + nút tiếp tục sang P08). | Đã chuẩn. |

---

### Nhóm B — Xác thực Tài khoản *(Chuẩn Split-Card Auth)*

| Route / UC | Vai trò | Kiến trúc Layout & Component chuẩn | Ghi chú đồng bộ |
| --- | --- | --- | --- |
| `#login` · **P02** (`AuthSlotPage`) | Public | `.page-section.auth-page-section.wrap` → `.auth-split-card` (trái: `<AuthBrandPane />`; phải: `.auth-form-pane` với `.auth-form-header`, `.auth-field`, `.auth-password-wrap` có nút ẩn/hiện mật khẩu `<JourneyIcon name="eye/eyeOff" />`, `.auth-submit-btn`, `.auth-switch-divider`) → `.back-link.auth-back-link`. | Đã chuẩn. Khi đã đăng nhập, hiển thị thẻ phiên hiện tại (`.panel.handoff-card`) rõ vai trò + nút Tiếp tục / Đăng xuất. |
| `#register` · **P01** (`RegistrationPage`) | Public | Dùng chung `<AuthBrandPane />` + `.auth-split-card.auth-split-card-register` + `.auth-field-row` (2 cột: Họ tên + SĐT, Mật khẩu + Xác nhận mật khẩu; xuống 1 cột ở `≤ 600px`). | Đã chuẩn. Hiển thị lỗi từng field bằng `.field-error` + `aria-invalid`. |

---

### Nhóm C — Đặt chỗ, Thanh toán & Vé của tôi *(Cần đồng bộ / Xây mới theo chuẩn)*

| Route / UC | Vai trò | Kiến trúc Layout & Component chuẩn | Việc cần đồng bộ & Quy tắc nghiệp vụ UI |
| --- | --- | --- | --- |
| `#booking-hold` · **P08** (`BookingHoldHandoffPage`) | Passenger | `.page-section.wrap` → `.back-link` → `.detail-heading` (tuyến, chặng, `.status-pill` số ghế) → `.detail-grid`:<br>- **Trái (`.detail-main`)**: `.panel` nhập tên hành khách từng ghế (1–6 ghế, `.handoff-seat-row`) + `.panel` Tóm tắt đã xác minh từ máy chủ (sau bước Preview).<br>- **Phải (`.fare-panel` sticky)**: Tổng tiền lớn `tabular-nums`, giờ đóng bán, giải thích rõ quy trình 2 bước (Preview → Confirm giữ 10 phút), nút CTA chính.<br>- **Màn kết quả giữ ghế**: Card trung tâm hiển thị Mã đặt chỗ (`.inline-code`), trạng thái `Đang giữ chỗ`, đồng hồ đếm ngược 10 phút (`tabular-nums`), nút sang Thanh toán (P09). | **Cần chỉnh ở file hiện tại:**<br>1. Thêm class `.wrap` vào `<section className="page-section wrap">`.<br>2. Thay ký tự `←`, `→`, `!` bằng `<JourneyIcon />`.<br>3. Nâng cấp lỗi `.error-state` dùng nền sáng chữ rõ + icon `alert`.<br>4. Hiển thị đồng hồ đếm ngược `mm:ss` trực quan trước khi hết hạn 10 phút; disable nút sang P09 khi hết hạn. |
| `#payment` · **P09** *(thay `FeatureSlotPage`)* | Passenger | `.page-section.wrap` → `.back-link` → `.detail-heading` (Mã đặt chỗ + **Badge rõ chế độ: `THANH TOÁN MÔ PHỎNG` hoặc `VNPAY SANDBOX`** màu Warning/Info) → `.detail-grid`:<br>- **Trái**: Thông tin chuyến, chặng, danh sách ghế & tên hành khách, lịch sử các lần thanh toán (tối đa 3 attempts, tối đa 1 `Pending`).<br>- **Phải (`.fare-panel` sticky)**: Tổng tiền VND từ server, **đồng hồ đếm ngược hạn giữ chỗ**, CTA thanh toán (`.sk-action.sk-action-dark.full-button`).<br>- **Màn kết quả thanh toán (Callback/Verify)**: Hiển thị rõ 4 trạng thái từ backend (`Thành công & Đã phát hành vé`, `Đang xác minh/Chờ đối soát`, `Thất bại — cho phép thử lại nếu còn lượt & còn hạn giữ`, `Hết hạn giữ ghế`). | **Quy tắc bắt buộc:**<br>- Không coi query redirect là bằng chứng thanh toán; luôn hiển thị trạng thái *"Đang xác minh giao dịch từ máy chủ…"* cho tới khi API xác nhận.<br>- Khi thành công, hiển thị ngay **Mã vé điện tử** (`.inline-code`) + nút sang `#my-bookings`. |
| `#my-bookings` · **P06 / P10** *(thay `FeatureSlotPage`)* | Passenger | `.page-section.wrap` → `.results-heading` ("Đặt chỗ của tôi" + bộ đếm) → Thanh lọc nhanh dạng pill tabs (`Tất cả`, `Đang giữ chỗ`, `Đã xác nhận`, `Đã hủy / Hết hạn`) → Danh sách thẻ đặt chỗ (tái cấu trúc từ `.trip-card`: mã đặt chỗ `.inline-code`, `.status-pill` theo trạng thái, tuyến + giờ lên/xuống UTC+7, số ghế, tổng tiền VND).<br>- **Chi tiết đặt chỗ / Vé (P06)**: Mở inline drawer hoặc chuyển view chi tiết với danh sách vé điện tử từng ghế (Mã vé, Hành khách, Trạng thái vé `Hợp lệ / Đã check-in / Đã hủy`).<br>- **Luồng Hủy đặt chỗ (P10)**: Mở `.modal-card` xác nhận hiển thị rõ **chính sách hoàn 90% tổng tiền** (tính từ server / hiển thị giải thích quy tắc hoàn tiền ngoài app) và **disable/giải thích rõ** nếu còn `< 12 giờ` trước giờ lên tại điểm đón hoặc đã check-in. | **Đồng bộ:**<br>- Booking `Pending` còn hạn có nút *"Tiếp tục thanh toán"* sang `#payment`.<br>- Map đủ nhãn tiếng Việt cho mọi status; dùng `tabular-nums` cho giá & giờ. |

---

### Nhóm D — Trợ lý AI (Chỉ đọc · P11 & P12)

| Route / Component | Vai trò | Kiến trúc Layout & Component chuẩn | Việc cần đồng bộ |
| --- | --- | --- | --- |
| `AiChatbotWidget` *(floating mọi trang)* | Public / Logged-in | Nút FAB tròn `60×60px` gradient Alpine Navy + chấm Volt-Lime (`z-index: 80`), mở cửa sổ chat `408×610px` bo `22px`, chuyển 2 tab (*Gợi ý chuyến P11* / *Hỗ trợ FAQ P12*), bubble người dùng Navy, bubble AI trắng viền xanh nhạt, thẻ chuyến gợi ý `.ai-chat-trip-card` có nút chọn chuyến trực tiếp sang `#details`. | Đã hài hòa tốt với Alpine Navy & Volt-Lime. Giữ làm chuẩn cho AI UI. |
| `#assistant` · **P11 / P12** (`AiAssistantHubPage`, `AiTripAssistantPage`, `AiCustomerSupportPage`) | Public / Logged-in | `.page-section.wrap` → `.results-heading` (có badge `Chỉ đọc · Dữ liệu xác thực từ hệ thống`) → Tab switcher kiểu pill đồng bộ `.ai-chat-modes` → `.panel` form nhập câu hỏi + gợi ý nhanh dạng chip pill + kết quả dùng lại `.trip-card` (P11) hoặc `.support-facts-card` (P12). | **Cần chỉnh ở `ai.css` & `aiSupport.css`:**<br>- Xóa toàn bộ biến không tồn tại (`--ink-muted`, `--border`, `--accent: #0f766e`, `--color-foreground`, `--color-muted-foreground`, `--color-primary`, `--color-muted`).<br>- Chuyển màu nhấn từ `#0f766e` (teal) sang `--color-navy-mid` (`#074785`) & `--color-navy` (`#012651`). |

---

### Nhóm E — Nghiệp vụ Nhân viên Vận hành (Staff)

> **Nguyên tắc chung Staff UI:** Môi trường thao tác nhanh tại bến xe/trên xe. Dùng chung `.page-section.wrap` (`1200px`), `.results-heading`, `.panel`, chữ rõ tương phản cao, nút ≥ `44px`, badge trạng thái dễ quét từ xa.

| Route / UC | Vai trò | Kiến trúc Layout & Component chuẩn | Việc cần đồng bộ |
| --- | --- | --- | --- |
| `#staff-departures` · **S01** (`UpcomingDeparturesPage`) | Staff | `.page-section.wrap` → `.results-heading` ("Chuyến sắp khởi hành" + badge `Múi giờ Việt Nam · UTC+7`) → `.panel` thanh lọc (Từ ngày, Đến ngày, Tuyến, Trạng thái, nút Lọc) → Danh sách `.trip-card` / `.staff-departures-trip` hiển thị: `.status-pill`, Tên tuyến, Giờ khởi hành lớn (`tabular-nums`), lưới 5 chỉ số (`Xe`, `Biển số/Mã xe`, `Chỗ đã đặt / Sức chứa`, `Điểm đầu → cuối`, `Mã chuyến`), nút hành động nhanh (sang Soát vé / Cập nhật trạng thái). | **Cần chỉnh ở `upcomingDepartures.css`:**<br>- Thay toàn bộ biến CSS sai (`--color-foreground`, `--color-muted-foreground`, `--color-primary`, `--color-secondary`, `--color-muted`) bằng token chuẩn trong `index.css`.<br>- Đổi viền/bo góc/nút sang `.panel`, `.primary-button`, `.outline-button`, `.status-pill` để đồng nhất 100% với Passenger UI. |
| `#staff-checkin` · **S02 / S03 / C01** *(thay `FeatureSlotPage`)* | Staff / Admin | `.page-section.wrap` → `.results-heading` ("Soát vé & Check-in hành khách") → `.detail-grid` (hoặc 2 khối rõ ràng):<br>- **Khối tra cứu nhanh (`.panel`)**: Ô nhập/quét **Mã vé** hoặc **Mã đặt chỗ / SĐT** lớn (`48px`), nút Tìm kiếm (`.primary-button`), hoặc chọn chuyến từ danh sách chuyến sắp chạy.<br>- **Khối kết quả vé & Hành động (`.panel`)**: Hiển thị nổi bật **Trạng thái vé** (`.status-pill`: `Hợp lệ` xanh lá / `Đã check-in` xanh navy / `Đã hủy` đỏ), Tên hành khách, Số ghế (to rõ), Chặng đón–trả, Giờ khởi hành, nút **"Xác nhận Check-in"** (`.sk-action.sk-action-dark`, disable khi không hợp lệ) + thông báo kết quả rõ ràng tức thì (`role="status"`/`role="alert"`).<br>- **Danh sách hành khách theo chuyến (nếu có)**: Bảng gọn có bộ lọc trạng thái (`Chưa check-in` / `Đã check-in`) + bộ đếm tỷ lệ lên xe (`18/34 khách`). | **Quy tắc UX soát vé:**<br>- Tối ưu cho màn hình nhỏ/tablet của phụ xe (nút chạm ≥ `48px`).<br>- Phản hồi đúng/sai phải rõ ngay bằng **màu + icon + câu tiếng Việt cụ thể** (ví dụ: *"Vé đã được check-in lúc 07:15"* thay vì chỉ báo lỗi chung). |
| `#staff-trip-status` · **S04** (`StaffTripStatusPage`) | Staff | `.page-section.wrap` → `.results-heading` ("Cập nhật trạng thái chuyến") → `.detail-grid`:<br>- **Trái**: `.panel` tra cứu theo Mã chuyến (hoặc chọn nhanh từ chuyến đang quản lý) + Thẻ thông tin chuyến chi tiết (Tuyến, Xe, Giờ xuất bến, `.status-pill` trạng thái hiện tại, thanh tiến trình trạng thái `Chờ khởi hành → Đã khởi hành → Đã hoàn thành`).<br>- **Phải (`.panel` hành động)**: Nút chuyển trạng thái hợp lệ tiếp theo (`Khởi hành` hoặc `Hoàn thành` dùng `.primary-button`), tách riêng một khu vực **Vùng hủy chuyến (Danger Zone)** có viền `--color-danger`, ô nhập lý do bắt buộc, ghi chú rõ *"Hủy chuyến bởi nhà xe sẽ áp dụng hoàn tiền 100% theo quy định"*, và nút xác nhận màu đỏ. | **Cần chỉnh ở `StaffTripStatusPage.tsx`:**<br>- Bỏ `.handoff-card` chật hẹp, bọc `.page-section.wrap` + `.results-heading` + `.detail-grid`.<br>- Hiển thị `.status-pill` cho trạng thái chuyến và tách riêng khối Hủy chuyến khỏi nút Khởi hành để tránh bấm nhầm. |

---

### Nhóm F — Quản trị Hệ thống (Administrator)

> **Nguyên tắc chung Admin UI:** Quản trị dữ liệu nhiều trường, nhiều quan hệ (Tuyến–Trạm–Xe–Lịch–Chuyến–Đặt chỗ). Dùng khung rộng `.page-section.wrap` (`1200px`), **bỏ hoàn toàn style thô trong `admin.css` và bỏ `.handoff-card` (`560px`) ở `AdminBookingPage`**. Áp dụng bố cục **KPI Strip + Filter Bar + Master-Detail (Danh sách bên trái / Form hoặc Chi tiết bên phải)**.

| Route / UC | Vai trò | Kiến trúc Layout & Component chuẩn | Việc cần đồng bộ |
| --- | --- | --- | --- |
| `#admin-dashboard` · **A01 / A03** (`AdminScheduleTripPage`) | Admin | `.page-section.wrap` → `.results-heading` ("Quản lý lịch trình & Chuyến xe" + nút chuyển nhanh sang Tuyến & Trạm) → **Thanh Tab nội bộ dạng pill** (`Lịch trình định kỳ`, `Sinh chuyến tự động`, `Danh sách & Sửa chuyến`, `Xe / Phương tiện` nếu gộp) để không dồn 4 form khổng lồ cùng lúc trên một trang.<br>- Mỗi tab dùng lưới **2 cột Master-Detail** (`minmax(320px, 0.95fr) minmax(0, 1.25fr)`): Trái là danh sách thẻ có tìm kiếm/badge trạng thái (`Đang dùng` / `Ngừng dùng` / `Chờ khởi hành`), Phải là `.panel` form tạo/sửa + bảng offset giờ dừng & giá chặng (`.tabular-value`) + khung **Xem trước (Preview)** trước khi xác nhận sinh chuyến. | **Cần chỉnh:**<br>- Thay `admin.css` bằng token `index.css` & class `.panel`, `.field`, `.primary-button`, `.outline-button`, `.status-pill`.<br>- Checkbox chọn thứ trong tuần (`T2–CN`) trình bày dạng **toggle pill chips** thay vì checkbox trần.<br>- Mọi lỗi/thành công dùng `.form-notice` / `.state-message` (có icon). |
| `#admin-routes` · **A02** (`AdminRouteStopPage`) | Admin | `.page-section.wrap` → `.results-heading` ("Quản lý tuyến và điểm dừng") → **2 tab rõ ràng** hoặc **2 cột `.panel` cân đối** (Điểm dừng / Tuyến đường):<br>- Danh sách item hiển thị dạng **selectable list item** (bo `12px`, active có viền `--color-navy-mid` + nền `#eef5fc`, kèm badge `Đang dùng` / `Ngừng dùng`).<br>- Thứ tự điểm dừng của tuyến trình bày dạng **vertical timeline mini** (số thứ tự tròn + tên trạm + cụm nút icon `Lên / Xuống / Bỏ`).<br>- Ghi chú khóa chỉnh sửa khi trạm/tuyến đã được sử dụng dùng `.read-only-note`.<br>- Thay `window.confirm` khi xóa bằng inline confirm hoặc `.modal-card`. | **Cần chỉnh:**<br>- Xóa CSS thô `.admin-shell` / `.admin-grid button` không border/radius.<br>- Áp dụng input `46px`, nút pill chuẩn, nhãn tiếng Việt rõ. |
| `#admin-bookings` · **A04** (`AdminBookingPage`) | Admin | `.page-section.wrap` → `.results-heading` ("Quản lý đặt chỗ & Đối soát") → **Hàng KPI Overview (4–6 thẻ `.panel` gọn, `grid-template-columns: repeat(auto-fit, minmax(180px, 1fr))`)**: Tổng đặt chỗ, Vé hợp lệ, Đã check-in, Đã hủy, Tổng tiền xác minh (VND `tabular-nums`), **Giao dịch cần đối soát** (highlight Warning nếu `> 0`).<br>- **Thanh lọc (`.panel`)**: Mã đặt chỗ, Tuyến, Trạng thái đặt chỗ, Trạng thái thanh toán, Khoảng ngày.<br>- **Bảng danh sách đặt chỗ (`.panel` + wrapper `overflow-x: auto`)**: Các cột rõ ràng (Mã `.inline-code`, Hành trình, Giờ lên UTC+7, Liên hệ, Tổng tiền VND căn phải `tabular-nums`, Trạng thái `.status-pill`, nút `Xem chi tiết`).<br>- **Màn chi tiết đặt chỗ**: `.back-link` về danh sách + `.detail-grid` chia rõ 4 khối: Thông tin đặt chỗ, Danh sách ghế & vé, Lịch sử thanh toán, Đối soát & Hoàn tiền. | **Cần chỉnh NGAY:**<br>- **Gỡ bỏ `.handoff-card`** đang bóp toàn bộ trang Admin Bookings vào bề rộng `560px`!<br>- Dùng `.page-section.wrap` (`1200px`) và lưới KPI + bảng dữ liệu chuẩn. |

---

## 7. Pattern CSS mẫu chuẩn cho Thành viên dùng lại (Copy-Ready)

### Khung đầu trang chuẩn (mọi trang con trong `.main-inner`)
```tsx
<section className="page-section wrap page-enter">
  <button type="button" className="back-link" onClick={handleBack}>
    <JourneyIcon name="arrowLeft" className="btn-arrow-left" />
    <span>Quay lại</span>
  </button>

  <header className="detail-heading">
    <div>
      <p className="section-kicker">PHÂN HỆ · MÃ UC</p>
      <h1>Tiêu đề màn hình</h1>
      <p className="page-subtitle">Mô tả ngắn gọn ngữ cảnh thao tác cho người dùng.</p>
    </div>
    <span className="status-pill">
      <span className="status-dot" aria-hidden="true" />
      <span>Trạng thái chính</span>
    </span>
  </header>

  {/* Nội dung chính dùng .panel hoặc .detail-grid */}
</section>
```

### Bảng dữ liệu chuẩn cho Staff / Admin (dùng token `index.css`)
```css
.bt-table-wrap {
  width: 100%;
  overflow-x: auto;
  border: 1px solid #bfd5ee;
  border-radius: var(--radius-md);
  background: var(--color-surface);
}

.bt-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 14px;
  color: var(--color-ink);
}

.bt-table th {
  padding: 12px 14px;
  text-align: left;
  font-family: var(--font-display);
  font-size: 12px;
  font-weight: 700;
  letter-spacing: 0.05em;
  text-transform: uppercase;
  color: var(--color-navy);
  background: #f0f6fd;
  border-bottom: 1px solid #bfd5ee;
  white-space: nowrap;
}

.bt-table td {
  padding: 13px 14px;
  border-bottom: 1px solid var(--color-border);
  vertical-align: middle;
}

.bt-table tbody tr:hover {
  background: #f6faff;
}

.bt-table .is-num {
  text-align: right;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}
```

### KPI Card Strip chuẩn cho Admin / Staff Overview
```css
.bt-kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(185px, 1fr));
  gap: var(--s-4);
  margin-bottom: var(--s-5);
}

.bt-kpi-card {
  padding: 18px 20px;
  border: 1px solid #bfd5ee;
  border-radius: var(--radius-card);
  background: var(--color-surface);
  box-shadow: var(--shadow-card);
}

.bt-kpi-card small {
  display: block;
  font-size: 12px;
  font-weight: 600;
  color: var(--color-muted-ink);
  text-transform: uppercase;
  letter-spacing: 0.04em;
}

.bt-kpi-card strong {
  display: block;
  margin-top: 6px;
  font-family: var(--font-display);
  font-size: 26px;
  font-weight: 700;
  line-height: 1.15;
  color: var(--color-navy);
  font-variant-numeric: tabular-nums;
}
```

---

## 8. Anti-Patterns — Những điều TUYỆT ĐỐI TRÁNH

1. **Dùng biến CSS không tồn tại:** Không dùng `--color-primary`, `--color-foreground`, `--color-muted-foreground`, `--ink-muted`, `--accent` — luôn đối chiếu `src/frontend/src/index.css`.
2. **Hardcode màu lạc hệ thống:** Không tự thêm tím neon, xanh teal (`#0f766e`), cam chói hay gradient cầu vồng ngoài palette Alpine Navy + Slate + Volt-Lime.
3. **Dùng Volt-Lime `#D2ED3B` làm màu chữ trên nền sáng** hoặc làm nền cả khối lớn gây chói và rớt chuẩn tương phản WCAG AA.
4. **Dùng emoji hoặc ký tự ASCII (`←`, `→`, `!`, `✅`, `🚌`) làm UI icon** thay vì `<JourneyIcon />`.
5. **Bóp màn hình rộng vào `.handoff-card` (`560px`)** cho danh sách, bộ lọc hoặc bảng quản trị.
6. **Tự tạo Header/Footer riêng** bên trong từng feature page (trùng với `App.tsx`).
7. **Chữ tối trên nền tối hoặc chữ trắng trên nền nhạt** (đặc biệt kiểm tra kỹ `.empty-state`, `.error-state`, badge trạng thái).
8. **Hiển thị raw enum tiếng Anh hoặc ISO UTC timestamp** trực tiếp cho người dùng (`2026-12-20T01:00:00Z`, `ReviewRequired`) thay vì định dạng Việt Nam (`Asia/Ho_Chi_Minh`).
9. **Nút bấm thiếu `cursor: pointer`, thiếu `:disabled` style, hoặc nhỏ hơn `44px`** chiều cao chạm.
10. **Ghi đè hoặc xóa focus outline (`outline: none`)** mà không có `:focus-visible` thay thế.
11. **Hành động xóa/hủy đặt ngay cạnh nút chính cùng màu** mà không có phân cấp Danger + xác nhận rõ ràng.
12. **Thêm thư viện UI/CSS framework thứ hai** hoặc CSS global đụng tên class có sẵn trong `journey.css` (luôn dùng prefix theo feature như `.bt-*`, `.admin-*`, `.staff-*`, `.booking-*`, `.payment-*`).

---

## 9. Pre-Delivery UI Checklist (Kiểm tra trước khi mở PR)

Tác giả và Reviewer tự kiểm tra đủ các mục sau trước khi merge:

### 1. Visual & Token Sync
- [ ] Trang nằm trong `.page-section.wrap` (trừ `#home`), dùng đúng biến CSS trong `src/frontend/src/index.css`.
- [ ] Không còn mã màu hardcode lạc palette và không còn biến CSS không tồn tại.
- [ ] Font chữ chỉ dùng hệ thống font đã nạp (`Space Grotesk`, `Be Vietnam Pro`, `Outfit`, `monospace`).
- [ ] Mọi icon dùng `<JourneyIcon />` (SVG stroke `1.8px`), không dùng emoji làm UI icon.
- [ ] Giá tiền VND, giờ giấc (`UTC+7`), số ghế, đếm ngược đều dùng `tabular-nums`.

### 2. Interaction, Contrast & Accessibility (P1)
- [ ] Tương phản chữ/nền đạt **≥ 4.5:1** ở mọi thẻ, nút, badge, thông báo lỗi, empty state.
- [ ] Mọi nút, input, select, link tương tác đạt vùng chạm tối thiểu **44×44px** và có `cursor: pointer` / `cursor: not-allowed` khi disabled.
- [ ] Kiểm tra bằng phím `Tab` / `Shift+Tab` / `Enter` / `Escape`: thấy rõ `:focus-visible` ring, không bị kẹt focus, modal có focus trap.
- [ ] Form có `<label htmlFor>`, lỗi từng trường nối `aria-invalid` + `aria-describedby`, thông báo hệ thống có `role="alert"` hoặc `role="status"`.

### 3. Responsive & Layout Integrity (P2)
- [ ] Kiểm tra ở 3 kích thước: **Mobile `375px`**, **Tablet `768px`**, **Desktop `1280px–1440px`**.
- [ ] Không có thanh cuộn ngang ngoài ý muốn ở body; bảng dữ liệu rộng có container cuộn ngang riêng.
- [ ] Nội dung cuối trang không bị nút Floating AI Chatbot (góc dưới phải) che khuất.
- [ ] Hover không gây giật/nhảy layout (chỉ `translateY(-1px..-2px)` hoặc đổi màu/shadow nhẹ).

### 4. States & Domain Accuracy
- [ ] Đủ 4 trạng thái: **Loading**, **Empty**, **Error** (có hướng xử lý/thử lại), và **Blocked / Read-only** (nếu UC có điều kiện chặn).
- [ ] Mọi enum trạng thái đã map sang tiếng Việt rõ ràng; nhãn **MÔ PHỎNG / VNPay Sandbox** hiện rõ ở luồng thanh toán.
- [ ] Các kiểm tra bắt buộc phía FE trong `src/frontend/` đều pass:
  ```powershell
  npm.cmd run lint
  npm.cmd run typecheck
  npm.cmd test
  npm.cmd run build
  ```
