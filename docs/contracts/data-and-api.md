# Contract dữ liệu, API và nghiệp vụ

Nguồn: bộ guardrails/handoff và tài liệu gốc trong `docs/references.md`. PA4 đã có luồng đọc P04/P05/P07. Các quy tắc Booking/Payment dưới đây mô tả thiết kế cho cả các UC triển khai sau PA4.

## Baseline từ SAD/UC
- ID nghiệp vụ UUID; khóa JSON camelCase.
- Thời điểm lưu UTC; hiển thị/lọc theo Asia/Ho_Chi_Minh. Ngày tìm chuyến theo Stop lên.
- Tiền VND là số nguyên; không dùng float để tính tiền. Phí/giá cuối cùng do backend quyết định.
- Cookie session HttpOnly, Secure khi HTTPS, SameSite=Lax; CSRF cho request thay đổi dữ liệu. Không tự đổi sang JWT/localStorage.
- Session Passenger hết hạn sau 30 phút không hoạt động; Staff/Admin 15 phút.
- Kiểm tra role và ownership ở backend cho từng thao tác; không tin accountId/role client tự khai.
- Booking 1 Trip, 1 Segment, 1–6 ghế khác nhau; mỗi ghế có tên hành khách.
- Hold 10 phút bắt đầu khi tạo thành công; reload/retry không kéo dài. Không có hai phân bổ hiệu lực trùng ghế trên Segment giao nhau.
- Vehicle inactive chặn gán/chuyển Trip vào xe đó. Deactivation không tự hủy Trip, Booking hoặc vé đã có, không release hay gia hạn Hold, và giữ nguyên `expiresAt` của Hold. Với Booking đã tạo, Vehicle deactivation một mình không chặn thanh toán P09: chỉ tiếp tục khi Hold còn hiệu lực, Trip chưa `Cancelled` và mọi điều kiện P09 khác đều đạt; P09 kiểm tra Booking/Hold hiện có theo điều kiện thanh toán, không dùng riêng cổng mở bán P07 để từ chối. Huy chịu trách nhiệm triển khai và kiểm thử quy tắc P09 này; chưa nghiệm thu P09.
- Tạo Booking và holds nguyên tử. Không tạo phân bổ thành công một phần.
- Từ chối đặt mới trong 30 phút trước giờ khởi hành tại Stop đầu tuyến; không dùng giờ lên ở Stop đã chọn để thay cutoff này. Đối chiếu UC gốc cho quy ước tại đúng mốc thời gian.
- Payment tối đa 3 attempts, tối đa 1 Pending; thông báo lặp không phát hành vé lặp. PA4 mock phải ghi rõ mô phỏng, không nhận tiền thật.
- Redirect từ client không là bằng chứng thanh toán; kết quả thanh toán phải được backend xác minh qua gateway theo chế độ mock/sandbox tương ứng.
- Hủy cả Booking; Confirmed yêu cầu còn ít nhất 12 giờ trước giờ lên tại Stop đã chọn và chưa check-in. Hoàn 90% tổng tiền, half-up một lần; xử lý hoàn tiền nằm ngoài app theo UC.
- Hủy chuyến bởi nhà xe là UC riêng, hoàn 100%; không áp dụng quy tắc hủy Booking 90% cho trường hợp này.
- Đối chiếu UC gốc cho mọi cutoff/trạng thái/nhánh lỗi; danh sách này không thay thế đặc tả.

## API mới: thống nhất trước khi hai phía code
Người giao việc đã chốt UC-P04/P05/P07 và cấu trúc bốn GET công khai ngày 12/11/2026. Ngày 14/11 leader duyệt toàn bộ [C1](../../pa/PA4/C1_DECISIONS.md) để giao việc. Dùng [OpenAPI 0.1](openapi.yaml), [quyết định API](pa4-api-decisions.md) và [TripQueryPort](trip-query-port.md) làm contract triển khai, không tự đổi DTO giữa các nhánh. Bốn GET đã được tích hợp trong bản demo PA4. Xem [báo cáo Q3](../test/pa4-test-report.md) để biết ca kiểm thử, phiên bản và kết quả.

Mỗi endpoint phải có: UC/BR nguồn, method/path, role/ownership, request và validation, response ví dụ, status/lỗi, side effect, tính lặp an toàn/concurrency khi cần. Quy định rõ missing/null, enum, paging, thời gian và tiền.

JSON lỗi chung cho API public trong bản OpenAPI 0.1:
`{"code":"INVALID_SEGMENT","message":"Điểm lên phải đứng trước điểm xuống","fieldErrors":[{"field":"toStopId","message":"Chọn điểm xuống hợp lệ"}]}`
Message phục vụ hiển thị; FE xử lý theo code/status. Chưa bắt buộc traceId vì chưa có tracing; không đổi error body security trong task này. Không trả stack trace, SQL hoặc secret.

Trong OpenAPI public: 400 cấu trúc/format; 422 nghiệp vụ; 404 Trip không tồn tại; 409 P07 không thể tiếp tục; 503 không xác minh được dữ liệu; 500 lỗi nội bộ. Ba UC public không yêu cầu login; 401/403 tiếp tục áp dụng cho route bảo vệ. API ghi Booking/Payment tương lai phải có contract riêng, không dùng danh sách lỗi public này thay thế.

## Thay đổi contract
PR ghi rõ contract cũ/mới, bên bị ảnh hưởng, migration và cập nhật FE/BE/test tương ứng. Maintainer và người phụ trách phần phụ thuộc review trước merge. Không tự đổi tên trường, enum hoặc port trong PR chức năng mà không báo.
