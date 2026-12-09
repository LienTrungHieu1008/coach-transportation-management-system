package vn.edu.team11.coach.trip.api;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.application.RouteStopManagementService;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.StopInput;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AdminRouteStopIT {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired RouteStopManagementService service;

    @Test
    void adminCreatesSeparateStopsThenOrderedRoute() throws Exception {
        UUID a = UUID.fromString(mvc.perform(post("/api/v1/admin/stops")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("application/json").content("{\"name\":\"A\",\"address\":\"A street\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.everUsed").value(false))
                .andReturn().getResponse().getHeader("Location").replace("/api/v1/admin/stops/", ""));
        UUID b = UUID.fromString(mvc.perform(post("/api/v1/admin/stops")
                        .with(user("admin").roles("ADMINISTRATOR")).with(csrf())
                        .contentType("application/json").content("{\"name\":\"B\",\"address\":\"B street\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location")
                .replace("/api/v1/admin/stops/", ""));
        String code = "A02-" + UUID.randomUUID();
        String body = "{\"code\":\"" + code + "\",\"name\":\"A to B\",\"stopIds\":[\"" + a + "\",\"" + b + "\"]}";
        mvc.perform(post("/api/v1/admin/routes").with(user("admin").roles("ADMINISTRATOR"))
                        .with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.stops[0].id").value(a.toString()))
                .andExpect(jsonPath("$.stops[0].order").value(0))
                .andExpect(jsonPath("$.stops[1].order").value(1));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route WHERE route_code = ?", Long.class, code)).isEqualTo(1);
    }

    @Test
    void invalidRouteDoesNotPersistAndUnauthorizedUsersCannotReadOrWrite() throws Exception {
        String code = "A02-" + UUID.randomUUID();
        mvc.perform(post("/api/v1/admin/routes").with(user("admin").roles("ADMINISTRATOR"))
                        .with(csrf()).contentType("application/json")
                        .content("{\"code\":\"" + code + "\",\"name\":\"X\",\"stopIds\":[]}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.code").value("INVALID_STOPIDS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM route WHERE route_code = ?", Long.class, code)).isZero();
        mvc.perform(get("/api/v1/admin/routes")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/admin/routes").with(user("admin").roles("ADMINISTRATOR")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/stops").with(user("admin").roles("ADMINISTRATOR")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/admin/routes").with(user("staff").roles("STAFF")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/routes").with(user("passenger").roles("PASSENGER")))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/stops").with(user("staff").roles("STAFF")).with(csrf())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/stops").with(user("passenger").roles("PASSENGER")).with(csrf())
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/routes").with(user("admin").roles("ADMINISTRATOR"))
                        .contentType("application/json").content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/stops")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/trips")).andExpect(status().isBadRequest());
    }

    @Test
    void duplicateCodeReturnsConflictEnvelope() throws Exception {
        UUID a = service.createStop(new StopInput("A", "Address A", true)).id();
        UUID b = service.createStop(new StopInput("B", "Address B", true)).id();
        String code = "A02-" + UUID.randomUUID();
        String body = "{\"code\":\"" + code + "\",\"name\":\"Route\",\"stopIds\":[\"" + a + "\",\"" + b + "\"]}";
        mvc.perform(post("/api/v1/admin/routes").with(user("admin").roles("ADMINISTRATOR"))
                .with(csrf()).contentType("application/json").content(body)).andExpect(status().isCreated());
        mvc.perform(post("/api/v1/admin/routes").with(user("admin").roles("ADMINISTRATOR"))
                .with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ROUTE_CODE_CONFLICT"));
    }
}
