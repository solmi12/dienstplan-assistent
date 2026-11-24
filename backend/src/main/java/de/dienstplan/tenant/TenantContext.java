package de.dienstplan.tenant;

import java.util.Optional;
import java.util.UUID;

/** The home of the current request (one thread = one request). Set and cleared by {@link TenantFilter}. */
public final class TenantContext {

    private static final ThreadLocal<UUID> HOME = new ThreadLocal<>();

    public static Optional<UUID> currentHome() {
        return Optional.ofNullable(HOME.get());
    }

    static void set(UUID homeId) {
        HOME.set(homeId);
    }

    static void clear() {
        HOME.remove();
    }

    private TenantContext() {
    }
}
