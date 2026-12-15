package de.dienstplan.importer;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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

    /** rejected: codes whose legend suggestion the PDL rejected (lower case), not suggested again. */
    private record Kept(UUID home, PlanPictureReader.Outcome outcome, Instant until, Set<String> rejected) {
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
        kept.put(id, new Kept(home, outcome, now.plus(KEEP), ConcurrentHashMap.newKeySet()));
        return id;
    }

    Optional<PlanPictureReader.Outcome> get(UUID home, UUID id) {
        return kept(home, id).map(Kept::outcome);
    }

    /** The codes whose legend suggestion the PDL rejected for this reading (lower case). */
    Set<String> rejected(UUID home, UUID id) {
        return kept(home, id).map(k -> Set.copyOf(k.rejected())).orElse(Set.of());
    }

    /** Remembers rejected legend suggestions; false if the reading is gone. */
    boolean reject(UUID home, UUID id, Collection<String> codes) {
        Optional<Kept> k = kept(home, id);
        k.ifPresent(kept -> codes.forEach(c -> kept.rejected().add(c.strip().toLowerCase(Locale.GERMAN))));
        return k.isPresent();
    }

    private Optional<Kept> kept(UUID home, UUID id) {
        Kept k = id == null ? null : kept.get(id);
        if (k == null || !k.home().equals(home) || k.until().isBefore(clock.instant())) {
            return Optional.empty();
        }
        return Optional.of(k);
    }

    void forget(UUID home, UUID id) {
        kept.computeIfPresent(id, (key, k) -> k.home().equals(home) ? null : k);
    }
}
