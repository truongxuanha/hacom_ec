package vn.oks.identity.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static vn.oks.identity.adapter.out.persistence.IdentityPersistenceTest.NOW;
import static vn.oks.jooq.identity.Tables.AUDIT_LOG;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.firewall.StrictHttpFirewall;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.jooq.identity.tables.records.AuditLogRecord;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;

@IdentityPersistenceTest
class JooqAuditRecorderTests {

    /** Rows other tests committed stay in the table, so each test looks for its own. */
    private final String entityId = UUID.randomUUID().toString();

    @Autowired
    private AuditRecorder audit;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private JsonMapper json;

    @AfterEach
    void forgetTheRequest() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void recordsSystemActorWithoutAuthentication() {
        Map<String, @Nullable Object> changes = new LinkedHashMap<>();
        changes.put("before", null);
        changes.put("after", Map.of("roles", List.of("SALES")));

        audit.record(new AuditEntry("user.roles-changed", "user", entityId, changes));

        AuditLogRecord row = row();
        assertThat(row.getActorType()).isEqualTo("SYSTEM");
        assertThat(row.getActorId()).isNull();
        assertThat(row.getAction()).isEqualTo("user.roles-changed");
        assertThat(row.getEntityType()).isEqualTo("user");
        assertThat(row.getOccurredAt().toInstant()).isEqualTo(NOW);
        assertThat(json.readValue(row.getChanges().data(), Map.class)).isEqualTo(changes);
        assertThat(row.getIp()).isNull();
        assertThat(row.getUserAgent()).isNull();
        assertThat(row.getTraceId()).isNull();
    }

    @Test
    void recordsUserActorFromSecurityContext() {
        UUID userId = UUID.randomUUID();
        signIn(new TestingAuthenticationToken(userId.toString(), "n/a", "ROLE_ADMINISTRATOR"));

        audit.record(entry());

        assertThat(row().getActorType()).isEqualTo("USER");
        assertThat(row().getActorId()).isEqualTo(userId);
    }

    @Test
    void anAnonymousRequestIsNotAUser() {
        signIn(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));

        audit.record(entry());

        assertThat(row().getActorType()).isEqualTo("SYSTEM");
    }

    @Test
    void anUnauthenticatedTokenIsNotAUser() {
        signIn(new TestingAuthenticationToken(UUID.randomUUID().toString(), "n/a"));

        audit.record(entry());

        assertThat(row().getActorType()).isEqualTo("SYSTEM");
    }

    @Test
    void refusesToRecordASignedInNameThatIsNotAUserId() {
        // Writing it as the system would lose who did it.
        signIn(new TestingAuthenticationToken("someone", "n/a", "ROLE_ADMINISTRATOR"));

        assertThatThrownBy(() -> audit.record(entry())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recordAsTakesTheActorItIsGivenAndNotTheSignedInOne() {
        signIn(new TestingAuthenticationToken(UUID.randomUUID().toString(), "n/a", "ROLE_ADMINISTRATOR"));
        UUID actor = UUID.randomUUID();

        audit.recordAs(actor, entry());

        assertThat(row().getActorId()).isEqualTo(actor);
        assertThat(row().getActorType()).isEqualTo("USER");
    }

    @Test
    void recordAsNobodyIsTheSystem() {
        signIn(new TestingAuthenticationToken(UUID.randomUUID().toString(), "n/a", "ROLE_ADMINISTRATOR"));

        audit.recordAs(null, entry());

        assertThat(row().getActorId()).isNull();
        assertThat(row().getActorType()).isEqualTo("SYSTEM");
    }

    @Test
    void recordsWhereTheRequestCameFrom() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.7");
        // The header is whatever the client sends: only a bounded part of it is kept.
        request.addHeader("User-Agent", "a".repeat(512) + "b".repeat(100));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        audit.record(entry());

        assertThat(row().getIp()).isEqualTo("203.0.113.7");
        assertThat(row().getUserAgent()).isEqualTo("a".repeat(512));
    }

    /** The firewall refuses to hand out a header with control characters; the action must be recorded all the same. */
    @Test
    void anUnreadableUserAgentDoesNotStopTheRecord() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        request.setRemoteAddr("203.0.113.7");
        // How the UTF-8 bytes of a Vietnamese letter arrive, since Tomcat reads headers as ISO-8859-1.
        request.addHeader("User-Agent", "client-\u00c4\u0091");
        RequestContextHolder.setRequestAttributes(
                new ServletRequestAttributes(new StrictHttpFirewall().getFirewalledRequest(request)));

        audit.record(entry());

        assertThat(row().getUserAgent()).isNull();
        assertThat(row().getIp()).isEqualTo("203.0.113.7");
    }

    @Test
    void entityIdAndChangesAreOptional() {
        UUID actor = UUID.randomUUID();

        audit.recordAs(actor, new AuditEntry("session.ended", "session", null, null));

        AuditLogRecord row =
                dsl.selectFrom(AUDIT_LOG).where(AUDIT_LOG.ACTOR_ID.eq(actor)).fetchSingle();
        assertThat(row.getEntityId()).isNull();
        assertThat(row.getChanges()).isNull();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recordsOnlyInTheTransactionOfTheAction() {
        assertThatThrownBy(() -> audit.record(entry())).isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> audit.recordAs(null, entry())).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void theApplicationCannotRewriteTheTrail() {
        assertThatThrownBy(() -> dsl.update(AUDIT_LOG)
                        .set(AUDIT_LOG.ACTION, "nothing.happened")
                        .execute())
                .hasMessageContaining("permission denied");
        assertThatThrownBy(() -> dsl.deleteFrom(AUDIT_LOG).execute()).hasMessageContaining("permission denied");
    }

    /** A client can put U+0000 in what gets audited, and neither text nor jsonb can hold it. */
    @Test
    void aNulCharacterDoesNotStopTheRecord() {
        Map<String, @Nullable Object> changes = new LinkedHashMap<>();
        // A NUL in a key and in a nested value, the six characters that only look like one, and a backslash before one.
        changes.put("na\0me", List.of("a\0b", "\\u0000", "\\\0"));

        audit.record(new AuditEntry("user.sign-in-failed", "user", entityId + "\0", changes));

        AuditLogRecord row = dsl.selectFrom(AUDIT_LOG)
                .where(AUDIT_LOG.ENTITY_ID.eq(entityId + "\uFFFD"))
                .fetchSingle();
        assertThat(json.readValue(row.getChanges().data(), Map.class))
                .isEqualTo(Map.of("na\uFFFDme", List.of("a\uFFFDb", "\\u0000", "\\\uFFFD")));
    }

    private AuditEntry entry() {
        return new AuditEntry("user.signed-in", "user", entityId, null);
    }

    private AuditLogRecord row() {
        return dsl.selectFrom(AUDIT_LOG).where(AUDIT_LOG.ENTITY_ID.eq(entityId)).fetchSingle();
    }

    private static void signIn(Authentication authentication) {
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
