package vn.edu.team11.coach.ai.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import vn.edu.team11.coach.ai.domain.SupportIntent;
import vn.edu.team11.coach.ai.domain.SupportTopic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SupportIntentParserTest {
    private final SupportIntentParser parser = new SupportIntentParser(new ObjectMapper());

    @Test
    void parsesValidGeneralPolicyIntentInsideMarkdownFence() {
        String raw = """
                ```json
                {
                  "language": "vi",
                  "category": "GENERAL_POLICY",
                  "topic": "cancellation_refund",
                  "tripReference": null,
                  "bookingReference": null,
                  "requestedAction": null,
                  "understoodSummary": "Hỏi chính sách hủy vé và hoàn tiền"
                }
                ```
                """;

        SupportIntent intent = parser.parse(raw);

        assertThat(intent.language()).isEqualTo("vi");
        assertThat(intent.category()).isEqualTo(SupportIntent.Category.GENERAL_POLICY);
        assertThat(intent.topic()).isEqualTo(SupportTopic.CANCELLATION_REFUND);
        assertThat(intent.understoodSummary()).isEqualTo("Hỏi chính sách hủy vé và hoàn tiền");
    }

    @Test
    void parsesSmallTalkIntentWithNaturalReplyMessage() {
        String raw = """
                {
                  "language": "vi",
                  "category": "SMALL_TALK",
                  "topic": null,
                  "tripReference": null,
                  "bookingReference": null,
                  "requestedAction": null,
                  "understoodSummary": null,
                  "replyMessage": "Chào bạn nhé! Mình có thể giúp gì cho chuyến đi sắp tới của bạn?"
                }
                """;

        SupportIntent intent = parser.parse(raw);

        assertThat(intent.language()).isEqualTo("vi");
        assertThat(intent.category()).isEqualTo(SupportIntent.Category.SMALL_TALK);
        assertThat(intent.replyMessage()).isEqualTo("Chào bạn nhé! Mình có thể giúp gì cho chuyến đi sắp tới của bạn?");
    }

    @Test
    void parsesIntentWhenWrappedWithSurroundingTextAndMarkdownFence() {
        String raw = """
                Đây là kết quả phân loại:
                ```json
                {
                  "language": "vi",
                  "category": "SMALL_TALK",
                  "replyMessage": "Chào bạn, mình hỗ trợ được gì cho bạn hôm nay?"
                }
                ```
                """;

        SupportIntent intent = parser.parse(raw);

        assertThat(intent.language()).isEqualTo("vi");
        assertThat(intent.category()).isEqualTo(SupportIntent.Category.SMALL_TALK);
        assertThat(intent.replyMessage()).isEqualTo("Chào bạn, mình hỗ trợ được gì cho bạn hôm nay?");
    }

    @Test
    void failsClosedWhenLanguageOrCategoryMissingOrInvalid() {
        assertThatThrownBy(() -> parser.parse("{\"category\":\"GENERAL_POLICY\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("{\"language\":\"vi\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("{\"language\":\"fr\",\"category\":\"GENERAL_POLICY\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("{\"language\":\"vi\",\"category\":\"UNKNOWN_ENUM\"}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> parser.parse("not-json"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
