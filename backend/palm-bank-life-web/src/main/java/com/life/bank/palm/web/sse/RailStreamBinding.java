package com.life.bank.palm.web.sse;

import java.util.Objects;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** Session and authorized work selection of one browser EventSource. */
public final class RailStreamBinding {
    final int project;
    final int section;
    final UUID stream;
    private final String session;
    private final BooleanSupplier authorized;

    public RailStreamBinding(int project, int section, UUID stream, String session, BooleanSupplier authorized) {
        this.project=project;
        this.section=section;
        this.stream=stream;
        this.session=session;
        this.authorized=authorized;
    }

    boolean matches(RailStreamBinding other) {
        return other != null && project==other.project && section==other.section && stream.equals(other.stream)
                && Objects.equals(session,other.session);
    }

    boolean valid() {
        try { return authorized.getAsBoolean(); }
        catch (RuntimeException unavailable) { return false; }
    }
}
