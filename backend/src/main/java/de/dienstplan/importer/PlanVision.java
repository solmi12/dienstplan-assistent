package de.dienstplan.importer;

import java.util.List;
import java.util.Map;

/**
 * Looks at pictures of a plan (photos, scans, PDF pages) and answers with JSON that follows the given schema.
 * The real one asks Google Gemini ({@link GeminiPlanVision}); tests use a fake that returns fixed JSON.
 */
interface PlanVision {

    /** One uploaded picture or PDF: its media type (image/jpeg, image/png, image/webp, image/gif, application/pdf). */
    record Picture(String mediaType, byte[] data) {
    }

    /**
     * @return the JSON text of the answer
     * @throws Unavailable when it cannot read (no API key, refused, too big, network): the German text says why
     */
    String read(List<Picture> pictures, String instructions, Map<String, Object> schema);

    /** Reading the pictures did not work; the message is shown to the PDL. */
    final class Unavailable extends RuntimeException {
        Unavailable(String message) {
            super(message);
        }

        Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
