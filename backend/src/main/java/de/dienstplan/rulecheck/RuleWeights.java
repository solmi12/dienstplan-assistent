package de.dienstplan.rulecheck;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import de.dienstplan.rules.Violation;

/**
 * The weights (1–5) the PDL set for soft rules, as valid on a day. Without a weight (e.g. IDEAL_STAFF
 * before the PDL set one) the answer is null: the weight is never guessed.
 */
public final class RuleWeights {

    /** A soft rule the PDL added from a template: for everybody (employeeId null) or one person. */
    record TemplateWeight(String template, UUID employeeId, int weight) {
    }

    private final Map<String, Integer> catalogue;
    private final List<TemplateWeight> templates;

    RuleWeights(Map<String, Integer> catalogue, List<TemplateWeight> templates) {
        this.catalogue = Map.copyOf(catalogue);
        this.templates = List.copyOf(templates);
    }

    /** No weights set (tests, or a home without settings). */
    public static RuleWeights none() {
        return new RuleWeights(Map.of(), List.of());
    }

    /**
     * Weight of a soft violation, or null if the PDL set none. A template violation names only its
     * template: if several soft rules of that template apply to the person, the highest weight counts.
     */
    public Integer weightOf(Violation v) {
        Integer own = catalogue.get(v.rule());
        if (own != null) {
            return own;
        }
        return templates.stream()
                .filter(t -> t.template().equals(v.rule()) && (t.employeeId() == null || t.employeeId().equals(v.employeeId())))
                .map(TemplateWeight::weight).max(Integer::compare).orElse(null);
    }
}
