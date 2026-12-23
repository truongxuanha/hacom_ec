package vn.oks.platform.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import vn.oks.TestcontainersConfiguration;

@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class JooqConfigurationTests {

    @Autowired
    private DSLContext dsl;

    @Test
    void usesPostgresDialect() {
        assertThat(dsl.dialect()).isEqualTo(SQLDialect.POSTGRES);
    }

    @Test
    void rendersSchemaNames() {
        assertThat(dsl.settings().isRenderSchema()).isTrue();
    }
}
