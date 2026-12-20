package de.dienstplan.importer;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import de.dienstplan.AdminDb;
import de.dienstplan.TestcontainersConfiguration;

/**
 * Photos / PDF read by the agents (the default reader), on a real PostgreSQL. The AI is a mock that answers per
 * agent with fake data (invented person and codes); the home starts without shift codes, so every code comes from
 * the document's legend.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AgentImportApiTest {

    static final UUID PDL_A = UUID.fromString("e0000000-0000-4000-8000-0000000007a1");
    static final UUID PDL_B = UUID.fromString("e0000000-0000-4000-8000-0000000007b1");

    @Autowired
    MockMvc mvc;

    @Autowired
    AdminDb admin;

    @MockitoBean
    PlanVision vision;

    JdbcTemplate db;
    UUID homeA;
    UUID homeB;

    @BeforeEach
    void homes() {
        db = admin.jdbc();
        homeA = db.queryForObject("INSERT INTO home (name) VALUES ('Agenten Haus A') RETURNING id", UUID.class);
        homeB = db.queryForObject("INSERT INTO home (name) VALUES ('Agenten Haus B') RETURNING id", UUID.class);
        db.update("INSERT INTO app_user (home_id, keycloak_id, role) VALUES (?, ?, 'PDL'), (?, ?, 'PDL')",
                homeA, PDL_A, homeB, PDL_B);
        db.update("INSERT INTO employee (home_id, name, staff_group) VALUES (?, 'Test, Anna', 'FACHKRAFT')", homeA);
    }

    @AfterEach
    void cleanUp() {
        reset(vision);
        for (String table : new String[] {"audit_log", "import_layout", "preference", "rule", "month_balance", "assignment",
                "schedule", "contract", "employee_building", "employee", "shift_code", "building", "app_user"}) {
            db.update("DELETE FROM " + table + " WHERE home_id IN (?, ?)", homeA, homeB);
        }
        db.update("DELETE FROM home WHERE id IN (?, ?)", homeA, homeB);
    }

    @Test
    void theAgentsReadThePlanOnceAndTheLegendCodesBecomeSuggestions() throws Exception {
        when(vision.read(eq("legend"), any(), anyString(), anyMap())).thenReturn(AgentPlanReaderTest.LEGEND);
        when(vision.read(eq("people"), any(), anyString(), anyMap())).thenReturn(AgentPlanReaderTest.PEOPLE);
        when(vision.read(eq("grid"), any(), anyString(), anyMap()))
                .thenReturn(AgentPlanReaderTest.GRID.formatted("\"2027-02\"", AgentPlanReaderTest.FULL_DAYS));

        String readingId = field(mvc.perform(as(PDL_A, multipart("/api/imports/preview")
                        .file(picture("seite1.jpg")).file(picture("seite2.jpg"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-02"))
                .andExpect(jsonPath("$.people[0].name").value("Test, Anna"))
                .andExpect(jsonPath("$.people[0].match").value("KNOWN"))
                .andExpect(jsonPath("$.people[0].days[0].code").value("T1"))
                .andExpect(jsonPath("$.codeSuggestions[*].code", hasItems("T1", "UX")))
                .andExpect(jsonPath("$.codeSuggestions[?(@.code == 'UX')].kind", hasItem("HOLIDAY"))), "$.readingId");

        // the same reading again (e.g. after answering a question): no new AI call
        mvc.perform(as(PDL_A, multipart("/api/imports/preview").param("readingId", readingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2027-02"));
        verify(vision, times(1)).read(eq("legend"), any(), anyString(), anyMap());
        verify(vision, times(1)).read(eq("people"), any(), anyString(), anyMap());
        verify(vision, times(1)).read(eq("grid"), any(), anyString(), anyMap()); // everything fits: no re-read

        // another home cannot use the reading
        mvc.perform(as(PDL_B, multipart("/api/imports/preview").param("readingId", readingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("readingId"));
    }

    @Test
    void aRowThatStillDoesNotFitIsShownAsCheckMe() throws Exception {
        String wrong = AgentPlanReaderTest.GRID.formatted("\"2027-02\"", AgentPlanReaderTest.MISSING_DAY);
        when(vision.read(eq("legend"), any(), anyString(), anyMap())).thenReturn(AgentPlanReaderTest.LEGEND);
        when(vision.read(eq("people"), any(), anyString(), anyMap())).thenReturn(AgentPlanReaderTest.PEOPLE);
        when(vision.read(eq("grid"), any(), anyString(), anyMap())).thenReturn(wrong);

        mvc.perform(as(PDL_A, multipart("/api/imports/preview").file(picture("plan.jpg"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.problems[*].message",
                        hasItem("Bitte prüfen – Test, Anna: Ist 15,00 gedruckt, die Dienstcodes ergeben 7,50")));
        verify(vision, times(2)).read(eq("grid"), any(), anyString(), anyMap()); // read again once, not more
    }

    private static MockMultipartFile picture(String name) {
        return new MockMultipartFile("file", name, "image/jpeg", new byte[] {1, 2, 3});
    }

    private static String field(ResultActions answer, String path) throws Exception {
        return com.jayway.jsonpath.JsonPath.read(answer.andReturn().getResponse().getContentAsString(), path);
    }

    private static MockMultipartHttpServletRequestBuilder as(UUID user, MockMultipartHttpServletRequestBuilder request) {
        return request.with(jwt().jwt(j -> j.subject(user.toString())).authorities(new SimpleGrantedAuthority("ROLE_PDL")));
    }
}
