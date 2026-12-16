package vn.edu.team11.coach.ai.infrastructure;

import java.util.List;

import org.junit.jupiter.api.Test;

import vn.edu.team11.coach.ai.domain.FaqApprovalStatus;
import vn.edu.team11.coach.ai.domain.FaqEntry;
import vn.edu.team11.coach.ai.domain.SupportTopic;

import static org.assertj.core.api.Assertions.assertThat;

class StaticApprovedFaqRepositoryTest {

    @Test
    void defaultRuntimeBundleDoesNotServeUnapprovedDraftEntries() {
        StaticApprovedFaqRepository repo = new StaticApprovedFaqRepository();

        assertThat(repo.approvedBundleVersion()).isEqualTo(StaticApprovedFaqRepository.DEFAULT_BUNDLE_VERSION);
        assertThat(repo.findAllApproved()).isEmpty();
        for (SupportTopic topic : SupportTopic.values()) {
            assertThat(repo.findApproved(topic)).isEmpty();
        }
    }

    @Test
    void approvedBundleCoversAllFiveTopicsIncludingS04NoExtraTenPercentRule() {
        StaticApprovedFaqRepository repo = new StaticApprovedFaqRepository(
                StaticApprovedFaqRepository.DEFAULT_BUNDLE_VERSION,
                StaticApprovedFaqRepository.defaultApprovedEntries(StaticApprovedFaqRepository.DEFAULT_BUNDLE_VERSION));

        assertThat(repo.findAllApproved()).hasSize(5);

        for (SupportTopic topic : SupportTopic.values()) {
            var entry = repo.findApproved(topic);
            assertThat(entry).isPresent();
            assertThat(entry.get().approvalStatus()).isEqualTo(FaqApprovalStatus.APPROVED);
            assertThat(entry.get().version()).isEqualTo(StaticApprovedFaqRepository.DEFAULT_BUNDLE_VERSION);
            assertThat(entry.get().sourceRef()).isNotBlank();
            assertThat(entry.get().content()).isNotBlank();
        }

        assertThat(repo.findApproved(SupportTopic.CANCELLATION_REFUND).orElseThrow().content())
                .contains("90%")
                .contains("không phát sinh hoàn thêm 10%");
    }

    @Test
    void filtersOutDraftAndRetiredFaqEntries() {
        StaticApprovedFaqRepository repo = new StaticApprovedFaqRepository("v-test", List.of(
                new FaqEntry(SupportTopic.BOOKING, "Draft booking", "Draft content", "v-test", "UC-P08", FaqApprovalStatus.DRAFT),
                new FaqEntry(SupportTopic.PAYMENT, "Retired payment", "Old content", "v-test", "UC-P09", FaqApprovalStatus.RETIRED),
                new FaqEntry(SupportTopic.SEAT_HOLD, "Approved hold", "Hold 10 minutes", "v-test", "UC-P08", FaqApprovalStatus.APPROVED)));

        assertThat(repo.findApproved(SupportTopic.BOOKING)).isEmpty();
        assertThat(repo.findApproved(SupportTopic.PAYMENT)).isEmpty();
        assertThat(repo.findApproved(SupportTopic.SEAT_HOLD)).isPresent();
        assertThat(repo.findAllApproved()).hasSize(1);
    }
}
