package de.dienstplan.web;

import java.util.List;

/**
 * Like {@link FieldProblemException}, but for several fields at once (e.g. every unanswered question of an
 * import), so a form can show all messages in one go. detail = the messages joined with "; ".
 */
public class FieldProblemsException extends RuntimeException {

    /** @param field the JSON path or key, e.g. "person:14.group" */
    public record Problem(String field, String message) {
    }

    private final List<Problem> problems;

    public FieldProblemsException(List<Problem> problems) {
        super(String.join("; ", problems.stream().map(Problem::message).distinct().toList()));
        if (problems.isEmpty()) {
            throw new IllegalArgumentException("no problems");
        }
        this.problems = List.copyOf(problems);
    }

    public List<Problem> problems() {
        return problems;
    }
}
