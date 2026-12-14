package de.dienstplan.importer;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.helpers.BetaMessageAccumulator;
import com.anthropic.models.beta.AnthropicBeta;
import com.anthropic.models.beta.messages.BetaBase64ImageSource;
import com.anthropic.models.beta.messages.BetaBase64PdfSource;
import com.anthropic.models.beta.messages.BetaContentBlockParam;
import com.anthropic.models.beta.messages.BetaFallbacksParam;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaOutputConfig;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;

import jakarta.annotation.PreDestroy;

/**
 * {@link PlanVision} with Claude (Anthropic API): the pictures and the PDF go in one request, the answer is
 * JSON in the given schema (structured outputs). The key comes from ANTHROPIC_API_KEY (per installation, never in
 * git); without it every reading answers "nicht eingerichtet". A refusal is retried on a fallback model by the
 * server ("fallbacks": default). Used only with dienstplan.ai.provider=claude (default is Gemini).
 */
@Component
@ConditionalOnProperty(name = "dienstplan.ai.provider", havingValue = "claude")
class ClaudePlanVision implements PlanVision {

    private static final Logger LOG = LoggerFactory.getLogger(ClaudePlanVision.class);
    private static final Set<String> IMAGES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    /** A whole month as JSON is long: room for it, streamed so no HTTP timeout cuts it. */
    private static final long MAX_TOKENS = 64_000;

    private final String model;
    private final AnthropicClient client;

    ClaudePlanVision(@Value("${dienstplan.ai.api-key:}") String apiKey,
                     @Value("${dienstplan.ai.model:claude-opus-5-5}") String model) {
        this.model = model;
        this.client = apiKey == null || apiKey.isBlank() ? null : AnthropicOkHttpClient.builder().apiKey(apiKey).build();
    }

    @Override
    public String read(List<Picture> pictures, String instructions, Map<String, Object> schema) {
        if (client == null) {
            throw new Unavailable("Der Import von Fotos und PDF ist nicht eingerichtet (ANTHROPIC_API_KEY fehlt)");
        }
        List<BetaContentBlockParam> content = new ArrayList<>();
        for (Picture p : pictures) {
            String data = Base64.getEncoder().encodeToString(p.data());
            if ("application/pdf".equals(p.mediaType())) {
                content.add(BetaContentBlockParam.ofDocument(BetaBase64PdfSource.builder().data(data).build()));
            } else if (IMAGES.contains(p.mediaType())) {
                content.add(BetaContentBlockParam.ofImage(BetaBase64ImageSource.builder()
                        .mediaType(BetaBase64ImageSource.MediaType.of(p.mediaType())).data(data).build()));
            } else {
                throw new Unavailable("Dateityp %s wird nicht unterstützt (Fotos: JPG, PNG, WebP, GIF; oder PDF)"
                        .formatted(p.mediaType()));
            }
        }
        content.add(BetaContentBlockParam.ofText(instructions));

        BetaJsonOutputFormat.Schema.Builder schemaJson = BetaJsonOutputFormat.Schema.builder();
        schema.forEach((key, value) -> schemaJson.putAdditionalProperty(key, JsonValue.from(value)));
        MessageCreateParams params = MessageCreateParams.builder()
                .model(model)
                .maxTokens(MAX_TOKENS)
                .addBeta(AnthropicBeta.SERVER_SIDE_FALLBACK_2026_07_01)
                .fallbacks(BetaFallbacksParam.ofDefault())
                .outputConfig(BetaOutputConfig.builder()
                        .format(BetaJsonOutputFormat.builder().schema(schemaJson.build()).build())
                        .build())
                .addUserMessageOfContentBlockParams(content)
                .build();

        BetaMessage message;
        try (StreamResponse<BetaRawMessageStreamEvent> stream = client.beta().messages().createStreaming(params)) {
            BetaMessageAccumulator answer = BetaMessageAccumulator.create();
            stream.stream().forEach(answer::accumulate);
            message = answer.message();
        } catch (AnthropicServiceException e) {
            LOG.warn("Claude answered {} while reading a plan picture", e.statusCode(), e);
            throw new Unavailable(e.statusCode() == 401
                    ? "Der KI-Schlüssel (ANTHROPIC_API_KEY) ist ungültig"
                    : "Die KI ist gerade nicht erreichbar (Fehler %d) – bitte später noch einmal".formatted(e.statusCode()), e);
        } catch (AnthropicException e) {
            LOG.warn("Reading a plan picture with Claude failed", e);
            throw new Unavailable("Die KI ist gerade nicht erreichbar – bitte später noch einmal", e);
        }

        BetaStopReason stop = message.stopReason().orElse(null);
        if (BetaStopReason.REFUSAL.equals(stop)) {
            throw new Unavailable("Die KI hat die Bilder nicht gelesen – bitte andere Bilder versuchen");
        }
        if (BetaStopReason.MAX_TOKENS.equals(stop)) {
            throw new Unavailable("Der Plan ist zu groß für einen Durchgang – bitte weniger Bilder auf einmal");
        }
        StringBuilder text = new StringBuilder();
        message.content().forEach(block -> block.text().ifPresent(t -> text.append(t.text())));
        return text.toString();
    }

    @PreDestroy
    void close() {
        if (client != null) {
            client.close();
        }
    }
}
