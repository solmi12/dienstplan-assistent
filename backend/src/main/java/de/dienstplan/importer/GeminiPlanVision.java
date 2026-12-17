package de.dienstplan.importer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link PlanVision} with Google Gemini (Interactions API, plain HTTP): the pictures and the PDF go inline in one
 * request, the answer is JSON in the given schema (response_format). store=false: Google keeps no copy for later
 * turns. The key comes from GEMINI_API_KEY (per installation, never in git); without it every reading answers
 * "nicht eingerichtet". Per agent (dienstplan.ai.agents.&lt;agent&gt;): model (default: dienstplan.ai.gemini.model),
 * timeout-seconds (60), max-retries (1). Retries (decision 2026-12-17, part 4): timeout, network error or 5xx -> wait
 * shortly, try again; 429 -> wait retry-after if Google gives it (at most 30 s), try again; then stop. Logs only the
 * agent, the duration and the result type, never the key, the pictures or what was read.
 */
@Component
class GeminiPlanVision implements PlanVision {

    private static final Logger LOG = LoggerFactory.getLogger(GeminiPlanVision.class);
    private static final Set<String> IMAGES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    private static final ObjectMapper JSON = JsonMapper.builder().build();
    /** Whole request with inline data (base64 included) must stay under 20 MB (Gemini docs). */
    static final long MAX_INLINE_BYTES = 19L * 1024 * 1024;
    static final Duration SHORT_WAIT = Duration.ofSeconds(2);
    static final Duration MAX_QUOTA_WAIT = Duration.ofSeconds(30);
    private static final Pattern RETRY_DELAY = Pattern.compile("\"retryDelay\"\\s*:\\s*\"(\\d+)(?:\\.\\d+)?s\"");

    /** Model, timeout per call and number of retries of one agent. */
    record AgentConfig(String model, Duration timeout, int maxRetries) {
    }

    /** Waits before a retry (tests do not really wait). */
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final String apiKey;
    private final URI endpoint;
    private final Function<String, AgentConfig> agents;
    private final Sleeper sleeper;
    private final HttpClient http;

    @Autowired
    GeminiPlanVision(@Value("${dienstplan.ai.gemini.api-key:}") String apiKey,
                     @Value("${dienstplan.ai.gemini.model:gemini-4-hydrogen}") String model,
                     @Value("${dienstplan.ai.gemini.base-url:https://generativelanguage.googleapis.com/v1beta}")
                     String baseUrl, Environment env) {
        this(apiKey, baseUrl, agent -> {
            String prefix = "dienstplan.ai.agents." + agent + ".";
            return new AgentConfig(env.getProperty(prefix + "model", model),
                    Duration.ofSeconds(env.getProperty(prefix + "timeout-seconds", Long.class, 60L)),
                    env.getProperty(prefix + "max-retries", Integer.class, 1));
        }, d -> Thread.sleep(d.toMillis()));
    }

    GeminiPlanVision(String apiKey, String baseUrl, Function<String, AgentConfig> agents, Sleeper sleeper) {
        this.apiKey = apiKey == null || apiKey.isBlank() ? null : apiKey.strip();
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/interactions");
        this.agents = agents;
        this.sleeper = sleeper;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build();
    }

    @Override
    public String read(String agent, List<Picture> pictures, String instructions, Map<String, Object> schema) {
        if (apiKey == null) {
            throw new Unavailable("Der Import von Fotos und PDF ist nicht eingerichtet (GEMINI_API_KEY fehlt)");
        }
        AgentConfig config = agents.apply(agent);
        String body = JSON.writeValueAsString(request(config.model(), pictures, instructions, schema));
        if (body.length() > MAX_INLINE_BYTES) {
            throw new Unavailable("Die Bilder sind zusammen zu groß – bitte weniger oder kleinere Bilder auf einmal");
        }
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(config.timeout())
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        for (int attempt = 0; ; attempt++) {
            long started = System.nanoTime();
            try {
                String answer = once(request);
                log(agent, attempt, started, "OK");
                return answer;
            } catch (Retry retry) {
                log(agent, attempt, started, retry.failure.name());
                if (attempt >= config.maxRetries()) {
                    throw Unavailable.tryLater(retry.failure, retry.getCause());
                }
                try {
                    sleeper.sleep(retry.wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new Unavailable("Das Lesen wurde abgebrochen – bitte noch einmal", e);
                }
            } catch (Unavailable e) {
                log(agent, attempt, started, e.failure().name());
                throw e;
            }
        }
    }

    private static void log(String agent, int attempt, long started, String result) {
        LOG.info("AI call agent={} attempt={} durationMs={} result={}", agent, attempt + 1,
                (System.nanoTime() - started) / 1_000_000, result);
    }

    /** A failure worth one more try, and how long to wait before it. */
    static final class Retry extends RuntimeException {
        final Failure failure;
        final Duration wait;

        Retry(Failure failure, Duration wait, Throwable cause) {
            super(failure.name(), cause, false, false);
            this.failure = failure;
            this.wait = wait;
        }
    }

    private String once(HttpRequest request) {
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (HttpTimeoutException e) {
            throw new Retry(Failure.AI_TIMEOUT, SHORT_WAIT, e);
        } catch (IOException e) {
            throw new Retry(Failure.AI_UNAVAILABLE, SHORT_WAIT, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new Unavailable("Das Lesen wurde abgebrochen – bitte noch einmal", e);
        }
        int status = response.statusCode();
        if (status == 429) {
            throw new Retry(Failure.AI_QUOTA, quotaWait(response.headers().firstValue("Retry-After").orElse(null),
                    response.body()), null);
        }
        if (status >= 500) {
            throw new Retry(Failure.AI_UNAVAILABLE, SHORT_WAIT, null);
        }
        return answer(status, response.body());
    }

    /** Retry-After header (seconds) or Gemini's retryDelay ("23s"), at most 30 s; else the short wait. */
    static Duration quotaWait(String retryAfter, String body) {
        Long seconds = null;
        if (retryAfter != null && retryAfter.strip().matches("\\d+")) {
            seconds = Long.parseLong(retryAfter.strip());
        } else if (body != null) {
            Matcher m = RETRY_DELAY.matcher(body);
            if (m.find()) {
                seconds = Long.parseLong(m.group(1));
            }
        }
        if (seconds == null) {
            return SHORT_WAIT;
        }
        Duration wait = Duration.ofSeconds(seconds);
        return wait.compareTo(MAX_QUOTA_WAIT) > 0 ? MAX_QUOTA_WAIT : wait;
    }

    private static Map<String, Object> request(String model, List<Picture> pictures, String instructions,
                                               Map<String, Object> schema) {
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
            throw Unavailable.tryLater(Failure.AI_QUOTA, null);
        }
        if (status >= 500) {
            throw Unavailable.tryLater(Failure.AI_UNAVAILABLE, null);
        }
        if (status == 400 && body != null && body.contains("API_KEY")
                || status == 401 || status == 403) {
            LOG.warn("Gemini refused the key ({})", status);
            throw new Unavailable("Der KI-Schlüssel (GEMINI_API_KEY) ist ungültig oder nicht freigegeben");
        }
        if (status != 200) {
            LOG.warn("Gemini answered {}", status);
            throw new Unavailable("Die KI hat die Anfrage abgelehnt (Fehler %d)".formatted(status));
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
            LOG.warn("Gemini interaction ended with status '{}'", state);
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
