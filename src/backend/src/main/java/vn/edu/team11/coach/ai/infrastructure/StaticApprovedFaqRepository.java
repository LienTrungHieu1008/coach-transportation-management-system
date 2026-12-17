package vn.edu.team11.coach.ai.infrastructure;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import vn.edu.team11.coach.ai.application.FaqRepository;
import vn.edu.team11.coach.ai.domain.FaqApprovalStatus;
import vn.edu.team11.coach.ai.domain.FaqEntry;
import vn.edu.team11.coach.ai.domain.SupportTopic;

/**
 * Versioned FAQ bundle prepared outside runtime editing screens (BR-P12-02, BR-P12-03).
 * Only exposes entries with approvalStatus == APPROVED.
 *
 * <p>Review note: the default PA5 demo bundle ({@code faq-pa5-v1.0}) is a candidate awaiting
 * project leader (Trung Hiếu) approval in PR before being treated as officially approved policy.
 */
public final class StaticApprovedFaqRepository implements FaqRepository {
    public static final String DEFAULT_BUNDLE_VERSION = "faq-pa5-v1.0";

    private final String bundleVersion;
    private final Map<SupportTopic, FaqEntry> entries;

    public StaticApprovedFaqRepository() {
        this(DEFAULT_BUNDLE_VERSION, defaultCandidateEntries(DEFAULT_BUNDLE_VERSION));
    }

    public StaticApprovedFaqRepository(String bundleVersion, List<FaqEntry> entries) {
        if (bundleVersion == null || bundleVersion.isBlank()) {
            throw new IllegalArgumentException("bundleVersion must not be blank");
        }
        Objects.requireNonNull(entries, "entries must not be null");
        this.bundleVersion = bundleVersion.trim();
        Map<SupportTopic, FaqEntry> map = new EnumMap<>(SupportTopic.class);
        for (FaqEntry entry : entries) {
            if (entry != null && entry.isApproved()) {
                map.put(entry.topic(), entry);
            }
        }
        this.entries = Map.copyOf(map);
    }

    @Override
    public String approvedBundleVersion() {
        return bundleVersion;
    }

    @Override
    public Optional<FaqEntry> findApproved(SupportTopic topic) {
        if (topic == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries.get(topic)).filter(FaqEntry::isApproved);
    }

    @Override
    public List<FaqEntry> findAllApproved() {
        return List.copyOf(entries.values());
    }

    /**
     * Candidate FAQ bundle awaiting project leader (Trung Hiếu) approval.
     * Marked DRAFT so runtime refuses to serve unapproved policy content (BR-P12-02).
     */
    public static List<FaqEntry> defaultCandidateEntries(String version) {
        return entriesWithStatus(version, FaqApprovalStatus.DRAFT);
    }

    /**
     * Same 5-topic FAQ bundle with APPROVED status (for tests and once leader approval is granted).
     */
    public static List<FaqEntry> defaultApprovedEntries(String version) {
        return entriesWithStatus(version, FaqApprovalStatus.APPROVED);
    }

    private static List<FaqEntry> entriesWithStatus(String version, FaqApprovalStatus status) {
        return List.of(
                new FaqEntry(
                        SupportTopic.BOOKING,
                        "Chính sách đặt vé",
                        """
                        - Mỗi đặt chỗ (Booking) áp dụng cho 1 chuyến xe (Trip), 1 chặng hợp lệ (từ điểm đón đến điểm trả theo thứ tự tuyến) và chọn từ 1 đến 6 ghế khác nhau; mỗi ghế cần khai báo tên hành khách.
                        - Hệ thống đóng nhận đặt chỗ mới trong vòng 30 phút trước giờ khởi hành dự kiến tại điểm dừng đầu tuyến (không tính theo giờ lên tại điểm dừng trung gian).
                        - Giá vé tính theo đơn vị đồng Việt Nam (VND) và được máy chủ kiểm tra, xác minh lại tại bước xác nhận giữ ghế.
                        - Việc xem chuyến, chi tiết và sơ đồ ghế là công khai; bước xem lại và xác nhận giữ ghế (UC-P08) yêu cầu đăng nhập tài khoản Hành khách.
                        - Trợ lý AI chỉ giải đáp thông tin, không thực hiện đặt vé hay cam kết số ghế còn trống.
                        """,
                        version,
                        "UC-P04, UC-P07, UC-P08, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.SEAT_HOLD,
                        "Chính sách giữ ghế tạm thời",
                        """
                        - Khi hành khách xác nhận tạo đặt chỗ thành công (trạng thái Pending), hệ thống tạo giữ ghế (Seat Hold) nguyên tử cho toàn bộ ghế đã chọn với thời hạn 10 phút kể từ lúc tạo.
                        - Việc tải lại trang hoặc thử thanh toán lại không kéo dài thời hạn giữ ghế 10 phút.
                        - Nếu hết 10 phút mà đặt chỗ chưa được xác nhận thanh toán hợp lệ, đặt chỗ chuyển sang trạng thái Expired và các ghế giữ tạm được tự động giải phóng.
                        - Nếu một ghế đã bị xung đột hoặc giá vé thay đổi tại lúc xác nhận, hệ thống từ chối tạo giữ ghế để hành khách xem lại giá hoặc chọn ghế khác trên sơ đồ.
                        """,
                        version,
                        "UC-P08, BR-P08-03..05, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.PAYMENT,
                        "Chính sách thanh toán và phát hành vé",
                        """
                        - Thanh toán trực tuyến sử dụng cổng VNPay Sandbox và kết quả thanh toán do máy chủ xác minh trực tiếp; trang chuyển hướng trình duyệt chỉ hiển thị trạng thái, không phải bằng chứng thanh toán.
                        - Mỗi đặt chỗ được tối đa 3 lần thử thanh toán và chỉ có 1 lượt đang chờ xử lý tại một thời điểm. Chỉ được bắt đầu thanh toán khi chuyến còn ở trạng thái Scheduled (đã lên lịch) và giữ ghế còn hiệu lực. Nếu đã qua giờ đóng nhận đặt chỗ mới, khách vẫn có thể thanh toán cho lượt giữ ghế hợp lệ từ trước.
                        - Máy chủ chỉ xác nhận đặt chỗ (Confirmed) và phát đúng 1 vé cho mỗi ghế khi xác minh lần thanh toán hợp lệ đầu tiên, chuyến vẫn ở trạng thái Scheduled, đặt chỗ còn Pending và giữ ghế còn hiệu lực. Thông báo lặp không phát thêm vé.
                        - Nếu máy chủ xác minh tiền đã về sau khi chuyến khởi hành, hoàn thành hoặc bị hủy, hệ thống ghi nhận khoản tiền để đối soát và không phát vé. Tiền đến sau khi đơn bị hủy hoặc hết hạn, hay khoản trả dư, cũng được đưa vào đối soát và ghi nhận hoàn tiền theo quy định. Hệ thống không khôi phục giữ ghế đã mất.
                        """,
                        version,
                        "UC-P09, BR-P09-01..06, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.CANCELLATION_REFUND,
                        "Chính sách hủy đặt chỗ và hoàn tiền",
                        """
                        - Hủy đặt chỗ (UC-P10) áp dụng cho toàn bộ đặt chỗ, không hủy riêng lẻ từng ghế.
                        - Đặt chỗ ở trạng thái Pending có thể hủy trước khi xác nhận và không phát sinh hoàn tiền do chưa thanh toán.
                        - Đặt chỗ đã xác nhận (Confirmed) chỉ được phép hủy khi còn ít nhất 12 giờ trước giờ lên xe dự kiến tại điểm đón đã chọn và chưa có vé nào đã check-in. Mức hoàn tiền là 90% tổng giá vé đã thanh toán, làm tròn half-up một lần đến đơn vị VND.
                        - Nếu nhà xe hủy chuyến (UC-S04), toàn bộ đặt chỗ bị ảnh hưởng sẽ bị hủy và ghi nhận yêu cầu hoàn 100% cho các đặt chỗ đã thanh toán (có đối soát để không hoàn trùng). Nếu hành khách đã tự hủy đặt chỗ trước đó theo mức hoàn 90%, việc nhà xe hủy chuyến sau đó không phát sinh hoàn thêm 10%.
                        - Hành khách có thể theo dõi trạng thái yêu cầu hoàn tiền và đối soát trong mục Đặt chỗ của tôi (UC-P06). Yêu cầu hoàn tiền được ghi nhận chưa đồng nghĩa với việc tiền đã được chi trả.
                        """,
                        version,
                        "UC-P10, UC-S04, BR-P10-01..04, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.CHECK_IN,
                        "Chính sách lên xe và check-in",
                        """
                        - Sau khi thanh toán thành công và vé được phát hành, hành khách đăng nhập để xem mã đặt chỗ và mã từng vé trong mục Đặt chỗ của tôi (UC-P06).
                        - Khi lên xe, nhân viên nhà xe thực hiện kiểm tra và check-in (UC-S03/C01) đối với vé hợp lệ, thuộc đặt chỗ đã xác nhận (Confirmed), đúng chuyến xe và đủ điều kiện lên xe tại điểm đón.
                        - Mỗi vé chỉ được check-in một lần; vé đã bị hủy hoặc đặt chỗ chưa xác nhận thanh toán sẽ không được chấp nhận check-in.
                        """,
                        version,
                        "UC-P06, UC-S02, UC-S03, UC-C01, C1-PA5",
                        status));
    }
}
