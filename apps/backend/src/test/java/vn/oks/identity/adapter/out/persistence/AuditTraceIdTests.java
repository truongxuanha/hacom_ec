package vn.oks.identity.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import vn.oks.TestcontainersConfiguration;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;
import vn.oks.shared.observability.TraceContext;

/**
 * On the whole application, because Spring Modulith may put a span around a call that crosses modules: the trace id
 * stored would then be one that no request ever had.
 */
@SpringBootTest
@ActiveProfiles("api")
@Import(TestcontainersConfiguration.class)
class AuditTraceIdTests {

    @Autowired
    private AuditRecorder audit;

    @Autowired
    private TraceContext traces;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private TransactionTemplate transaction;

    @Autowired
    private ObservationRegistry observations;

    @Test
    void outsideATraceTheTraceIdStaysEmpty() {
        assertThat(recordedTraceId()).isEmpty();
    }

    @Test
    void insideATraceTheRowCarriesItsId() {
        Observation.createNotStarted("test.audit", observations).observe(() -> {
            String current = traces.current().orElseThrow();

            assertThat(recordedTraceId()).contains(current);
        });
    }

    private Optional<String> recordedTraceId() {
        String entityId = UUID.randomUUID().toString();
        return Objects.requireNonNull(transaction.execute(status -> {
            status.setRollbackOnly();
            audit.record(new AuditEntry("test.traced", "test", entityId, null));
            return Optional.ofNullable(dsl.select(AUDIT_LOG.TRACE_ID)
                    .from(AUDIT_LOG)
                    .where(AUDIT_LOG.ENTITY_ID.eq(entityId))
                    .fetchSingle(AUDIT_LOG.TRACE_ID));
        }));
    }
}
