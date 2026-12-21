package vn.edu.team11.coach.ai.application;

import java.time.Instant;
import java.util.List;

import vn.edu.team11.coach.ai.domain.ConversationTurn;
import vn.edu.team11.coach.ai.domain.SafeAiInput;

public interface LlmGateway {
    LlmGenerationResult generateText(String systemInstruction, SafeAiInput userInput, Instant deadline);

    default LlmGenerationResult generateText(
            String systemInstruction,
            List<ConversationTurn> history,
            SafeAiInput userInput,
            Instant deadline) {
        return generateText(systemInstruction, userInput, deadline);
    }
}
