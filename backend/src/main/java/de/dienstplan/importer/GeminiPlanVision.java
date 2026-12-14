package de.dienstplan.importer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link PlanVision} with Google Gemini (Interactions API, plain HTTP): the pictures and the PDF go inline in one
 * request, the answer is JSON in the given schema (response_format). store=false: Google keeps no copy for later
 * turns. The key comes from GEMINI_API_KEY (per installation, never in git); without it every reading answers
 * "nicht eingerichtet". The import waits for the answer (no background job).
 */
@Component
@ConditionalOnProperty(name = "dienstplan.ai.provider", havingValue = "gemini", matchIfMissing = true)
class GeminiPlanVision implements PlanVision {

    private static final Logger LOG = LoggerFactory.getLogger(GeminiPlanVision.class);
    private static final Set<String> IMAGES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    private static final ObjectMapper JSON = JsonMapper.builder().build();
    /** Whole request with inline data (base64 included) must stay under 20 MB (Gemini docs). */
    static final long MAX_INLINE_BYTES = 19L * 1024 * 1024;
    /** A whole month as JSON can take a while; the PDL waits on the import page meanwhile. */
    private static final Duration WAIT = Duration.ofMinutes(5);

    private final String apiKey;
    private final String model;
    private final URI endpoint;
    private final HttpClient http;

    GeminiPlanVision(@Value("${dienstplan.ai.gemini.api-key:}") String apiKey,
                     @Value("${dienstplan.ai.gemini.model:gemini-4-hydrogen}") String model,
                     @Value("${dienstplan.ai.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}")
                     String baseUrl) {
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey.strip();
        this.model = model;
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/interactions");
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    }

    @Override
    public String read(List<Picture> pictures, String instructions, Map<String, Object> schema) {
        if (apiKey == null) {
            throw new Unavailable("Der Import von Fotos und PDF ist nicht eingerichtet (GEMINI_API_KEY fehlt)");
        }
        String body = JSON.writeValueAsString(request(pictures, instructions, schema));
        if (body.length() > MAX_INLINE_BYTES) {
            throw new Unavailable("Die Bilder sind zusammen zu groß – bitte weniger oder kleinere Bilder auf einmal");
        }
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(WAIT)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            LOG.warn("Reading a plan picture with Gemini failed", e);
            throw new Unavailable("Die KI ist gerade nicht erreichbar – bitte später noch einmal", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable("Das Lesen wurde abgebrochen – bitte noch einmal", e);
        }
        return answer(response.statusCode(), response.body());
    }

    private Map<String, Object> request(List<Picture> pictures, String instructions, Map<String, Object> schema) {
        List<Map<String, Object>> input = new ArrayList<>();
        for (Picture p : pictures) {
            String type;
            if ("application/pdf".equals(p.mediaType())) {
                type = "document";
            } else if (IMAGES.contains(p.mediaType())) {
                type = "image";
            } else {
                throw new Unavailable("Dateityp %s wird nicht unterstützt (Fotos: JPG, PNG, WebP, GIF; oder PDF)"
                        .formatted(p.mediaType()));
            }
            input.add(Map.of("type", type, "mime_type", p.mediaType(),
                    "data", Base64.getEncoder().encodeToString(p.data())));
        }
        input.add(Map.of("type", "text", "text", instructions));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", input);
        body.put("store", false);
        body.put("response_format", Map.of("type", "text", "mime_type", "application/json", "schema", schema));
        return body;
    }

    /** The JSON text of the answer, or Unavailable with a German text for the PDL. */
    static String answer(int status, String body) {
        if (status == 429) {
            throw new Unavailable("Das Kontingent der KI ist gerade aufgebraucht – bitte in ein paar Minuten noch einmal");
        }
        if (status == 400 && body != null && body.contains("API_KEY")
                || status == 401 || status == 403) {
            LOG.warn("Gemini refused the key ({}): {}", status, body);
            throw new Unavailable("Der KI-Schlüssel (GEMINI_API_KEY) ist ungültig oder nicht freigegeben");
        }
        if (status != 200) {
            LOG.warn("Gemini answered {} while reading a plan picture: {}", status, body);
            throw new Unavailable("Die KI ist gerade nicht erreichbar (Fehler %d) – bitte später noch einmal"
                    .formatted(status));
        }
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (JacksonException e) {
            throw new Unavailable("Die Antwort der KI war nicht lesbar – bitte noch einmal versuchen", e);
        }
        String state = root.path("status").asString("");
        if ("incomplete".equals(state)) {
            throw new Unavailable("Der Plan ist zu groß für einen Durchgang – bitte weniger Bilder auf einmal");
        }
        if (!"completed".equals(state)) {
            LOG.warn("Gemini interaction ended with status '{}': {}", state, root.path("errors"));
            throw new Unavailable("Die KI hat die Bilder nicht gelesen – bitte andere Bilder versuchen");
        }
        StringBuilder text = new StringBuilder();
        for (JsonNode step : root.path("steps")) {
            if ("model_output".equals(step.path("type").asString(""))) {
                text.setLength(0); // the last model output is the answer
                for (JsonNode part : step.path("content")) {
                    if ("text".equals(part.path("type").asString(""))) {
                        text.append(part.path("text").asString(""));
                    }
                }
            }
        }
        if (text.isEmpty()) {
            throw new Unavailable("Die KI hat die Bilder nicht gelesen – bitte andere Bilder versuchen");
        }
        return text.toString();
    }
}
