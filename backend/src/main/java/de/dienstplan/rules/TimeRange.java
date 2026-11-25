package de.dienstplan.rules;

import java.time.LocalTime;

/** One time range of a shift as written in the legend, e.g. 06:45-10:45. End before start = next day. */
public record TimeRange(LocalTime start, LocalTime end) {

    public TimeRange {
        if (start == null || end == null) {
            throw new IllegalArgumentException("A time range needs a start and an end");
        }
    }
}
