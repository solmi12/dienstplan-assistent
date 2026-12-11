package de.dienstplan.logins;

import org.springframework.stereotype.Component;

/**
 * For @PreAuthorize on plan changes: {@code hasRole('PDL') or (hasRole('WBL') and @planEditors.allowed())}.
 */
@Component("planEditors")
public class PlanEditors {

    private final LoginService logins;

    PlanEditors(LoginService logins) {
        this.logins = logins;
    }

    public boolean allowed() {
        return logins.currentUserCanEditPlan();
    }
}
