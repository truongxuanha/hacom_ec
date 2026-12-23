package vn.oks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"api", "worker"})
@Import(TestcontainersConfiguration.class)
class OksApplicationTests {

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @Test
    void eventPublicationRegistryIsNotInstalled() {
        Integer outbox = jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'event_publication'", Integer.class);
        assertThat(outbox).isZero();
    }

    @Test
    void adminEndpointsRequireAuthentication() throws Exception {
        mvc.perform(get("/api/v1/admin/anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void unknownWriteEndpointsAreDenied() throws Exception {
        mvc.perform(post("/api/v1/anything")).andExpect(status().isForbidden());
    }

    @Test
    void publicReadEndpointsAreOpen() throws Exception {
        // No controller exists yet, so an open endpoint answers 404 instead of 401/403.
        mvc.perform(get("/api/v1/anything")).andExpect(status().isNotFound());
    }
}
