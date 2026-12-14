package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** GeminiPlanVision against a fake Gemini server on localhost: no call to Google. */
class GeminiPlanVisionTest {

    private static final PlanVision.Picture PHOTO = new PlanVision.Picture("image/jpeg", new byte[] {1, 2, 3});
    private static final PlanVision.Picture PDF = new PlanVision.Picture("application/pdf", new byte[] {4, 5});

    private HttpServer server;
    private final AtomicReference<String> sentBody = new AtomicReference<>();
    private final AtomicReference<String> sentKey = new AtomicReference<>();

    private GeminiPlanVision answering(int status, String body) throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/v1beta/interactions", exchange -> {
            sentKey.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            sentBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, out.length);
            exchange.getResponseBody().write(out);
            exchange.close();
        });
        server.start();
        return new GeminiPlanVision("test-key", "gemini-4-hydrogen",
                "http://localhost:" + server.getAddress().getPort() + "/v1beta/");
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsPicturesInstructionsAndSchemaAndReturnsTheLastModelOutput() throws IOException {
        GeminiPlanVision vision = answering(200, """
                {"status":"completed","steps":[
                  {"type":"thought","content":[]},
                  {"type":"model_output","content":[{"type":"text","text":"{\\"month\\":"},{"type":"text","text":"\\"2026-12\\"}"}]}
                ]}""");

        String answer = vision.read(List.of(PHOTO, PDF), "Lies den Plan", Map.of("type", "object"));

        assertThat(answer).isEqualTo("{\"month\":\"2026-12\"}");
        assertThat(sentKey.get()).isEqualTo("test-key");
        JsonNode sent = JsonMapper.builder().build().readTree(sentBody.get());
        assertThat(sent.path("model").asString()).isEqualTo("gemini-4-hydrogen");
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
    void withoutKeySaysItIsNotSetUp() {
        GeminiPlanVision vision = new GeminiPlanVision("", "gemini-4-hydrogen", "http://localhost:1");
        assertThatThrownBy(() -> vision.read(List.of(PHOTO), "x", Map.of()))
                .isInstanceOf(PlanVision.Unavailable.class)
                .hasMessage("Der Import von Fotos und PDF ist nicht eingerichtet (GEMINI_API_KEY fehlt)");
    }

    @Test
    void unsupportedTypeIsRefusedBeforeSending() {
        GeminiPlanVision vision = new GeminiPlanVision("k", "m", "http://localhost:1");
        assertThatThrownBy(() -> vision.read(List.of(new PlanVision.Picture("text/plain", new byte[1])), "x", Map.of()))
                .hasMessageContaining("text/plain wird nicht unterstützt");
    }

    @Test
    void tooBigIsRefusedBeforeSending() {
        GeminiPlanVision vision = new GeminiPlanVision("k", "m", "http://localhost:1");
        PlanVision.Picture big = new PlanVision.Picture("image/png", new byte[(int) GeminiPlanVision.MAX_INLINE_BYTES]);
        assertThatThrownBy(() -> vision.read(List.of(big), "x", Map.of()))
                .hasMessageContaining("zu groß");
    }

    @Test
    void quotaUsedUp() throws IOException {
        GeminiPlanVision vision = answering(429, "{\"error\":{\"status\":\"RESOURCE_EXHAUSTED\"}}");
        assertThatThrownBy(() -> vision.read(List.of(PHOTO), "x", Map.of()))
                .hasMessageContaining("Kontingent");
    }

    @Test
    void answers() {
        assertThatThrownBy(() -> GeminiPlanVision.answer(403, "{}")).hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> GeminiPlanVision.answer(400, "{\"error\":{\"reason\":\"API_KEY_INVALID\"}}"))
                .hasMessageContaining("GEMINI_API_KEY");
        assertThatThrownBy(() -> GeminiPlanVision.answer(500, "x")).hasMessageContaining("Fehler 500");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "not json")).hasMessageContaining("nicht lesbar");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "{\"status\":\"incomplete\"}"))
                .hasMessageContaining("zu groß");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "{\"status\":\"failed\",\"errors\":[]}"))
                .hasMessageContaining("nicht gelesen");
        assertThatThrownBy(() -> GeminiPlanVision.answer(200, "{\"status\":\"completed\",\"steps\":[]}"))
                .hasMessageContaining("nicht gelesen");
    }
}
