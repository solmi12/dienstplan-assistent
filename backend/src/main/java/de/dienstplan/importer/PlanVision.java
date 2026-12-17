package de.dienstplan.importer;

import java.util.List;
import java.util.Map;

/**
 * The LLM client (decision 2026-12-17, part 2): looks at pictures of a plan (photos, scans, PDF pages) and answers
 * with JSON that follows the given schema. The real one asks Google Gemini ({@link GeminiPlanVision}); tests use a
 * fake that returns fixed JSON. Each call names its agent, which picks model, timeout and retries
 * (dienstplan.ai.agents.&lt;agent&gt;).
 */
interface PlanVision {

    /** The one-call reader of today (whole plan in one answer), until the Legend/People/Grid agents replace it. */
    String PLAN_AGENT = "plan";

    /** One uploaded picture or PDF: its media type (image/jpeg, image/png, image/webp, image/gif, application/pdf). */
    record Picture(String mediaType, byte[] data) {
    }

    /**
     * @param agent the agent's name (config key and log name)
     * @return the JSON text of the answer
     * @throws Unavailable when it cannot read (no API key, refused, too big, network): the German text says why
     */
    String read(String agent, List<Picture> pictures, String instructions, Map<String, Object> schema);

    /** Why the AI could not answer; AI_TIMEOUT, AI_QUOTA and AI_UNAVAILABLE may work when tried again later. */
    enum Failure {
        AI_TIMEOUT, AI_QUOTA, AI_UNAVAILABLE,
        /** No key, wrong key, file type or size, an answer that is not usable: trying again will not help. */
        AI_REFUSED
    }

    /** The UI text for AI_TIMEOUT, AI_QUOTA and AI_UNAVAILABLE (decision 2026-12-17, part 4). */
    String TRY_LATER = "Die KI ist gerade nicht erreichbar oder das Limit ist erreicht. "
            + "Bitte in ein paar Minuten noch einmal versuchen.";

    /** Reading the pictures did not work; the message is shown to the PDL. */
    final class Unavailable extends RuntimeException {
        private final Failure failure;

        Unavailable(String message) {
            this(Failure.AI_REFUSED, message, null);
        }

        Unavailable(String message, Throwable cause) {
            this(Failure.AI_REFUSED, message, cause);
        }

        Unavailable(Failure failure, String message, Throwable cause) {
            super(message, cause);
            this.failure = failure;
        }

        /** AI_TIMEOUT, AI_QUOTA or AI_UNAVAILABLE with the common UI text. */
        static Unavailable tryLater(Failure failure, Throwable cause) {
            return new Unavailable(failure, TRY_LATER, cause);
        }

        Failure failure() {
            return failure;
        }
    }
}
