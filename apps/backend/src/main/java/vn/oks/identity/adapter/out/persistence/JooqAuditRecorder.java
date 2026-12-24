package vn.oks.identity.adapter.out.persistence;

import static vn.oks.jooq.identity.Tables.AUDIT_LOG;

import com.github.f4b6a3.uuid.UuidCreator;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import org.jspecify.annotations.Nullable;
import org.springframework.security.web.firewall.RequestRejectedException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;
import vn.oks.platform.persistence.CurrentActor;
import vn.oks.shared.audit.AuditEntry;
import vn.oks.shared.audit.AuditRecorder;
import vn.oks.shared.observability.TraceContext;

/** Writes {@code identity.audit_log}, adding what the caller does not pass: actor, request and trace. */
@Repository
class JooqAuditRecorder implements AuditRecorder {

    /** How much of the User-Agent header is kept: the client chooses what is in it. */
    private static final int MAX_USER_AGENT = 512;

    /**
     * U+0000 as JSON writes it: a backslash, {@code u0000}, and no other escaping backslash in front. Neither {@code text}
     * nor {@code jsonb} can hold the character, so it is stored as U+FFFD: an audit record must not fail because of what a
     * client sent.
     */
    private static final Pattern ESCAPED_NUL = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\\\u0000");

    private final DSLContext dsl;
    private final Clock clock;
    private final JsonMapper json;
    private final TraceContext traces;

    JooqAuditRecorder(DSLContext dsl, Clock clock, JsonMapper json, TraceContext traces) {
        this.dsl = dsl;
        this.clock = clock;
        this.json = json;
        this.traces = traces;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEntry entry) {
        write(CurrentActor.id(), entry);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordAs(@Nullable UUID actorId, AuditEntry entry) {
        write(actorId, entry);
    }

    private void write(@Nullable UUID actorId, AuditEntry entry) {
        Map<String, @Nullable Object> changes = entry.changes();
        HttpServletRequest request = currentRequest();
        dsl.insertInto(AUDIT_LOG)
                .set(AUDIT_LOG.ID, UuidCreator.getTimeOrderedEpoch())
                .set(AUDIT_LOG.OCCURRED_AT, clock.instant().atOffset(ZoneOffset.UTC))
                .set(AUDIT_LOG.ACTOR_ID, actorId)
                .set(AUDIT_LOG.ACTOR_TYPE, actorId == null ? "SYSTEM" : "USER")
                .set(AUDIT_LOG.ACTION, entry.action())
                .set(AUDIT_LOG.ENTITY_TYPE, entry.entityType())
                .set(AUDIT_LOG.ENTITY_ID, storable(entry.entityId()))
                .set(AUDIT_LOG.CHANGES, changes == null ? null : toJson(changes))
                // Behind the proxy this is the client's address: Tomcat takes it from a trusted X-Forwarded-For.
                .set(AUDIT_LOG.IP, request == null ? null : request.getRemoteAddr())
                .set(AUDIT_LOG.USER_AGENT, request == null ? null : userAgent(request))
                .set(AUDIT_LOG.TRACE_ID, traces.current().orElse(null))
                .execute();
    }

    private JSONB toJson(Map<String, @Nullable Object> changes) {
        String written = json.writeValueAsString(changes);
        return JSONB.valueOf(ESCAPED_NUL.matcher(written).replaceAll("$1\\\\ufffd"));
    }

    private static @Nullable String storable(@Nullable String text) {
        return text == null ? null : text.replace('\0', '\uFFFD');
    }

    private static @Nullable HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? attributes.getRequest()
                : null;
    }

    private static @Nullable String userAgent(HttpServletRequest request) {
        String header;
        try {
            header = request.getHeader("User-Agent");
        } catch (RequestRejectedException e) {
            // Spring Security's firewall does not hand out a value with control characters, which UTF-8 read as
            // ISO-8859-1 easily has. What a client puts in a header must not decide whether the action is recorded.
            return null;
        }
        return header == null || header.length() <= MAX_USER_AGENT ? header : header.substring(0, MAX_USER_AGENT);
    }
}
