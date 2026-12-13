package de.dienstplan.planner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * POST /api/schedules/{month}/generate on a real PostgreSQL. Invented home: three Fachkräfte, Früh needs one
 * Fachkraft a day (TEST VALUE). January 2027 is imported (F6 = the Fachkräfte's Früh code); March 2027 is
 * opened in the app with Urlaub for Anna on 01.03.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class PlannerApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009a1");
    static final UUID WBL_A = UUID.fromString("e0000000-0000-4000-8000-0000000009a2");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    JdbcTemplate db;
    UUID homeA;
    UUID altbau;
    UUID anna;
    UUID f6;
    UUID march;

    @BeforeEach
    void setUp() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Planer Haus A') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'WBL')", homeA, PDL_A, homeA, WBL_A);
        altbau = db.queryForObject("INSERT INTO building (home_id, code, name) VALUES (?, 'AB', 'Altbau') RETURNING id", UUID.class, homeA);
        String person = "INSERT INTO employee (home_id, name, staff_group, home_building_id) VALUES (?, ?, 'FACHKRAFT', ?) RETURNING id";
        anna = db.queryForObject(person, UUID.class, homeA, "Test, Anna", altbau);
        UUID berta = db.queryForObject(person, UUID.class, homeA, "Test, Berta", altbau);
        db.queryForObject(person, UUID.class, homeA, "Test, Carla", altbau);
        String code = """
                INSERT INTO shift_code (home_id, code, label, category, kind, start_time, end_time, hours,
                                        counts_for_care, locked, blocks_day, active, valid_from)
                VALUES (?, ?, ?, ?, 'MAIN', ?::time, ?::time, ?::numeric, ?, ?, ?, true, DATE '2000-01-01') RETURNING id""";
        f6 = db.queryForObject(code, UUID.class, homeA, "F6", "Frühdienst", "FRUEH", "06:15", "13:45", "7.00", true, false, false);
        UUID ur = db.queryForObject(code, UUID.class, homeA, "UR", "Urlaub (GW)", "ABWESEND", "08:00", "08:00", null, false, true, true);
        db.update("""
                INSERT INTO requirement (home_id, building_id, category, min_fachkraft, min_helfer, valid_from)
                VALUES (?, ?, 'FRUEH', 1, 0, DATE '2000-01-01')""", homeA, altbau);

        UUID january = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-01-01', 'CHOSEN') RETURNING id",
                UUID.class, homeA);
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, DATE '2027-01-04', ?, ?, false, 'IMPORT')""", homeA, january, berta, f6, altbau);
        march = db.queryForObject("INSERT INTO schedule (home_id, month, status) VALUES (?, DATE '2027-03-01', 'PLANNING') RETURNING id",
                UUID.class, homeA);
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, locked, source)
                VALUES (?, ?, ?, DATE '2027-03-01', ?, true, 'MANUAL')""", homeA, march, anna, ur);
    }

    @AfterEach
    void cleanUp() {
        for (String table : new String[] {"audit_log", "rule", "preference", "assignment", "schedule", "requirement", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id = ?", homeA);
        }
        db.update("DELETE FROM home WHERE id = ?", homeA);
    }

    @Test
    void fillsTheMonthAsASuggestionAndLeavesThePlanAlone() throws Exception {
        generate("2027-03")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-03"))
                .andExpect(jsonPath("$.status").value("SUGGESTION"))
                .andExpect(jsonPath("$.score.hard").value(0))
                .andExpect(jsonPath("$.score.ask").value(0))
                .andExpect(jsonPath("$.ruleCheck.hardCount").value(0))
                .andExpect(jsonPath("$.openSlots", hasSize(0)))
                .andExpect(jsonPath("$.generated", hasSize(31)))
                .andExpect(jsonPath("$.generated[0].date").value("2027-03-01"))
                .andExpect(jsonPath("$.generated[0].code").value("F6"))
                .andExpect(jsonPath("$.generated[0].shiftCodeId").value(f6.toString()))
                .andExpect(jsonPath("$.generated[0].stationCode").value("AB"))
                .andExpect(jsonPath("$.generated[0].start").value("06:15"))
                .andExpect(jsonPath("$.generated[0].hours").value("7.00"))
                .andExpect(jsonPath("$.generated[0].assignmentId").isNotEmpty())
                // Anna has Urlaub on 01.03.: somebody else
                .andExpect(jsonPath("$.generated[0].name").value(org.hamcrest.Matchers.not("Test, Anna")))
                // three people, one place a day: three different plans, the best first and repeated at the top
                .andExpect(jsonPath("$.variants", hasSize(3)))
                .andExpect(jsonPath("$.variants[0].variant").value(1))
                .andExpect(jsonPath("$.variants[2].variant").value(3))
                .andExpect(jsonPath("$.variants[0].suggestionId").value(org.hamcrest.Matchers.notNullValue()))
                .andExpect(jsonPath("$.variants[1].generated", hasSize(31)))
                .andExpect(jsonPath("$.variants[1].score.hard").value(0));

        // the month's plan: still only Anna's Urlaub
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE schedule_id = ?", Integer.class, march)).isEqualTo(1);
        assertThat(db.queryForObject("SELECT status FROM schedule WHERE id = ?", String.class, march)).isEqualTo("PLANNING");
        // the suggestion: a copy of the Urlaub plus 31 new entries
        assertThat(db.queryForList("SELECT variant FROM schedule WHERE home_id = ? AND status = 'SUGGESTION' ORDER BY variant",
                Integer.class, homeA)).containsExactly(1, 2, 3);
        UUID suggestion = db.queryForObject("SELECT id FROM schedule WHERE home_id = ? AND status = 'SUGGESTION' AND variant = 1",
                UUID.class, homeA);
        // the variants differ: variant 2 puts other people on most days
        assertThat(db.queryForObject("""
                SELECT count(*) FROM assignment a JOIN assignment b ON b.employee_id = a.employee_id AND b.date = a.date
                WHERE a.schedule_id = ? AND a.source = 'SOLVER' AND b.source = 'SOLVER'
                  AND b.schedule_id = (SELECT id FROM schedule WHERE home_id = ? AND status = 'SUGGESTION' AND variant = 2)""",
                Integer.class, suggestion, homeA)).isLessThan(31);
        assertThat(db.queryForList("SELECT source FROM assignment WHERE schedule_id = ? ORDER BY source", String.class, suggestion))
                .containsOnly("MANUAL", "SOLVER").hasSize(32);
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'GENERATE'", Integer.class, homeA))
                .isEqualTo(1);

        // again: the old suggestions are replaced
        generate("2027-03").andExpect(status().isOk());
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", Integer.class, homeA))
                .isEqualTo(3);
    }

    @Test
    void confirmedLieberKeepsPeopleOffOtherShifts() throws Exception {
        String likes = "INSERT INTO preference (home_id, employee_id, type, value, strength, confirmed) "
                + "SELECT home_id, id, 'LIKES', 'SPAET', 'SOFT', ? FROM employee WHERE home_id = ? AND name = ?";
        db.update(likes, true, homeA, "Test, Anna");
        db.update(likes, true, homeA, "Test, Berta");
        db.update(likes, false, homeA, "Test, Carla"); // only a suggestion: does not count

        // Anna and Berta prefer Spät: the Früh places go to Carla, except one weekend she must have free (WEEKENDS is
        // hard, a wish is soft): those 2 days go to Anna or Berta, marked, weight 1 each (no weight set)
        generate("2027-03")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.score.hard").value(0))
                .andExpect(jsonPath("$.score.soft").value(2))
                .andExpect(jsonPath("$.generated", hasSize(31)))
                .andExpect(jsonPath("$.generated[?(@.name == 'Test, Carla')]", hasSize(29)))
                .andExpect(jsonPath("$.generated[?(@.againstLikes == true)]", hasSize(2)))
                .andExpect(jsonPath("$.generated[?(@.againstLikes == true)].name",
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.not("Test, Carla"))))
                .andExpect(jsonPath("$.ruleCheck.violations[?(@.rule == 'LIKES')]", hasSize(0)));

        // the PDL turns LIKES off: "lieber" is ignored, entries are no longer marked
        db.update("INSERT INTO rule (home_id, type, strength, weight, valid_from, active) VALUES (?, 'LIKES', 'SOFT', 1, DATE '2027-01-01', false)",
                homeA);
        generate("2027-03")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generated[*].againstLikes", org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is(false))))
                .andExpect(jsonPath("$.variants[*].generated[*].name", org.hamcrest.Matchers.hasItem("Test, Anna")));
    }

    @Test
    void monthWithoutPlanOrWithoutImportedCodeIsNamed() throws Exception {
        generate("2027-04").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für April 2027 gibt es keinen Plan"));
        generate("April").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("month"));

        // the only imported Früh was Berta's: without her group no Fachkraft worked Früh
        db.update("UPDATE employee SET staff_group = NULL WHERE home_id = ? AND name = 'Test, Berta'", homeA);
        generate("2027-03").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Für Früh (Fachkraft) ist kein Dienstcode bekannt – in den importierten "
                        + "Monaten hat keine Fachkraft Früh gearbeitet (1 Person ohne Gruppe: bitte Gruppe festlegen)"));

        db.update("DELETE FROM assignment WHERE home_id = ? AND source = 'IMPORT'", homeA);
        generate("2027-03").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("Für Früh (Fachkraft) ist kein Dienstcode bekannt – bitte zuerst einen Monat importieren"));
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", Integer.class, homeA)).isZero();
    }

    @Test
    void onlyThePdlGeneratesAndAccepts() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/schedules/2027-03/generate"))).andExpect(status().isForbidden());
        mvc.perform(as(WBL_A, "WBL", post("/api/schedules/2027-03/suggestion/accept"))).andExpect(status().isForbidden());
    }

    @Test
    void acceptPutsTheNewEntriesIntoThePlanAndRemovesTheSuggestion() throws Exception {
        accept("2027-03").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Für März 2027 gibt es keinen Vorschlag – bitte zuerst „Plan vorschlagen“"));
        generate("2027-03").andExpect(status().isOk());

        UUID second = db.queryForObject("SELECT id FROM schedule WHERE home_id = ? AND status = 'SUGGESTION' AND variant = 2",
                UUID.class, homeA);
        List<String> secondEntries = db.queryForList("""
                SELECT employee_id || ' ' || date FROM assignment WHERE schedule_id = ? AND source = 'SOLVER' ORDER BY 1""",
                String.class, second);
        mvc.perform(as(PDL_A, "PDL", post("/api/schedules/2027-03/suggestion/accept").param("variant", "4")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("variant"));

        mvc.perform(as(PDL_A, "PDL", post("/api/schedules/2027-03/suggestion/accept").param("variant", "2")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-03"))
                .andExpect(jsonPath("$.variant").value(2))
                .andExpect(jsonPath("$.accepted").value(31));
        // exactly variant 2 went into the plan
        assertThat(db.queryForList("""
                SELECT employee_id || ' ' || date FROM assignment WHERE schedule_id = ? AND source = 'SOLVER' ORDER BY 1""",
                String.class, march)).isEqualTo(secondEntries);

        // the plan: Anna's Urlaub unchanged plus the 31 new entries, not locked
        assertThat(db.queryForList("SELECT source FROM assignment WHERE schedule_id = ?", String.class, march))
                .hasSize(32).filteredOn("SOLVER"::equals).hasSize(31);
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE schedule_id = ? AND source = 'SOLVER' AND locked",
                Integer.class, march)).isZero();
        assertThat(db.queryForObject("SELECT locked FROM assignment WHERE schedule_id = ? AND source = 'MANUAL'", Boolean.class, march))
                .isTrue();
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", Integer.class, homeA))
                .isZero();
        assertThat(db.queryForObject("SELECT count(*) FROM audit_log WHERE home_id = ? AND action = 'ACCEPT'", Integer.class, homeA))
                .isEqualTo(1);
        // nothing left to accept
        accept("2027-03").andExpect(status().isNotFound());
    }

    @Test
    void acceptRefusesWhenThePlanChangedOnADayTheSuggestionFills() throws Exception {
        generate("2027-03").andExpect(status().isOk());
        UUID suggestion = db.queryForObject("SELECT id FROM schedule WHERE home_id = ? AND status = 'SUGGESTION' AND variant = 1",
                UUID.class, homeA);
        // the PDL enters a shift for the person the suggestion put on 02.03.
        UUID person = db.queryForObject("SELECT employee_id FROM assignment WHERE schedule_id = ? AND date = DATE '2027-03-02'",
                UUID.class, suggestion);
        db.update("""
                INSERT INTO assignment (home_id, schedule_id, employee_id, date, shift_code_id, building_id, locked, source)
                VALUES (?, ?, ?, DATE '2027-03-02', ?, ?, false, 'MANUAL')""", homeA, march, person, f6, altbau);

        accept("2027-03").andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Der Plan wurde nach dem Vorschlag geändert – bitte „Plan vorschlagen“ neu starten"));
        // nothing changed: the plan keeps its 2 entries, the suggestion stays
        assertThat(db.queryForObject("SELECT count(*) FROM assignment WHERE schedule_id = ?", Integer.class, march)).isEqualTo(2);
        assertThat(db.queryForObject("SELECT count(*) FROM schedule WHERE home_id = ? AND status = 'SUGGESTION'", Integer.class, homeA))
                .isEqualTo(3);
    }

    @Test
    void backgroundJobShowsProgressThenTheSameAnswerAsGenerate() throws Exception {
        job("2027-03").andExpect(status().isNotFound());

        String jobId = field(startJob("2027-03")
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.month").value("2027-03"))
                .andExpect(jsonPath("$.status").value("RUNNING"))
                .andExpect(jsonPath("$.runs").value(3))
                .andExpect(jsonPath("$.result").doesNotExist()), "$.jobId");
        // a second click while it runs: the same job, nothing new started
        startJob("2027-03").andExpect(status().isOk()).andExpect(jsonPath("$.jobId").value(jobId));

        waitUntilFinished("2027-03")
                .andExpect(jsonPath("$.jobId").value(jobId))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.percent").value(100))
                .andExpect(jsonPath("$.error").doesNotExist())
                .andExpect(jsonPath("$.result.month").value("2027-03"))
                .andExpect(jsonPath("$.result.score.hard").value(0))
                .andExpect(jsonPath("$.result.generated", hasSize(31)))
                .andExpect(jsonPath("$.result.variants", hasSize(3)));
        assertThat(db.queryForList("SELECT variant FROM schedule WHERE home_id = ? AND status = 'SUGGESTION' ORDER BY variant",
                Integer.class, homeA)).containsExactly(1, 2, 3);
        // ran in the background with the PDL's home and login: the audit entry names the PDL
        assertThat(db.queryForObject("""
                SELECT u.keycloak_id FROM audit_log a JOIN app_user u ON u.id = a.user_id
                WHERE a.home_id = ? AND a.action = 'GENERATE'""", UUID.class, homeA)).isEqualTo(PDL_A);

        // finished: a new start is a new job
        String second = field(startJob("2027-03").andExpect(status().isAccepted()), "$.jobId");
        assertThat(second).isNotEqualTo(jobId);
        waitUntilFinished("2027-03").andExpect(jsonPath("$.status").value("DONE"));
    }

    @Test
    void backgroundJobGivesTheErrorTheDirectCallWouldGive() throws Exception {
        startJob("April").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("month"));
        startJob("2027-04").andExpect(status().isAccepted());
        waitUntilFinished("2027-04")
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error.status").value(404))
                .andExpect(jsonPath("$.error.detail").value("Für April 2027 gibt es keinen Plan"))
                .andExpect(jsonPath("$.result").doesNotExist());

        db.update("DELETE FROM assignment WHERE home_id = ? AND source = 'IMPORT'", homeA);
        startJob("2027-03").andExpect(status().isAccepted());
        waitUntilFinished("2027-03")
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.error.status").value(400))
                .andExpect(jsonPath("$.error.detail").value("Für Früh (Fachkraft) ist kein Dienstcode bekannt – bitte zuerst einen Monat importieren"));
    }

    @Test
    void onlyThePdlStartsOrReadsAJob() throws Exception {
        mvc.perform(as(WBL_A, "WBL", post("/api/schedules/2027-03/generate-job"))).andExpect(status().isForbidden());
        mvc.perform(as(WBL_A, "WBL", get("/api/schedules/2027-03/generate-job"))).andExpect(status().isForbidden());
    }

    private ResultActions startJob(String month) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/schedules/" + month + "/generate-job")));
    }

    private ResultActions job(String month) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", get("/api/schedules/" + month + "/generate-job")));
    }

    private static String field(ResultActions answer, String path) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(answer.andReturn().getResponse().getContentAsString(), path);
    }

    /** Asks every 200 ms like the page does, up to 2 minutes. */
    private ResultActions waitUntilFinished(String month) throws Exception {
        long until = System.currentTimeMillis() + 120_000;
        while (true) {
            ResultActions answer = job(month).andExpect(status().isOk());
            if (!"RUNNING".equals(field(answer, "$.status")) || System.currentTimeMillis() > until) {
                return answer;
            }
            Thread.sleep(200);
        }
    }

    private ResultActions accept(String month) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/schedules/" + month + "/suggestion/accept")));
    }

    private ResultActions generate(String month) throws Exception {
        return mvc.perform(as(PDL_A, "PDL", post("/api/schedules/" + month + "/generate")));
    }

    private static MockHttpServletRequestBuilder as(UUID user, String role, MockHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())).authorities(new SimpleGrantedAuthority("ROLE_" + role)));
    }
}
