package de.dienstplan.importer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import de.dienstplan.importer.NameMatcher.Kind;
import de.dienstplan.importer.NameMatcher.Known;

/** All names are invented. */
class NameMatcherTest {

    private static final Known ANNA = new Known(UUID.randomUUID(), "Müller, Anna", true);
    private static final Known TOM = new Known(UUID.randomUUID(), "Beispiel, Thomas", false);

    private final NameMatcher matcher = new NameMatcher(List.of(ANNA, TOM));

    @Test
    void sameNameIgnoringCaseAndSpaces() {
        assertThat(matcher.match("  müller,anna ").kind()).isEqualTo(Kind.SAME);
        assertThat(matcher.match("Müller, Anna").candidates()).containsExactly(ANNA);
        assertThat(matcher.match("Beispiel, Thomas").candidates()).containsExactly(TOM); // inactive too
    }

    @Test
    void umlautsWrittenDifferentlyAreOnlySimilar() {
        assertThat(matcher.match("Mueller, Anna").kind()).isEqualTo(Kind.SIMILAR);
        assertThat(matcher.match("Muller, Anna").candidates()).containsExactly(ANNA);
    }

    @Test
    void swappedFirstAndLastNameIsSimilar() {
        assertThat(matcher.match("Anna Müller").kind()).isEqualTo(Kind.SIMILAR);
    }

    @Test
    void typingErrorInALongNameIsSimilar() {
        assertThat(matcher.match("Beispiel, Tomas").kind()).isEqualTo(Kind.SIMILAR);
        assertThat(matcher.match("Bieispel, Thomaas").kind()).isEqualTo(Kind.NEW); // too far off
    }

    @Test
    void shortNamesNeedToFoldTheSame() {
        NameMatcher shortNames = new NameMatcher(List.of(new Known(UUID.randomUUID(), "Ott, Li", true)));
        assertThat(shortNames.match("Ott, Lu").kind()).isEqualTo(Kind.NEW);
    }

    @Test
    void sameNameTwiceInTheAppIsSimilarWithBoth() {
        Known other = new Known(UUID.randomUUID(), "Müller, Anna", true);
        NameMatcher twice = new NameMatcher(List.of(ANNA, other));

        assertThat(twice.match("Müller, Anna").kind()).isEqualTo(Kind.SIMILAR);
        assertThat(twice.match("Müller, Anna").candidates()).containsExactly(ANNA, other);
    }

    @Test
    void unknownNameIsNew() {
        assertThat(matcher.match("Erfunden, Erika").kind()).isEqualTo(Kind.NEW);
        assertThat(matcher.match("Erfunden, Erika").candidates()).isEmpty();
    }
}
