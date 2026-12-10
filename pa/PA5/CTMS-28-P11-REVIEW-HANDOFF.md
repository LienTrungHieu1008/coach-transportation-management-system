# CTMS-28 — Diễn giải ý tưởng, cách triển khai & đề nghị review (`UC-P11`: Gợi ý chuyến bằng AI)

- **Nhánh code:** `CTMS-28-p11-trip-suggestion` (commit `843a0d2`)
- **Phạm vi:** Use Case `UC-P11` — Gợi ý chuyến xe bằng ngôn ngữ tự nhiên (phối hợp phần kết nối Gemini của `PA5-AI-ACCESS`, dữ liệu chuyến từ `CTMS-26` và luồng xem chi tiết `UC-P04` / `UC-P05`)
- **Reviewer đề xuất:** **Minh Phương** (nghiệp vụ chuyến & `TripQueryPort`) và **Liên Trung Hiếu** (bảo mật, quyền truy cập, giới hạn & xử lý lỗi)
- **Tài liệu kiểm thử kèm theo:** [Báo cáo kiểm thử CTMS-28](../../docs/test/ctms-28-p11-trip-suggestion-qa.md)

---

## 1. Ý tưởng cốt lõi

Mục tiêu của tính năng này là cho phép hành khách nhập nhu cầu đi lại bằng **tiếng Việt tự nhiên** (ví dụ: *"Tìm xe giường nằm từ Bến xe Miền Đông đi Đà Lạt ngày mai buổi sáng dưới 350k"*), nhưng kết quả trả về **tuyệt đối phải là chuyến xe có thật, đang mở bán và đúng giá trong hệ thống**, không bao giờ để AI tự bịa chuyến hay tự tính giá.

Để làm được điều đó, luồng xử lý được chia thành **2 vai trò tách biệt rõ ràng**:

1. **AI chỉ đóng vai trò "người phiên dịch" câu nói thành tiêu chí tìm kiếm:**
   - Giao diện web không bao giờ gọi trực tiếp Gemini. Mọi yêu cầu đi qua backend để bảo vệ API key và kiểm soát nội dung.
   - Backend chỉ gửi cho Gemini danh mục điểm đón/trả và loại xe công khai đang hoạt động, kèm câu mô tả đã được làm sạch. Gemini chỉ trả về bản nháp gồm: điểm đón, điểm trả, ngày đi, khung giờ, ngân sách tối đa và loại xe.
2. **Backend tự xác minh lại toàn bộ tiêu chí và lấy dữ liệu thật:**
   - Bản nháp từ AI được kiểm tra lại hoàn toàn bằng logic nghiệp vụ trong hệ thống: đối chiếu đúng điểm dừng đang phục vụ (hỗ trợ khớp không dấu), kiểm tra ngày đi theo giờ Việt Nam, khung giờ hợp lệ, ngân sách không âm và loại xe được hỗ trợ.
   - Sau khi tiêu chí hợp lệ, backend gọi sang module Chuyến đi (qua cổng đọc công khai `TripQueryPort`) để lấy tối đa **5 chuyến thật** còn mở bán trước giờ đóng bán 30 phút, sắp xếp theo giờ lên xe tăng dần.
   - Trợ lý AI **không** giữ ghế, **không** đặt vé hộ và **không** khẳng định còn bao nhiêu ghế trống — người dùng bấm vào chuyến gợi ý sẽ chuyển thẳng sang màn hình chi tiết chuyến (`UC-P05`) và sơ đồ ghế (`UC-P07`) có sẵn.

---

## 2. Cách xử lý các tình huống đặc biệt và lỗi

Để bám sát đặc tả `UC-P11` và tránh trải nghiệm gây hiểu nhầm cho hành khách, hệ thống xử lý rõ từng trường hợp:

- **Câu hỏi thiếu thông tin hoặc chưa rõ ý:** Nếu người dùng chỉ nói chung chung (ví dụ thiếu điểm đến hoặc ngày đi), hoặc AI đánh dấu yêu cầu chưa rõ ràng, hệ thống **không tự đoán**. Thay vào đó, màn hình hiển thị lại những thông tin đã hiểu được và mời hành khách bổ sung phần còn thiếu.
- **Yêu cầu ngoài phạm vi hoặc sai ngôn ngữ:** Nếu người dùng viết bằng ngôn ngữ khác tiếng Việt, nhờ AI đặt vé/thanh toán/hủy vé/xem đơn của người khác, hoặc yêu cầu tiêu chí không hỗ trợ (ví dụ chọn ghế cạnh cửa sổ), hệ thống giải thích giới hạn của trợ lý và hướng dẫn sang chức năng phù hợp.
- **Bảo vệ thông tin cá nhân & an toàn đầu vào:** Trước khi gọi AI, hệ thống chặn ngay các nội dung chứa email, số điện thoại, ký tự bất thường, độ dài quá 500 ký tự hoặc câu lệnh đánh lừa hệ thống. Những nội dung này bị từ chối tại chỗ và không gửi ra ngoài.
- **Không để mất bộ lọc giá khi AI trả sai định dạng:** Nếu AI diễn giải phần ngân sách tối đa thành chữ hoặc định dạng không hợp lệ, hệ thống từ chối bản nháp đó như một lỗi phản hồi thay vì âm thầm bỏ qua giới hạn giá rồi trả về chuyến đắt hơn mong muốn.
- **Giới hạn lượt dùng & thời gian chờ:** Hệ thống áp dụng hạn mức dùng chung (tối đa **5 lượt/phút** cho mỗi người dùng hoặc phiên khách, và **200 lượt/ngày** theo giờ Việt Nam) mà không lưu nội dung hội thoại vào cơ sở dữ liệu. Toàn bộ yêu cầu chỉ được xử lý trong tối đa **10 giây**.
- **Phương án dự phòng khi có sự cố (Fallback):** Khi vượt hạn mức, quá 10 giây, Gemini không phản hồi, hoặc dữ liệu chuyến bị thiếu thông tin thiết yếu (giá chặng, điểm dừng), hệ thống tuyệt đối không hiển thị chuyến giả. Giao diện sẽ thông báo rõ nguyên nhân bằng tiếng Việt (kèm thời gian chờ nếu chạm hạn mức) và cung cấp nút mở ngay trang **Tìm chuyến thủ công (`UC-P04`)**.

---

## 3. Hành trình người dùng trên giao diện

1. Trên thanh điều hướng chính, người dùng (kể cả chưa đăng nhập) có thể bấm vào mục **Trợ lý AI**.
2. Tại đây, người dùng nhập câu mô tả hành trình bằng tiếng Việt hoặc chọn nhanh một câu mẫu gợi ý rồi bấm **Gợi ý chuyến**.
3. Tùy vào kết quả kiểm tra từ backend, giao diện hiển thị 1 trong 3 trạng thái rõ ràng:
   - **Có chuyến phù hợp:** Hiển thị tóm tắt các tiêu chí hệ thống đã áp dụng cùng danh sách tối đa 5 chuyến thật (tên tuyến, loại xe, giờ đón/trả theo giờ Việt Nam, giá chặng xác minh). Bấm **Xem chi tiết** trên bất kỳ chuyến nào sẽ chuyển thẳng sang luồng xem chi tiết và chọn ghế hiện có.
   - **Không có chuyến / Cần làm rõ:** Thông báo trung thực là không tìm thấy chuyến khớp tiêu chí (hoặc liệt kê phần còn thiếu để người dùng sửa lại), kèm nút chuyển sang tìm chuyến thủ công.
   - **Tạm gián đoạn / Chạm hạn mức:** Hiển thị thông báo thân thiện, hướng dẫn thử lại sau (nếu phù hợp) và nút chuyển sang tìm chuyến thủ công `UC-P04`.

---

## 4. Nhờ các bạn review lại giúp mình các điểm sau

### Nhờ Minh Phương kiểm tra phần Chuyến đi & luồng P04/P05
- Việc kết nối lấy danh mục điểm dừng/loại xe và tìm tối đa 5 chuyến mở bán đã đi hoàn toàn qua cổng đọc công khai của module Chuyến đi chưa, có đảm bảo không đụng vào dữ liệu nội bộ không.
- Các tình huống lỗi dữ liệu chuyến (chuyến thiếu giá, điểm dừng không hoạt động, hoặc không có chuyến khớp) đã được xử lý đúng tinh thần `UC-P11` và `CTMS-26` chưa.
- Luồng chuyển từ thẻ chuyến gợi ý trên màn hình Trợ lý AI sang màn hình Chi tiết chuyến (`UC-P05`) và Sơ đồ ghế (`UC-P07`) có giữ đúng thông tin chặng và giá không.

### Nhờ Liên Trung Hiếu kiểm tra phần Bảo mật, Hạn mức & Fallback
- Endpoint mới dành cho gợi ý chuyến AI đã được cấu hình cho phép khách truy cập công khai nhưng vẫn bắt buộc kiểm tra CSRF token đúng chuẩn của repo chưa.
- Cách tính hạn mức 5 lượt/phút (theo tài khoản đã đăng nhập hoặc theo phiên khách nếu chưa đăng nhập) và 200 lượt/ngày đã hợp lý và tách biệt metadata khỏi dữ liệu hội thoại chưa.
- Dữ liệu gửi sang Gemini đã loại bỏ hoàn toàn thông tin định danh cá nhân chưa, và định dạng JSON trả về khi lỗi/fallback (HTTP 429, 503) đã khớp với tài liệu thiết kế `pa5-ai-access.md` chưa.

---

## 5. Tình trạng kiểm thử hiện tại

- **Backend (chạy trong Docker với Java 21 và PostgreSQL 16):** Toàn bộ 18 unit test và 5 integration test của luồng gợi ý chuyến AI đều đã chạy đạt (**PASS**), bao gồm các ca: gợi ý chuyến thật mở được chi tiết P05, thiếu tiêu chí / ý định chưa rõ, Gemini quá hạn 10 giây, chạm hạn mức 5 lượt/phút, dữ liệu chuyến thiếu giá và AI trả sai định dạng ngân sách.
- **Frontend:** Đã chạy kiểm tra lint, kiểm tra kiểu TypeScript, 88 unit/UI test (trong đó có 4 test cho màn hình Trợ lý AI) và build sản phẩm — tất cả đều đạt (**PASS**).
- Chi tiết từng ca kiểm thử, dữ liệu đầu vào, bước chạy và kết quả thực tế được ghi đầy đủ trong [Báo cáo kiểm thử CTMS-28](../../docs/test/ctms-28-p11-trip-suggestion-qa.md).
