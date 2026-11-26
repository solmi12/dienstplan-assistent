package de.dienstplan.employees;

/**
 * ONLY = "kann nur" (hard once confirmed, checked by the rule check).
 * LIKES = "lieber" (soft; not in the rule check, used by the planner later).
 */
public enum PreferenceType {
    ONLY("can_only"), LIKES("likes");

    /** Entity name in the audit log. */
    final String auditEntity;

    PreferenceType(String auditEntity) {
        this.auditEntity = auditEntity;
    }
}
