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
        this(DEFAULT_BUNDLE_VERSION, defaultApprovedEntries(DEFAULT_BUNDLE_VERSION));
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
                        - Mỗi lần đặt chỗ áp dụng cho 1 chuyến xe, 1 chặng hợp lệ (từ điểm đón đến điểm trả theo thứ tự tuyến) và tối đa từ 1 đến 6 ghế khác nhau; mỗi ghế cần điền tên hành khách.
                        - Hệ thống ngừng nhận đặt chỗ mới trước giờ xe khởi hành dự kiến tại bến đầu tuyến 30 phút (không tính theo giờ đón tại điểm dừng trung gian).
                        - Giá vé tính bằng đồng Việt Nam (VND) và luôn được hệ thống xác minh lại tại bước xác nhận giữ ghế.
                        - Bạn có thể xem chuyến, chi tiết và sơ đồ ghế công khai; đến bước xem lại và xác nhận giữ ghế cần đăng nhập tài khoản Hành khách.
                        """,
                        version,
                        "UC-P04, UC-P07, UC-P08, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.SEAT_HOLD,
                        "Chính sách giữ ghế tạm thời",
                        """
                        - Sau khi bạn xác nhận tạo đặt chỗ thành công (đang chờ thanh toán), hệ thống giữ toàn bộ các ghế bạn chọn trong vòng 10 phút kể từ lúc tạo.
                        - Tải lại trang hoặc mở lại thanh toán sẽ không kéo dài thêm thời hạn giữ ghế 10 phút này.
                        - Nếu quá 10 phút mà đặt chỗ chưa được xác nhận thanh toán hợp lệ, đơn sẽ hết hạn và các ghế đang giữ được mở lại tự động.
                        - Nếu có ghế vừa bị trùng hoặc giá vé thay đổi ngay lúc xác nhận, hệ thống sẽ báo để bạn xem lại giá hoặc chọn ghế khác trên sơ đồ.
                        """,
                        version,
                        "UC-P08, BR-P08-03..05, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.PAYMENT,
                        "Chính sách thanh toán và phát hành vé",
                        """
                        - Bạn thanh toán trực tuyến qua cổng VNPay Sandbox; kết quả thanh toán do máy chủ xác minh trực tiếp (màn hình quay về trình duyệt chỉ để xem trạng thái, không phải bằng chứng thanh toán).
                        - Mỗi đặt chỗ có tối đa 3 lần thử thanh toán và mỗi thời điểm chỉ có 1 lượt đang chờ xử lý. Bạn chỉ có thể bắt đầu thanh toán khi chuyến còn ở trạng thái Scheduled (đã lên lịch) và lượt giữ ghế còn hiệu lực. Nếu đã qua mốc đóng bán mới, bạn vẫn thanh toán được cho lượt giữ ghế hợp lệ đã tạo trước đó.
                        - Hệ thống chỉ xác nhận đặt chỗ và phát đúng 1 vé cho mỗi ghế ở lần thanh toán hợp lệ đầu tiên khi chuyến còn Scheduled, đơn còn đang chờ thanh toán và lượt giữ ghế còn hiệu lực. Thông báo lặp sẽ không phát thêm vé.
                        - Nếu tiền về sau khi chuyến đã khởi hành, hoàn thành, bị hủy hoặc đơn đã hủy/hết hạn (hoặc có khoản trả dư), hệ thống ghi nhận vào đối soát và hoàn tiền theo quy định, không phát vé và không khôi phục lượt giữ ghế đã mất.
                        """,
                        version,
                        "UC-P09, BR-P09-01..06, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.CANCELLATION_REFUND,
                        "Chính sách hủy đặt chỗ và hoàn tiền",
                        """
                        - Hủy đặt chỗ áp dụng cho toàn bộ đơn, không hỗ trợ hủy lẻ từng ghế.
                        - Đơn đang chờ thanh toán có thể hủy trước khi xác nhận và không phát sinh hoàn tiền do chưa thanh toán.
                        - Đơn đã thanh toán và xác nhận chỉ được tự hủy khi còn ít nhất 12 giờ trước giờ lên xe dự kiến tại điểm đón bạn đã chọn và chưa có vé nào check-in. Mức hoàn là 90% tổng giá vé đã thanh toán (làm tròn một lần đến đơn vị VND).
                        - Nếu nhà xe hủy chuyến, toàn bộ đặt chỗ bị ảnh hưởng sẽ được hủy và ghi nhận yêu cầu hoàn 100% cho đơn đã thanh toán (có đối soát để không hoàn trùng). Trường hợp bạn đã tự hủy trước đó theo mức hoàn 90% thì việc nhà xe hủy chuyến sau đó không phát sinh hoàn thêm 10%.
                        - Bạn có thể theo dõi trạng thái yêu cầu hoàn tiền và đối soát trong mục Đặt chỗ của tôi. Lưu ý yêu cầu hoàn tiền được ghi nhận chưa đồng nghĩa tiền đã về tài khoản ngay.
                        """,
                        version,
                        "UC-P10, UC-S04, BR-P10-01..04, C1-PA5",
                        status),
                new FaqEntry(
                        SupportTopic.CHECK_IN,
                        "Chính sách lên xe và check-in",
                        """
                        - Sau khi thanh toán thành công và vé được phát hành, bạn đăng nhập vào mục Đặt chỗ của tôi để xem mã đặt chỗ và mã từng vé.
                        - Khi lên xe, nhân viên nhà xe sẽ kiểm tra và check-in cho các vé hợp lệ, thuộc đặt chỗ đã xác nhận, đúng chuyến xe và đủ điều kiện lên xe tại điểm đón.
                        - Mỗi vé chỉ check-in được một lần; vé đã hủy hoặc đơn chưa xác nhận thanh toán sẽ không được chấp nhận check-in.
                        """,
                        version,
                        "UC-P06, UC-S02, UC-S03, UC-C01, C1-PA5",
                        status));
    }
}
