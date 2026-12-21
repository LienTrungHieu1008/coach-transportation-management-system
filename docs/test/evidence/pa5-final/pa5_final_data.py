"""Kết quả lượt chạy cuối PA5 (lượt 5) trên bản nộp `main` `f12d9af`, ngày 21/12/2026.

Một nguồn dữ liệu duy nhất cho bảng kết quả trong `docs/test/pa5-test-cases.md`, phần tổng hợp trong
`docs/test/pa5-test-report.md` và hai file `PA5-Group11-test-*.xlsx`. Sinh lại bằng `build_pa5_docs.py`.
Actual Result tóm tắt log runner và ghi chép kiểm tay; số liệu gốc nằm trong thư mục Evidence của từng dòng.
"""

COMMIT = "f12d9af"
TEST_DATE = "21/12/2026"
TESTER = "Đinh Đức Hiếu"

E = "evidence/pa5-final/"
REG, MAIN, R2, R3 = E + "regression/", E + "main/", E + "round2/", E + "round3/"
SS, A4, C1, A3, UI, KAT, S1U = (E + "s02s03/", E + "a04/", E + "c01/", E + "a03/", E + "ui/", E + "katalon/",
                                E + "s01-unavailable/")
CO = E + "closeout/"
AI = E + "ai/"
VNP = E + "vnpay/"

# Thứ tự in bảng; tên theo UC Specification v2 (docs/requirements).
FEATURES = [
    ("UC-P01", "Register Account", "Đăng ký tài khoản Passenger", "Trung Hiếu"),
    ("UC-P02", "Log In", "Đăng nhập, khôi phục và hết hạn phiên", "Trung Hiếu"),
    ("UC-P03", "Log Out", "Đăng xuất, vô hiệu phiên và CSRF", "Trung Hiếu"),
    ("UC-P04", "Search Trips", "Tìm chuyến theo Stop lên/xuống và ngày", "Phương"),
    ("UC-P05", "View Trip Details", "Xem chi tiết chuyến, giá chặng, điều kiện đặt", "Phương"),
    ("UC-P06", "View Electronic Ticket and Booking History", "Lịch sử Booking và vé điện tử", "Huy"),
    ("UC-P07", "View Seat Availability", "Tình trạng ghế theo Segment", "Huy"),
    ("UC-P08", "Create Temporary Booking", "Giữ chỗ 10 phút, tạo Booking Pending", "Huy"),
    ("UC-P09", "Make Test Payment", "Thanh toán VNPay Sandbox, IPN, phát vé", "Huy"),
    ("UC-P10", "Cancel Booking", "Hủy Booking và yêu cầu hoàn tiền", "Huy"),
    ("UC-P11", "Get AI Trip Recommendations", "Gợi ý chuyến bằng AI (Gemini)", "Hoàng"),
    ("UC-P12", "Ask AI Customer Support", "Hỏi đáp hỗ trợ khách hàng bằng AI", "Hoàng"),
    ("UC-S01", "View Upcoming Departures", "Chuyến sắp khởi hành và số vé", "Phương"),
    ("UC-S02", "Look Up Booking", "Staff tra cứu Booking/vé", "Đức Hiếu"),
    ("UC-S03", "Check In Passenger", "Staff check-in từng vé", "Đức Hiếu"),
    ("UC-C01", "Validate Ticket for Check-in", "Kiểm tra điều kiện check-in (S03 include)", "Đức Hiếu"),
    ("UC-S04", "Update Trip Status", "Khởi hành, hoàn thành, hủy chuyến", "Trung Hiếu"),
    ("UC-A01", "Manage Vehicles and Seat Layout", "Quản lý xe và sơ đồ ghế", "Phương"),
    ("UC-A02", "Manage Routes and Stops", "Quản lý tuyến và điểm dừng", "Phương"),
    ("UC-A03", "Manage Schedules and Trip Instances", "Lịch chạy và sinh chuyến", "Phương"),
    ("UC-A04", "Review Bookings and Operations Overview", "Tổng quan Booking (chỉ đọc)", "Trung Hiếu"),
]

# Theo mẫu test-cases v1.1 và PA5: Status chỉ là Pass / Fail; Blocked = chưa chạy được, ghi lý do ở Actual và mục duyệt.
STATUSES = ["Pass", "Fail", "Blocked"]

FEATURE_DESC = {
    "UC-P01": "Khách tạo tài khoản Passenger bằng họ tên, email, SĐT, mật khẩu; không tự tạo Staff/Admin",
    "UC-P02": "Đăng nhập theo vai trò, khôi phục phiên khi tải lại, hạn chế khi sai nhiều lần, hết hạn khi rảnh",
    "UC-P03": "Đăng xuất, vô hiệu phiên phía server, đổi CSRF token; không ảnh hưởng hold đang có",
    "UC-P04": "Tìm chuyến theo điểm lên, điểm xuống, ngày (giờ VN); chỉ chuyến còn bán, đúng giá chặng",
    "UC-P05": "Xem điểm dừng, giờ, giá chặng đã chọn và điều kiện đặt của một chuyến",
    "UC-P06": "Passenger xem lịch sử Booking của mình và vé điện tử, không xem được Booking người khác",
    "UC-P07": "Xem ghế trống/không khả dụng theo đoạn (Segment); hold hết hạn trả ghế về trống",
    "UC-P08": "Chọn ghế, nhập tên hành khách, giữ chỗ 10 phút tạo Booking Pending; chống trùng ghế",
    "UC-P09": "Thanh toán VNPay Sandbox, xử lý IPN có chữ ký, phát vé đúng một lần",
    "UC-P10": "Hủy Booking trước giờ lên 12 giờ, tính hoàn tiền và phí, tạo yêu cầu hoàn",
    "UC-P11": "Trợ lý AI đọc câu hỏi tự nhiên, gợi ý chuyến có thật; fallback khi provider lỗi",
    "UC-P12": "Hỏi đáp hỗ trợ khách hàng bằng FAQ đã duyệt và dữ liệu Booking của chính người hỏi",
    "UC-S01": "Staff xem chuyến sắp khởi hành, số vé đã phát và đã check-in",
    "UC-S02": "Staff tra cứu Booking/vé theo mã đặt chỗ, mã vé hoặc SĐT; chỉ đọc",
    "UC-S03": "Staff check-in từng vé của chuyến đã chọn, ghi audit",
    "UC-C01": "Kiểm tra điều kiện check-in của một vé (include của S03), không ghi dữ liệu",
    "UC-S04": "Staff chuyển trạng thái chuyến: khởi hành, hoàn thành, hủy (kèm hoàn tiền)",
    "UC-A01": "Admin tạo xe theo mẫu sơ đồ ghế, quản lý biển số, vô hiệu xe",
    "UC-A02": "Admin quản lý điểm dừng và tuyến (thứ tự điểm dừng)",
    "UC-A03": "Admin tạo lịch chạy, xem trước và sinh chuyến; bảo vệ chuyến đã có giao dịch",
    "UC-A04": "Admin xem tổng quan Booking, vé, tiền đã thu, đối soát; chỉ đọc",
}

# id: (status, actual, [evidence], [bug ids])
ROWS = {
    "TC5-P01-01": ("Pass", "API: đăng ký 201; DB có đúng 1 tài khoản PASSENGER ACTIVE, mật khẩu băm `$2a$`; không tạo phiên "
                   "(GET session 401). UI: điền đủ họ tên, email, SĐT, mật khẩu, xác nhận → chuyển sang Đăng nhập kèm "
                   "thông báo đăng ký thành công", [MAIN, UI + "p01-01-register-success.jpg"], []),
    "TC5-P01-02": ("Pass", "Email đã có, viết khác hoa/thường → 409 EMAIL_ALREADY_REGISTERED; tài khoản cũ giữ nguyên", [MAIN], []),
    "TC5-P01-03": ("Pass", "Thiếu họ tên / xác nhận sai / email sai → 400 INVALID_REGISTRATION_INPUT kèm đúng trường "
                   "(fullName, confirmPassword, email); 0 tài khoản tạo thêm; gửi role=ADMINISTRATOR → 201 nhưng lưu PASSENGER",
                   [MAIN], []),
    "TC5-P02-01": ("Pass", "API: Passenger/Staff/Admin đăng nhập → GET session 200 với role PASSENGER/STAFF/ADMINISTRATOR. "
                   "UI: Passenger đăng nhập → header \"Xin chào, <tên>\"; tải lại trang vẫn giữ phiên",
                   [MAIN, UI + "p02-01-passenger-session-restored.jpg"], []),
    "TC5-P02-02": ("Pass", "Sai mật khẩu / email lạ / tài khoản DISABLED → cùng 401 LOGIN_FAILED, không lộ email có tồn tại", [MAIN], []),
    "TC5-P02-03": ("Pass", "5 lần sai → 401 ×4 rồi 429; đúng mật khẩu khi đang bị hạn chế → 429 Retry-After=300; hết hạn chế → 200; "
                   "sai tiếp → 401 (bộ đếm reset, không khóa vĩnh viễn)", [MAIN], []),
    "TC5-P02-04": ("Pass", "API: Passenger rảnh 29:55 → 200, 30:01 → 401; Staff 14:55 → 200, 15:01 → 401 (mỗi mốc một phiên). "
                   "UI (Passenger, lùi thời điểm hoạt động của phiên trong DB thử): rảnh 29:55 → mở chi tiết Booking bình thường; "
                   "rảnh 30:01 → bấm \"Đặt chỗ của tôi\" hiện \"Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại để tiếp tục.\", "
                   "trang 401 \"Khu vực cần đăng nhập\", header về \"Đăng nhập\", không còn dữ liệu Booking",
                   [MAIN, UI + "p02-04-idle-29m55-still-signed-in.jpg", UI + "p02-04-idle-30m01-session-expired.jpg"], []),
    "TC5-P03-01": ("Pass", "API: logout 204; gửi lại cookie cũ → 401. UI: Đăng xuất → header chỉ còn \"Đăng nhập\", "
                   "session/bookings → 401", [MAIN, UI + "p03-01-logged-out.jpg"], []),
    "TC5-P03-02": ("Pass", "Booking Pending trước đăng xuất và sau đăng nhập lại có cùng expiresAt; không tạo hold mới", [MAIN], []),
    "TC5-P03-03": ("Pass", "Sau đăng xuất, POST với cookie + CSRF cũ → 403 CSRF_INVALID, không ghi dữ liệu", [MAIN], []),
    "TC5-P04-01": ("Pass", "API 200: 4 chuyến 501–504, giá 225.000/210.000/325.000/265.000. UI: Nước Ngầm → Bắc Vinh 22/12 hiện "
                   "4 chuyến 06:00/09:00/13:00/22:30 đúng giá, nhãn DEMO ONLY. Katalon KAT-P04-01 (dữ liệu PA4) Passed",
                   [REG, UI + "p04-01-search-results.jpg", KAT], []),
    "TC5-P04-02": ("Pass", "API: ngày D → 501–503; D+1 → chỉ 504 lên 00:30, đóng bán D 22:00. UI: Phủ Lý → Bắc Vinh 22/12 hiện "
                   "3 chuyến 08:00/11:00/15:00; 23/12 hiện 1 chuyến 00:30–04:45, 185.000đ, \"Đóng bán 22:00:00 22/12/26\"",
                   [REG, UI + "p05-02-trip504-d1-details.jpg"], []),
    "TC5-P04-03": ("Pass", "API Stop3 → Stop0: 422 INVALID_SEGMENT. UI (Katalon KAT-P04-03, C → A): \"Đoạn đường chưa hợp lệ\" "
                   "và nút \"Sửa tiêu chí tìm kiếm\", không hiện \"N chuyến phù hợp\"", [REG, KAT], []),
    "TC5-P04-04": ("Pass", "Runtime (giờ chạy Trip 501 dời trong DB thử để giờ đóng bán = 14:59:55): tìm Nước Ngầm → Bắc Vinh "
                   "lúc giờ đóng bán -999 ms → 200, có Trip 501; lúc giờ đóng bán +20 ms → 200, không còn Trip 501; chi tiết sau "
                   "giờ đóng bán allowed=false. Trip Cancelled/Departed/Completed bị loại khỏi kết quả; thiếu leg fare → 503 "
                   "TRIP_DATA_UNAVAILABLE; ngày đã qua → 422 PAST_BOARDING_DATE", [CO, REG], []),
    "TC5-P05-01": ("Pass", "API 200: 4 Stop, leg 70.000/55.000/100.000, tổng 225.000, allowed=true. UI: chi tiết chuyến 06:00 hiện "
                   "4 Stop theo thứ tự, giá từng chặng và tổng 225.000đ", [REG, UI + "p05-01-trip-details.jpg"], []),
    "TC5-P05-02": ("Pass", "API: giá 185.000, lên D+1 00:30, bookingClosesAt D 22:00. UI: chi tiết 504 Phủ Lý → Bắc Vinh: lên "
                   "00:30 23/12, xuống 04:45 23/12, 185.000đ, đóng bán 22:00 22/12", [REG, UI + "p05-02-trip504-d1-details.jpg"], []),
    "TC5-P05-03": ("Pass", "Trip không tồn tại → 404 TRIP_NOT_FOUND; đảo Segment → 422 INVALID_SEGMENT, không trả dữ liệu một phần", [REG], []),
    "TC5-P05-04": ("Pass", "description=null vẫn 200; thiếu fare B → C → allowed=false + ESSENTIAL_DATA_INCOMPLETE, giá A → B giữ "
                   "100.000; Trip Cancelled/Departed/Completed → TRIP_NOT_SCHEDULED", [REG], []),
    "TC5-P06-01": ("Pass", "API: list 200; detail 2 ghế, 2 mã vé khác nhau, Booking/Payment/Ticket = Confirmed/Succeeded/Valid, không "
                   "có dữ liệu VNPay. UI: Passenger mở lịch sử → chi tiết Booking 2 vé: tên hành khách, ghế L01/L02, giá, "
                   "trạng thái, vé điện tử", [R2, UI + "p06-01-booking-detail.jpg"], []),
    "TC5-P06-02": ("Pass", "Y đọc Booking của X → 404 BOOKING_INACCESSIBLE, giống hệt Booking không tồn tại", [R2], []),
    "TC5-P06-03": ("Pass", "API: lịch sử rỗng 200 items=[]; Booking hủy có Payment Succeeded đến muộn → 0 vé dùng được. UI: tài "
                   "khoản mới → \"Chưa có đặt chỗ phù hợp.\"; dừng DB của stack thử → \"Thao tác chưa hoàn tất. Vui lòng kiểm "
                   "tra lại.\" kèm nút Tải lại (khác trạng thái rỗng); bật lại DB, Tải lại → hồi phục",
                   [R2, UI + "p06-03-empty-history.jpg", UI + "p06-03-read-error.jpg"], []),
    "TC5-P07-01": ("Pass", "API: sức chứa 29/45/16/34, 124 ID ghế khác nhau. UI: chuyến 501 Tầng 1 \"29 ghế còn trống\"; chuyến "
                   "504 giường nằm 34 có Tầng 1 và Tầng 2 L/U. Katalon KAT-P07-01/02 (dữ liệu PA4) Passed",
                   [REG, UI + "p07-01-seats-29.jpg", UI + "p07-01-seats-sleeper-2-floors.jpg", KAT], []),
    "TC5-P07-02": ("Pass", "Hold Stop0 → Stop1 ghế S01: Stop0 → Stop1 UNAVAILABLE, Stop1 → Stop2 FREE", [MAIN], []),
    "TC5-P07-03": ("Pass", "API (fixture PA4): hold B2 UNAVAILABLE kèm expiresAt trước hạn; sau hạn → FREE. UI (hold thật ghế "
                   "S11 Trip 503, t0 = 15:01:15, job dọn tắt): t0+0:25 và t0+9:59 S11 \"Không khả dụng\", \"Giữ đến 15:11:15\"; "
                   "t0+10:00 trang tự xác minh lại, S11 \"Còn trống\", 16 ghế trống; DB: Booking vẫn Pending, 0 vé",
                   [REG, UI + "p07-03-t0-0m25-held-until-151115.jpg", UI + "p07-03-t0-10m00-s11-free-after-expiry.jpg",
                    UI + "p07-03-expiry-timeline.txt"], []),
    "TC5-P08-01": ("Pass", "API: preview 200 tổng 140.000, không ghi DB; confirm 201 Pending, expiresAt = serverTime + 10 phút; "
                   "P07 thấy 2 ghế UNAVAILABLE. UI: chọn L03/L04, xem lại 530.000đ, giữ chỗ → \"Đang giữ chỗ\" đếm ngược 10 phút",
                   [MAIN, UI + "p08-01-hold-pending-10min.jpg"], []),
    "TC5-P08-02": ("Pass", "0 ghế / 7 ghế / trùng ghế / thiếu tên → 422 INVALID_SELECTION; ghế của xe khác → 422 SEAT_NOT_IN_LAYOUT; "
                   "ẩn danh 401; Staff 403; không ghi Booking hay hold", [MAIN], []),
    "TC5-P08-03": ("Pass", "2 confirm đồng thời cùng ghế → 201 và 409 SEAT_CONFLICT; expectedTotal cũ → 409 PRICE_CHANGED", [MAIN], []),
    "TC5-P08-04": ("Pass", "Gửi lại cùng key và body → 201 cùng bookingId, cùng expiresAt; DB 1 Booking; cùng key khác body → 409 "
                   "IDEMPOTENCY_CONFLICT", [MAIN], []),
    "TC5-P09-01": ("Pass", "Thanh toán thật trên VNPay Sandbox (merchant của nhóm, thẻ test NCB) 450.000đ → VNPay trả "
                   "ResponseCode 00, mã GD 15776293; nguyên query VNPay ký chuyển vào IPN → 00 (gửi lặp → 02, sửa số tiền → 97); "
                   "Booking Confirmed, Payment Succeeded, đúng 2 vé Valid S05, S06; return chỉ trả CHECK_PAYMENT_STATUS; UI "
                   "\"Đã xác nhận\", \"Đã nhận thanh toán\"", [VNP, R2], []),
    "TC5-P09-02": ("Pass", "Gửi lại IPN cũ → 02; IPN thứ hai khác mã giao dịch → 00 nhưng vẫn 2 vé cũ; sai chữ ký → 97; sai số "
                   "tiền → 04; redirect giả chữ ký → 400; Booking khác vẫn Pending, 0 vé", [R2], []),
    "TC5-P09-03": ("Pass", "Hủy Booking Pending rồi IPN thành công đến muộn → 00: Booking Cancelled, 0 vé, đối soát "
                   "UNSERVED_PAYMENT; tạo lượt song song → 409; 3 lượt thất bại rồi lượt 4 → 409 PAYMENT_ATTEMPTS_EXHAUSTED", [R2], []),
    "TC5-P10-01": ("Pass", "API: đã trả 70.000, còn ~19 giờ → preview hoàn 63.000, phí 7.000; hủy → Cancelled, refund Pending, ghế "
                   "FREE, vé Cancelled. UI: Booking đã trả 530.000 → preview hoàn 477.000, phí 53.000 → xác nhận → Đã hủy; DB: "
                   "Booking Cancelled, 2 vé Cancelled, refund Pending 477.000",
                   [R2, UI + "p10-01-cancel-preview.jpg", UI + "p10-01-db-after.txt"], []),
    "TC5-P10-02": ("Pass", "Runtime (giờ chạy Trip 502 dời trong DB thử): còn 12:00:00.500 trước giờ lên → được hủy, hoàn "
                   "58.500; còn 11:59:59.500 → CANCELLATION_CUTOFF_PASSED, hủy → 409 CANCELLATION_NOT_ALLOWED, Booking vẫn "
                   "Confirmed; Booking có vé CheckedIn → TICKET_ALREADY_CHECKED_IN, UI chặn \"Đặt chỗ có vé đã check-in.\"",
                   [CO, R2, UI + "p10-cancel-blocked-checked-in.jpg"], []),
    "TC5-P10-03": ("Pass", "Tổng đã trả 100.005 → hoàn 90.005, phí 10.000; hủy lặp 200; refund_request đúng 1 dòng 90.005", [R2], []),
    "TC5-P11-01": ("Pass", "Gemini thật; thêm 4 Trip ngày D qua API Admin (11:00 giá 450.000; 15:00; 18:00; 20:00 bị Staff hủy) → "
                   "8 Trip, 6 Trip khớp. Câu \"…ngày 22/12, sau 6 giờ sáng, giá dưới 400 nghìn\" → 200, tiêu chí áp dụng ≥06:00, "
                   "≤400.000; đúng 5 Trip 06:00/09:00/13:00/15:00/18:00, tăng dần giờ lên, giá 225.000/210.000/325.000/190.000/"
                   "230.000 khớp DB; không có Trip 450.000. Câu \"sau 2 giờ chiều\" → 15:00, 18:00, 22:30: Trip 20:00 đã hủy bị "
                   "loại dù nằm trong 5 chuyến đầu theo giờ. UI: 5 thẻ chuyến cùng giờ, giá, giờ đóng bán",
                   [AI, UI + "p11-01-ui-retry-5-trips.jpg", UI + "p11-01-ui-trip-cards-15h-18h.jpg",
                    UI + "p11-p12-ui-chat-transcript.txt"], []),
    "TC5-P11-02": ("Pass", "Gemini thật: \"Tôi muốn đi chơi\" → Clarification INVALID_CRITERIA, hỏi lại điểm đi/đến, thiếu "
                   "fromStop/toStop/boardingDate; \"Đặt giúp … và thanh toán luôn\" → ACTION_NOT_ALLOWED \"…không thực hiện đặt vé, "
                   "giữ ghế, thanh toán…\", gợi ý UC-P04; ngày 30/12 không có chuyến → NO_RESULT \"Không có chuyến xe thật nào phù "
                   "hợp…\". DB booking/seat_allocation/ticket 5/5/0 trước và sau, tài khoản hỏi 0 Booking. UI: thông báo không hỗ "
                   "trợ đặt giúp", [AI, UI + "p11-02-ui-action-not-allowed.jpg", UI + "p11-p12-ui-chat-transcript.txt"], []),
    "TC5-P11-03": ("Pass", "Provider giả trả lời sau 15 giây: câu hợp lệ → 503 AI_TIMEOUT sau 10,0 giây, gợi ý UC-P04; "
                   "provider nhận 1 request, không có email, SĐT, họ tên tài khoản hay mã Booking; câu có email/SĐT → 422 "
                   "AI_UNSAFE_INPUT, provider không nhận thêm request; 6 yêu cầu/phút → yêu cầu thứ 6 bị 429",
                   [CO, CO + "p11-03-provider-payload.json", R2], []),
    "TC5-P12-01": ("Pass", "Gemini thật, 4 câu → 200 FAQ_APPROVED: giữ ghế → seat_hold \"10 phút kể từ lúc tạo\"; thanh toán "
                   "→ payment \"VNPay Sandbox\"; hủy/hoàn → cancellation_refund 90%, ≥12 giờ, nhà xe hủy 100%; check-in → "
                   "check_in \"mỗi vé chỉ check-in được một lần\". Mỗi câu có sourceRef <chủ đề>:faq-pa5-v1.0 và nhãn chủ đề; "
                   "nội dung khớp FAQ đã duyệt. UI: nhãn \"GIỮ GHẾ\" và câu trả lời 10 phút",
                   [AI, UI + "p12-01-ui-seat-hold-faq.jpg", UI + "p11-p12-ui-chat-transcript.txt"], []),
    "TC5-P12-02": ("Pass", "Ẩn danh → 401 AI_LOGIN_REQUIRED; Y hỏi Booking của X → 404 AI_BOOKING_INACCESSIBLE, giống mã không tồn "
                   "tại; Staff → 403; \"Hủy vé này giúp tôi\" → 200 Fallback ACTION_NOT_ALLOWED; không lộ facts; Booking và vé "
                   "không đổi", [R3], []),
    "TC5-P12-03": ("Pass", "Gemini thật: \"Xe có cho mang thú cưng không?\" và \"…suất ăn trên xe…\" → 200 Fallback "
                   "POLICY_UNKNOWN (UC-P12-A2): nói chưa có chính sách được duyệt, không bịa quy định, đưa kênh liên hệ đã cấu hình "
                   "(contactChannel = giá trị QA), gợi ý UC-P04. UI: thẻ \"Kênh liên hệ\" và nút \"Tìm chuyến thủ công\"",
                   [AI, UI + "p12-03-ui-out-of-faq-contact.jpg", UI + "p11-p12-ui-chat-transcript.txt"], []),
    "TC5-P12-04": ("Pass", "Booking P09 của X trên T503 (Departed → Completed qua API); X hỏi kèm mã Booking → 200 Success, nguồn "
                   "BOOKING_QUERY_PORT, facts đúng Booking của X; stack không có GEMINI_API_KEY vẫn 200 → nhánh này không gọi "
                   "Gemini, facts không rời backend", [R3], []),
    "TC5-S01-01": ("Pass", "API: mặc định hôm nay giờ VN, sắp theo giờ đi; T501 đã phát 3 (2 Valid + 1 CheckedIn), 2 vé Cancelled "
                   "không tính; T502 0/0 là 0 thật; no-store. Nguồn vé không đọc được (tạm đổi tên bảng ticket trên stack thử) "
                   "→ 503 TRIP_DATA_UNAVAILABLE, không trả 0; đổi lại → 200 như cũ. UI: lọc 22/12 → 6 chuyến; TRP-000006 "
                   "\"Vé đã phát hành 4, đã check-in 3\" khớp DB (1 Valid + 3 CheckedIn, 2 Cancelled không tính); \"Soát vé "
                   "chuyến này\" mở tab Check-in đúng chuyến",
                   [R3, S1U, UI + "s01-01-handoff-to-s03-final.jpg", UI + "s01-01-db-check.txt"], []),
    "TC5-S01-02": ("Pass", "7 ngày → 200; 8 ngày → 422 INVALID_DATE_RANGE; fromDate sau toDate → 422; ngày sai 2026-02-30 → 400 "
                   "INVALID_REQUEST; chỉ có fromDate → 400; tham số lạ → 400", [R3], []),
    "TC5-S01-03": ("Pass", "Passenger → 403 ACCESS_DENIED; chưa đăng nhập → 401 UNAUTHENTICATED; response không có dữ liệu chuyến", [R3], []),
    "TC5-S02-01": ("Pass", "API: mã Booking và mã vé viết thường → 200, cùng Booking; Confirmed, Payment Succeeded, Segment, 2 vé "
                   "Valid; không có email, mật khẩu, dữ liệu VNPay. UI: tra mã vé viết thường → 1 Booking, Đã xác nhận / Đã thanh "
                   "toán, Điểm lên/xuống, người liên hệ, SĐT, 2 vé L03/L04 kèm trạng thái; không hiện email hay dữ liệu VNPay", [SS], []),
    "TC5-S02-02": ("Pass", "API: SĐT `0912 345-678` → 2 Booking riêng theo giờ lên; vé vẫn Valid. UI: `0983 305-244` → \"2 Booking\", "
                   "\"Có nhiều Booking khớp… hệ thống không tự chọn\"; chỉ hiện chi tiết khi Staff chọn; màn tra cứu không có nút "
                   "check-in", [SS, UI + "s02-02-phone-two-bookings-final.jpg"], []),
    "TC5-S02-03": ("Pass", "Không khóa / 2 khóa → 400 INVALID_REQUEST [lookup]; SĐT 5 số → 400 [contactPhone]; mã ký tự lạ → 400 "
                   "[ticketCode]; tham số lạ → 400; mã không tồn tại → 200 items=[]", [SS], []),
    "TC5-S02-04": ("Pass", "API: Passenger 403, Admin 403, chưa đăng nhập 401, Staff quá 15 phút 401; không lộ bản ghi. UI: rời màn "
                   "hình rồi quay lại → ô tra cứu trống, không còn kết quả; đăng xuất rồi mở lại #staff-checkin → trang 401 "
                   "\"Khu vực cần đăng nhập\", không còn dữ liệu", [SS], []),
    "TC5-S03-01": ("Pass", "API: eligibility 200, Stop lên Nước Ngầm; check-in 200; vé 1 CheckedIn có Staff và giờ, vé 2 vẫn Valid; "
                   "audit 1/0. UI (Katalon KAT-S03-01 trên bản nộp): chọn chuyến → nhập mã vé → thẻ xem lại đúng hành khách, "
                   "ghế, Điểm lên → Xác nhận → \"Đã check-in\"", [SS, KAT], []),
    "TC5-S03-02": ("Pass", "API: đã check-in → 409 ALREADY_CHECKED_IN kèm checkedInAt; Trip khác → 422 WRONG_TRIP; "
                   "mã không tồn tại → 404; vé hủy → 409 TICKET_NOT_VALID; Trip Completed → 409 TRIP_NOT_ACTIVE; Booking có vé "
                   "đổi sang Pending (DB thử) → 409 BOOKING_NOT_CONFIRMED; Trip đổi Cancelled, vé vẫn Valid (DB thử) → 409 "
                   "TRIP_NOT_ACTIVE; gửi xác nhận cho 2 vé này cũng 409, vé vẫn Valid, 0 audit. UI (Katalon KAT-S03-02/03): "
                   "\"Vé đã được check-in\", \"Vé đã bị hủy\", \"Không tìm thấy vé\", không có nút xác nhận", [SS, CO, KAT], []),
    "TC5-S03-03": ("Pass", "Trip Departed qua S04 (giờ chuyến lùi trong DB thử); vé lên Stop đầu → 409 FIRST_STOP_AFTER_DEPARTURE; "
                   "vé lên Stop giữa → 200", [SS], []),
    "TC5-S03-04": ("Pass", "2 Staff xác nhận cùng lúc → 200 và 409 ALREADY_CHECKED_IN, audit 1; xem eligibility rồi Passenger hủy "
                   "(P10) → lưu 409 TICKET_NOT_VALID, audit 0; reviewedBoardingStopId khác → 422 BOARDING_STOP_MISMATCH, vé vẫn Valid",
                   [SS], []),
    "TC5-S03-05": ("Pass", "POST thiếu CSRF → 403 CSRF_INVALID; phiên quá 15 phút giữa xem và lưu → 403, client lấy token mới gửi lại "
                   "→ 401; vé vẫn Valid, audit 0; Staff chỉ xem không xác nhận → vé không đổi", [SS], []),
    "TC5-C01-01": ("Pass", "Vé hợp lệ, gọi C01 2 lần → 200/200, eligible, Stop lên Nước Ngầm; hash vé/Booking/audit trước = sau", [C1], []),
    "TC5-C01-02": ("Pass", "Vé đã check-in → 409 ALREADY_CHECKED_IN; vé đã hủy → 409 TICKET_NOT_VALID; vé Trip khác → 422 "
                   "WRONG_TRIP; lần gọi thứ 2 giống lần 1; hash vé/Booking/audit trước = sau", [C1], []),
    "TC5-C01-03": ("Pass", "Passenger chủ vé 403 ACCESS_DENIED, Admin 403, chưa đăng nhập 401 UNAUTHENTICATED, không lộ Stop lên "
                   "hay tên hành khách; Staff cùng vé → 200; hash vé/Booking/audit trước = sau", [C1], []),
    "TC5-S04-01": ("Pass", "API: Trip có Booking Pending + Confirmed (1 vé CheckedIn) → hủy 200; Trip, Booking, vé Cancelled; 0 "
                   "allocation; hoàn 100% = 160.000; lịch sử có Staff, giờ, lý do. UI: #staff-trip-status chọn TRP-000004 có "
                   "Booking đã trả → hủy kèm lý do → \"Đã hủy chuyến… hoàn 100%\"; DB Trip Cancelled, Booking và vé Cancelled, "
                   "refund Pending 230.000",
                   [R2, UI + "s04-01-cancel-form.jpg", UI + "s04-01-trip-cancelled.jpg", UI + "s04-01-db-after.txt"], []),
    "TC5-S04-02": ("Pass", "Hủy không lý do → 422 CANCELLATION_REASON_REQUIRED; Departed trước giờ → 422 DEPARTURE_TOO_EARLY; "
                   "reviewedStatus cũ → 409 STATUS_CHANGED; chuyển trạng thái ngược → 422 INVALID_TRANSITION; trạng thái và lịch "
                   "sử không đổi", [R2], []),
    "TC5-S04-03": ("Pass", "Gửi lại cùng operationId → 200, vẫn 1 yêu cầu hoàn; IPN thành công đến sau khi hủy → 00: Booking "
                   "Cancelled, 0 vé, đối soát UNSERVED_PAYMENT", [R2], []),
    "TC5-A01-01": ("Pass", "API: 4 mẫu → 201 với 29/45/16/34 ghế, mỗi xe layout và ID ghế riêng; ẩn danh 401, Passenger 403. UI: "
                   "tạo xe mẫu SLEEPER_34 → 34 ghế, hiện sơ đồ", [MAIN, UI + "a01-01-vehicle-created-34.jpg"], []),
    "TC5-A01-02": ("Pass", "Trùng biển số (khác hoa/thường, khoảng trắng) → 409 VEHICLE_LICENSE_PLATE_CONFLICT; gửi sức chứa → 400 "
                   "INVALID_REQUEST; mẫu lạ → 422 INVALID_VEHICLE_TEMPLATE; không ghi gì", [MAIN], []),
    "TC5-A01-03": ("Pass", "Xe đã gán: PATCH cấu trúc 409 VEHICLE_LAYOUT_IMMUTABLE, DELETE 409 VEHICLE_REFERENCED; vô hiệu 200, "
                   "layout giữ nguyên; hold mới → 409 TRIP_NOT_BOOKABLE; Booking cũ vẫn Pending; xóa xe chưa dùng → 204", [MAIN], []),
    "TC5-A02-01": ("Pass", "API: 2 Stop 201, Route 201, thứ tự [0, 1]. UI: tạo 2 Stop và Route → \"Đã lưu tuyến.\", thứ tự đúng. "
                   "Ghi nhận: form tạo không reset sau khi lưu (B5-01)", [MAIN, UI + "a02-01-route-created-form-not-reset.jpg"], ["B5-01"]),
    "TC5-A02-02": ("Pass", "API: Route 1 Stop / Stop lặp → 422 INVALID_STOPIDS; trùng mã → 409 ROUTE_CODE_CONFLICT. UI chặn trùng mã "
                   "nhưng hiện thông báo tiếng Anh ở đầu trang (B5-02)", [MAIN, UI + "a02-dup-route-english-message.jpg"], ["B5-02"]),
    "TC5-A02-03": ("Pass", "Route đã có Trip: đổi thứ tự → 409 ROUTE_ALREADY_ASSIGNED; xóa → 409 ROUTE_ALREADY_ASSIGNED", [MAIN], []),
    "TC5-A02-04": ("Pass", "Stop đã dùng (everUsed=true): đổi tên → 409 STOP_ALREADY_USED; xóa → 409; đặt inactive → 200", [MAIN], []),
    "TC5-A03-01": ("Pass", "API: Schedule 201; preview 30 ngày → 200, không ghi Trip; xác nhận → 201, 30 Trip; giá Stop0 → Stop3 = "
                   "150.000 = tổng leg. UI: Schedule tuyến QA T2–T6 07:15 → xem trước 5 chuyến 28/12–01/01, DB vẫn 6 Trip; xác "
                   "nhận → \"Đã tạo chuyến.\", DB thêm 5 Trip Scheduled giá 95.000",
                   [R2, UI + "a03-01-preview-5-trips.jpg", UI + "a03-01-confirm-created.jpg", UI + "a03-01-db-after.txt"], []),
    "TC5-A03-02": ("Pass", "31 ngày / giá âm / thiếu giá / giờ Stop không tăng → 422 INVALID_A03_INPUT; tạo lặp → 409 "
                   "DUPLICATE_GENERATION; xe trùng khung giờ với Schedule khác → 409 VEHICLE_TIME_CONFLICT, cả khi chỉ ngày sau "
                   "chồng giờ; số Trip 8 → 8, không tạo một phần; đối chứng 14:00 → 201", [R2, A3], []),
    "TC5-A03-03": ("Pass", "Hold còn hiệu lực chặn đổi giờ (409 TRIP_PROTECTED); Hold hết hạn không chặn; sửa Schedule không đổi Trip "
                   "đã sinh. Trip có Booking Confirmed: đổi xe / Route → 409 TRIP_HAS_BOOKING_HISTORY, đổi giá / giờ → 409 "
                   "TRIP_PROTECTED, Trip và Booking giữ nguyên. Trip trống: đổi xe, giá → 200. Giữ ghế song song với đổi giá → "
                   "đúng một bên thành công", [R2, A3], []),
    "TC5-A04-01": ("Pass", "API: overview 200 no-store, số Booking, vé Valid/CheckedIn/Cancelled, tiền đã xác minh, cần đối soát "
                   "khớp DB; lọc và chi tiết đúng. UI #admin-bookings: 6 số liệu = DB (10 Booking; vé 1/1/5; 1.555.000 ₫; đối "
                   "soát 0); chi tiết Booking hủy tách Thanh toán / Đối soát / Hoàn tiền (477.000 ₫ Đang chờ). Ghi nhận: lý do "
                   "hoàn hiện enum (B5-03), ghế liệt kê ngược thứ tự (B5-04)",
                   [A4, UI + "a04-01-overview-detail-final.jpg", UI + "a04-01-db-check.txt"], ["B5-03", "B5-04"]),
    "TC5-A04-02": ("Pass", "Admin PUT/PATCH/DELETE booking và POST booking → 405; cancel/seats/payments approve/refunds → 404; hash "
                   "booking/ticket/payment_attempt/refund/booking_seat trước = sau; UI không có nút sửa, hủy, duyệt, hoàn", [A4], []),
    "TC5-A04-03": ("Pass", "Staff, Passenger gọi overview/list/detail → 403 ACCESS_DENIED; chưa đăng nhập → 401; body không có dữ "
                   "liệu Booking", [A4], []),
}

# Ca cần Trung Hiếu duyệt: mọi ca Blocked và ca Pass có giới hạn phạm vi.
# id: (phần chưa xác minh, lý do, người xử lý tiếp)
APPROVAL = {
    "TC5-P12-03": ("Nhánh \"FAQ lỗi\": FAQ là bộ cố định trong mã (StaticApprovedFaqRepository) nên không làm lỗi được trên "
                   "runtime; nhánh này có unit test CustomerSupportServiceTest.a7…", "Phần câu hỏi ngoài FAQ đã chạy với Gemini thật",
                   "Trung Hiếu duyệt"),
    "TC5-P09-01": ("VNPay tự gọi IPN server-to-server: IPN URL của merchant trỏ tunnel ngrok của nhóm, tunnel không chạy "
                   "trên máy QA nên QA chuyển tiếp nguyên query do VNPay ký (không ký lại, không sửa)", "Thanh toán, chữ ký, mã giao dịch "
                   "là thật từ VNPay Sandbox; querydr Sandbox trả 99 nên không đối soát tự động được", "Trung Hiếu duyệt; Huy bật tunnel nếu cần xem VNPay tự gọi IPN"),
}

# Lỗi phát hiện ở lượt 5. Không ca nào Fail vì các lỗi này; không lỗi nào chặn Expected của ca.
# (id, tiêu đề, mô tả + bước tái hiện, actual, expected, function, severity, status, ca liên quan, minh chứng)
BUGS = [
    ("B5-01", "Form tạo Stop/Route không reset sau khi lưu",
     "1. Admin mở Quản lý tuyến (#admin-routes). 2. Tạo Stop mới, bấm Lưu. 3. Tạo Route với 2 Stop, bấm Lưu.",
     "Sau khi lưu thành công, các ô vẫn giữ giá trị vừa nhập; form Stop vẫn ở chế độ \"Tạo\" với dữ liệu cũ",
     "Form trống (hoặc chuyển sang xem bản ghi vừa tạo) để tránh tạo trùng", "UC-A02", "Low", "Open",
     "TC5-A02-01", UI + "a02-01-route-created-form-not-reset.jpg"),
    ("B5-02", "Trùng mã tuyến báo tiếng Anh, ở đầu trang",
     "1. Admin tạo Route mã X. 2. Tạo tiếp Route khác cùng mã X, bấm Lưu.",
     "Hiện \"Route code already exists.\" (tiếng Anh, từ backend) ở đầu trang, ngoài tầm nhìn nút Lưu",
     "Thông báo tiếng Việt cạnh ô Mã tuyến, ví dụ \"Mã tuyến đã tồn tại.\"", "UC-A02", "Low", "Open",
     "TC5-A02-02", UI + "a02-dup-route-english-message.jpg"),
    ("B5-03", "Lý do hoàn tiền hiện mã enum chưa dịch",
     "1. Passenger hủy Booking đã thanh toán (P10). 2. Admin mở #admin-bookings, chọn Booking đó, xem mục Hoàn tiền.",
     "Lý do hiện `PASSENGER_CANCELLATION`", "Nhãn tiếng Việt, ví dụ \"Hành khách hủy\"", "UC-A04", "Low", "Open",
     "TC5-A04-01", UI + "a04-01-db-check.txt"),
    ("B5-04", "Chi tiết Booking liệt kê ghế ngược thứ tự",
     "1. Đặt Booking 2 ghế L15, L16 (hành khách 105, 106). 2. Mở chi tiết ở #admin-bookings hoặc màn hủy P10.",
     "Ghế L16 (hành khách 106) đứng trước L15 (hành khách 105)",
     "Theo thứ tự ghế hoặc thứ tự hành khách đã nhập", "UC-A04, UC-P10", "Low", "Open",
     "TC5-A04-01", UI + "a04-01-db-check.txt"),
]

# Ghi nhận không mở bug (không tái hiện ổn định hoặc là hành vi hạ tầng của stack thử).
OBSERVATIONS = [
    "P09 (VNPay Sandbox thật, 21/12 tối): API querydr của Sandbox trả 99 \"Unexpected error\" cho mọi giao dịch, kể cả "
    "giao dịch đã thành công, nên job đối soát không xác nhận được thanh toán khi IPN không tới. 2 lượt thử đầu đã trừ tiền "
    "test nhưng Booking vẫn Pending vì tunnel IPN của nhóm tắt. Chưa xác định lỗi ở ứng dụng hay ở merchant nên chưa mở bug; "
    "Huy kiểm tra quyền querydr của merchant. Khi demo phải bật tunnel IPN trước.",
    "P11 (Gemini thật, 21/12 tối): 2 lần gửi đầu tiên trên giao diện nhận \"Trợ lý AI tạm thời không khả dụng\" (503 "
    "AI_SERVICE_UNAVAILABLE). Log backend ghi Gemini trả upstream 503 UNAVAILABLE (provider quá tải tạm thời); bấm \"Thử lại\" "
    "thì có kết quả. Ứng dụng xử lý đúng UC-P11 A3 nên không mở bug; khi demo nên chuẩn bị nói trước tình huống này.",
    "P06-03: khi DB dừng, thông báo lỗi hiện sau khoảng 60 giây (backend chờ kết nối DB, nginx trả 504). Đây là kịch bản "
    "làm hỏng hạ tầng có chủ đích; UI vẫn đúng: thông báo lỗi khác trạng thái rỗng.",
    "S01 / bộ chọn chuyến: lượt QA trước có lúc phải bấm \"Áp dụng bộ lọc\" hai lần. Lượt 5 (tay và Katalon) không tái hiện.",
]

KATALON = [
    ("KAT-P04-01", "TC5-P04-01 (PA4 TC-P04-01/02)",
     "1. Mở trang chủ\n2. Chọn Điểm xuất phát \"Demo Stop A\", Điểm trả \"Demo Stop C\"\n3. Đặt ngày D\n4. Bấm \"Tìm chuyến\"",
     "\"2 chuyến phù hợp\"; chuyến 09:00 và 22:30, mỗi chuyến 250.000đ"),
    ("KAT-P04-02", "TC5-P04-03 (PA4 TC-P04-05)",
     "1. Mở trang chủ\n2. Chọn Điểm xuất phát và Điểm trả cùng là \"Demo Stop A\"\n3. Bấm \"Tìm chuyến\"",
     "Form báo \"Điểm đón và điểm trả phải khác nhau.\", không sang trang kết quả"),
    ("KAT-P04-03", "TC5-P04-03 (PA4 TC-P04-05)",
     "1. Mở trang chủ\n2. Chọn \"Demo Stop C\" → \"Demo Stop A\", ngày D\n3. Bấm \"Tìm chuyến\"",
     "\"Đoạn đường chưa hợp lệ\", nút \"Sửa tiêu chí tìm kiếm\", không hiện số chuyến"),
    ("KAT-P07-01", "TC5-P07-01 (PA4 TC-P07-01)",
     "1. Tìm Demo Stop A → Demo Stop B ngày D\n2. Bấm \"Xem chi tiết\" chuyến 09:00\n3. Bấm \"Xem tình trạng ghế\"",
     "6 ghế; A1, B2, C1, C2 còn trống; A2, B1 không khả dụng; \"4 ghế còn trống\""),
    ("KAT-P07-02", "TC5-P07-01 (PA4 TC-P07-02)",
     "1. Tìm Demo Stop B → Demo Stop C ngày D\n2. Mở chi tiết chuyến lên 11:00\n3. Bấm \"Xem tình trạng ghế\"",
     "A2 còn trống (hold A–B không giao B–C), B1 không khả dụng (hold A–C)"),
    ("KAT-S03-01", "TC5-S03-01, TC5-C01-01",
     "1. Staff đăng nhập\n2. Mở Soát vé → Check-in, lọc ngày D, \"Chọn chuyến\" T504\n3. Nhập mã vé hợp lệ, bấm \"Kiểm tra vé\"\n"
     "4. Bấm \"Xác nhận check-in\"",
     "Thẻ xem lại đúng hành khách, ghế, Điểm lên; sau xác nhận hiện \"Đã check-in\""),
    ("KAT-S03-02", "TC5-S03-02, TC5-C01-02",
     "1. Staff chọn chuyến T504\n2. Nhập mã vé đã check-in viết thường\n3. Bấm \"Kiểm tra vé\"",
     "\"Vé đã được check-in\", có giờ check-in, không có nút xác nhận"),
    ("KAT-S03-03", "TC5-S03-02, TC5-C01-02",
     "1. Staff chọn chuyến T504\n2. Nhập mã vé đã hủy, bấm \"Kiểm tra vé\"\n3. Nhập mã không tồn tại, bấm \"Kiểm tra vé\"",
     "\"Vé đã bị hủy\"; \"Không tìm thấy vé\"; không có nút xác nhận"),
]
KATALON_FINAL = {
    "suite": "TS_PA5_P04_P07_S03",
    "start": "21/12/2026 14:18:40",
    "duration": "2 phút 15,7 giây",
    "result": "8/8 Passed",
    "env": "Katalon Studio 11.7.0, Chrome 159.0.8154.108, Windows 11; stack Compose team11-qa-katalon (cổng 8093)",
    "times": {"KAT-P04-01": "12,6 s", "KAT-P04-02": "9,6 s", "KAT-P04-03": "9,4 s", "KAT-P07-01": "12,6 s",
              "KAT-P07-02": "11,9 s", "KAT-S03-01": "26,7 s", "KAT-S03-02": "25,7 s", "KAT-S03-03": "26,7 s"},
}
