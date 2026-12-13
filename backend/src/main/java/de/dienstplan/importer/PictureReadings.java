package de.dienstplan.importer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

/**
 * What the AI read from the pictures of a plan, kept between the preview and the import so the pictures are read only
 * once (the answer could differ, and every reading costs). In memory only, per home, for {@link #KEEP}; after a
 * restart or later the PDL uploads the pictures again. A reading of another home is never handed out.
 */
@Component
class PictureReadings {

    /** Long enough to answer the questions of a big plan. */
    static final Duration KEEP = Duration.ofHours(2);

    private record Kept(UUID home, PlanPictureReader.Outcome outcome, Instant until) {
    }

    private final Map<UUID, Kept> kept = new ConcurrentHashMap<>();
    private final Clock clock;

    PictureReadings() {
        this(Clock.systemUTC());
    }

    PictureReadings(Clock clock) {
        this.clock = clock;
    }

    UUID keep(UUID home, PlanPictureReader.Outcome outcome) {
        Instant now = clock.instant();
        kept.values().removeIf(k -> k.until().isBefore(now));
        UUID id = UUID.randomUUID();
        kept.put(id, new Kept(home, outcome, now.plus(KEEP)));
        return id;
    }

    Optional<PlanPictureReader.Outcome> get(UUID home, UUID id) {
        Kept k = id == null ? null : kept.get(id);
        if (k == null || !k.home().equals(home) || k.until().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(k.outcome());
    }

    void forget(UUID home, UUID id) {
        kept.computeIfPresent(id, (key, k) -> k.home().equals(home) ? null : k);
    }
}
