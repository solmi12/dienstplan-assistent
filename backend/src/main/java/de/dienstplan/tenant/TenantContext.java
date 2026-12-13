package de.dienstplan.tenant;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The home of the current request (one thread = one request). Set and cleared by {@link TenantFilter}; a background
 * job sets it with {@link #callAs}.
 */
public final class TenantContext {

    private static final ThreadLocal<UUID> HOME = new ThreadLocal<>();

    public static Optional<UUID> currentHome() {
        return Optional.ofNullable(HOME.get());
    }

    /**
     * Runs work for a home outside a request (a background job): the home is set for the work and the thread's
     * previous home is put back afterwards, so row-level security filters every query of the work.
     */
    public static <T> T callAs(UUID homeId, Supplier<T> work) {
        UUID before = HOME.get();
        HOME.set(homeId);
        try {
            return work.get();
        } finally {
            if (before == null) {
                HOME.remove();
            } else {
                HOME.set(before);
            }
        }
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
