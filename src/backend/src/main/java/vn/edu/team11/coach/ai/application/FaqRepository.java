package vn.edu.team11.coach.ai.application;

import java.util.List;
import java.util.Optional;

import vn.edu.team11.coach.ai.domain.FaqEntry;
import vn.edu.team11.coach.ai.domain.SupportTopic;

/**
 * Read-only access to versioned FAQ/policy entries.
 * Implementations must only expose entries with approvalStatus == APPROVED.
 */
public interface FaqRepository {
    String approvedBundleVersion();

    Optional<FaqEntry> findApproved(SupportTopic topic);

    List<FaqEntry> findAllApproved();
}
