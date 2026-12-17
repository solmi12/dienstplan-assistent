package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import de.dienstplan.importer.GeminiPlanVision.AgentConfig;
import de.dienstplan.importer.PlanVision.Failure;
import de.dienstplan.importer.PlanVision.Unavailable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** GeminiPlanVision against a fake Gemini server on localhost: no call to Google, no real waiting. */
class GeminiPlanVisionTest {

    private static final PlanVision.Picture PHOTO = new PlanVision.Picture("image/jpeg", new byte[] {1, 2, 3});
    private static final PlanVision.Picture PDF = new PlanVision.Picture("application/pdf", new byte[] {4, 5});
    private static final String OK = """
            {"status":"completed","steps":[
              {"type":"thought","content":[]},
              {"type":"model_output","content":[{"type":"text","text":"{\\"month\\":"},{"type":"text","text":"\\"2026-12\\"}"}]}
            ]}""";

    /** One answer of the fake server: status, body, optional Retry-After header, delay before answering. */
    record Reply(int status, String body, String retryAfter, long delayMs) {
        static Reply of(int status, String body) {
            return new Reply(status, body, null, 0);
        }
    }

    private HttpServer server;
    private final AtomicReference<String> sentBody = new AtomicReference<>();
    private final AtomicReference<String> sentKey = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();
    private final List<Duration> slept = new ArrayList<>();

    /** Fake server answering the replies in order (the last one again when they run out). */
    private GeminiPlanVision answering(Duration timeout, int maxRetries, Reply... replies) throws IOException {
        Deque<Reply> queue = new ArrayDeque<>(List.of(replies));
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1beta/interactions", exchange -> {
            calls.incrementAndGet();
            sentKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            sentBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Reply r = queue.size() > 1 ? queue.poll() : queue.peek();
            try {
                Thread.sleep(r.delayMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (r.retryAfter() != null) {
                exchange.getResponseHeaders().add("Retry-After", r.retryAfter());
            }
            byte[] out = r.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(r.status(), out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        return new GeminiPlanVision("test-key", "http://localhost:" + server.getAddress().getPort() + "/v1beta/",
                agent -> new AgentConfig("model-of-" + agent, timeout, maxRetries), slept::add);
    }

    private GeminiPlanVision answering(Reply... replies) throws IOException {
        return answering(Duration.ofSeconds(10), 1, replies);
    }

    private static GeminiPlanVision offline(String key) {
        return new GeminiPlanVision(key, "http://localhost:1",
                agent -> new AgentConfig("m", Duration.ofSeconds(1), 1), d -> { });
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsPicturesInstructionsAndSchemaWithTheAgentsModelAndReturnsTheLastModelOutput() throws IOException {
        GeminiPlanVision vision = answering(Reply.of(200, OK));

        String answer = vision.read("legend", List.of(PHOTO, PDF), "Lies den Plan", Map.of("type", "object"));

        assertThat(answer).isEqualTo("{\"month\":\"2026-12\"}");
        assertThat(calls.get()).isOne();
        assertThat(sentKey.get()).isEqualTo("test-key");
        JsonNode sent = JsonMapper.builder().build().readTree(sentBody.get());
        assertThat(sent.path("model").asString()).isEqualTo("model-of-legend");
        assertThat(sent.path("store").asBoolean(true)).isFalse();
        JsonNode input = sent.path("input");
        assertThat(input.size()).isEqualTo(3);
        assertThat(input.get(0).path("type").asString()).isEqualTo("image");
        assertThat(input.get(0).path("mime_type").asString()).isEqualTo("image/jpeg");
        assertThat(input.get(0).path("data").asString()).isEqualTo("AQID");
        assertThat(input.get(1).path("type").asString()).isEqualTo("document");
        assertThat(input.get(2).path("text").asString()).isEqualTo("Lies den Plan");
        assertThat(sent.path("response_format").path("mime_type").asString()).isEqualTo("application/json");
        assertThat(sent.path("response_format").path("schema").path("type").asString()).isEqualTo("object");
    }

    @Test
    void timeoutIsTriedOnceMoreThenAiTimeout() throws IOException {
        GeminiPlanVision vision = answering(Duration.ofMillis(300), 1, new Reply(200, OK, null, 2000));

        assertThatThrownBy(() -> vision.read("grid", List.of(PHOTO), "x", Map.of()))
                .isInstanceOfSatisfying(Unavailable.class, e -> {
                    assertThat(e.failure()).isEqualTo(Failure.AI_TIMEOUT);
                    assertThat(e.getMessage()).isEqualTo(PlanVision.TRY_LATER);
                });
        assertThat(calls.get()).isEqualTo(2);
        assertThat(slept).containsExactly(GeminiPlanVision.SHORT_WAIT);
    }

    @Test
    void quotaWaitsRetryAfterAtMost30SecondsTriesOnceAndStops() throws IOException {
        GeminiPlanVision vision = answering(new Reply(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}", "120", 0));

        assertThatThrownBy(() -> vision.read("people", List.of(PHOTO), "x", Map.of()))
                .isInstanceOfSatisfying(Unavailable.class, e -> {
                    assertThat(e.failure()).isEqualTo(Failure.AI_QUOTA);
                    assertThat(e.getMessage()).isEqualTo(PlanVision.TRY_LATER);
                });
        assertThat(calls.get()).isEqualTo(2);
        assertThat(slept).containsExactly(Duration.ofSeconds(30));
    }

    @Test
    void serverErrorThenSuccess() throws IOException {
        GeminiPlanVision vision = answering(Reply.of(503, "{}"), Reply.of(200, OK));

        assertThat(vision.read("grid", List.of(PHOTO), "x", Map.of())).isEqualTo("{\"month\":\"2026-12\"}");
        assertThat(calls.get()).isEqualTo(2);
        assertThat(slept).containsExactly(GeminiPlanVision.SHORT_WAIT);
    }

    @Test
    void serverErrorTwiceIsAiUnavailable() throws IOException {
        GeminiPlanVision vision = answering(Reply.of(500, "{}"));

        assertThatThrownBy(() -> vision.read("grid", List.of(PHOTO), "x", Map.of()))
                .isInstanceOfSatisfying(Unavailable.class,
                        e -> assertThat(e.failure()).isEqualTo(Failure.AI_UNAVAILABLE));
        assertThat(calls.get()).isEqualTo(2);
    }

    @Test
    void noRetriesWhenTheAgentHasNone() throws IOException {
        GeminiPlanVision vision = answering(Duration.ofSeconds(10), 0, Reply.of(503, "{}"));

        assertThatThrownBy(() -> vision.read("grid", List.of(PHOTO), "x", Map.of()))
                .isInstanceOf(Unavailable.class);
        assertThat(calls.get()).isOne();
        assertThat(slept).isEmpty();
    }

    @Test
    void refusedKeyIsNotTriedAgain() throws IOException {
        GeminiPlanVision vision = answering(Reply.of(403, "{}"));

        assertThatThrownBy(() -> vision.read("grid", List.of(PHOTO), "x", Map.of()))
                .isInstanceOfSatisfying(Unavailable.class, e -> {
                    assertThat(e.failure()).isEqualTo(Failure.AI_REFUSED);
                    assertThat(e.getMessage()).contains("GEMINI_API_KEY");
                });
        assertThat(calls.get()).isOne();
    }

    @Test
    void quotaWait() {
        assertThat(GeminiPlanVision.quotaWait("7", null)).isEqualTo(Duration.ofSeconds(7));
        assertThat(GeminiPlanVision.quotaWait("999", null)).isEqualTo(Duration.ofSeconds(30));
        assertThat(GeminiPlanVision.quotaWait(null, "{\"details\":[{\"retryDelay\": \"23s\"}]}"))
                .isEqualTo(Duration.ofSeconds(23));
        assertThat(GeminiPlanVision.quotaWait(null, "{\"retryDelay\":\"12.5s\"}")).isEqualTo(Duration.ofSeconds(12));
        assertThat(GeminiPlanVision.quotaWait(null, "{}")).isEqualTo(GeminiPlanVision.SHORT_WAIT);
        assertThat(GeminiPlanVision.quotaWait("Wed, 21 Oct 2026 07:28:00 GMT", null))
                .isEqualTo(GeminiPlanVision.SHORT_WAIT);
    }

    @Test
    void withoutKeySaysItIsNotSetUp() {
        assertThatThrownBy(() -> offline("").read("plan", List.of(PHOTO), "x", Map.of()))
                .isInstanceOf(Unavailable.class)
                .hasMessage("Der Import von Fotos und PDF ist nicht eingerichtet (GEMINI_API_KEY fehlt)");
    }

    @Test
    void unsupportedTypeIsRefusedBeforeSending() {
        assertThatThrownBy(() -> offline("k").read("plan",
                List.of(new PlanVision.Picture("text/plain", new byte[1])), "x", Map.of()))
                .hasMessageContaining("text/plain wird nicht unterstützt");
    }

    @Test
    void tooBigIsRefusedBeforeSending() {
        PlanVision.Picture big = new PlanVision.Picture("image/png", new byte[(int) GeminiPlanVision.MAX_INLINE_BYTES]);
        assertThatThrownBy(() -> offline("k").read("plan", List.of(big), "x", Map.of()))
                .hasMessageContaining("zu groß");
    }

    @Test
    void answers() {
        assertThatThrownBy(() -> GeminiPlanVision.answer(403, "{}")).hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> GeminiPlanVision.answer(400, "{\"error\":{\"reason\":\"API_KEY_INVALID\"}}"))
                .hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> GeminiPlanVision.answer(400, "{}")).hasMessageContaining("Fehler 400");
        assertThatThrownBy(() -> GeminiPlanVision.answer(500, "x")).hasMessage(PlanVision.TRY_LATER);
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "not json")).hasMessageContaining("nicht lesbar");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "{\"status\":\"incomplete\"}"))
                .hasMessageContaining("zu groß");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "{\"status\":\"failed\",\"errors\":[]}"))
                .hasMessageContaining("nicht gelesen");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "{\"status\":\"completed\",\"steps\":[]}"))
                .hasMessageContaining("nicht gelesen");
    }
}
