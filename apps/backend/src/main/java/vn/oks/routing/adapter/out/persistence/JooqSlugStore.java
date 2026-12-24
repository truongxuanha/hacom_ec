package vn.oks.routing.adapter.out.persistence;

import static vn.oks.jooq.routing.Tables.SLUGS;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Repository;
import vn.oks.jooq.routing.tables.Slugs;
import vn.oks.jooq.routing.tables.records.SlugsRecord;
import vn.oks.platform.persistence.AdvisoryLock;
import vn.oks.platform.persistence.Utc;
import vn.oks.routing.EntityRef;
import vn.oks.routing.EntityType;
import vn.oks.routing.RouteLookup.Route;
import vn.oks.routing.SlugRegistry.SlugChange;
import vn.oks.routing.application.port.out.SlugStore;
import vn.oks.routing.domain.RoutingErrorCode;
import vn.oks.routing.domain.Slug;
import vn.oks.shared.error.DomainException;

@Repository
class JooqSlugStore implements SlugStore {

    private final DSLContext dsl;
    private final Clock clock;

    JooqSlugStore(DSLContext dsl, Clock clock) {
        this.dsl = dsl;
        this.clock = clock;
    }

    @Override
    public SlugChange assign(EntityRef entity, Slug slug, boolean visible) {
        lock(entity);
        SlugsRecord current =
                dsl.selectFrom(SLUGS).where(isCurrentSlugOf(entity)).fetchOne();
        boolean wasVisible = current != null && current.getVisible();
        String previous = current == null || current.getSlug().equals(slug.value()) ? null : current.getSlug();
        if (current == null || previous != null || wasVisible != visible) {
            store(entity, slug, visible, previous);
        }
        return new SlugChange(slug.value(), previous, wasVisible != visible);
    }

    @Override
    public Set<String> slugsOf(EntityRef entity) {
        return dsl.select(SLUGS.SLUG).from(SLUGS).where(belongsTo(entity)).fetchSet(SLUGS.SLUG);
    }

    /** One statement for a slug and the page it leads to: the visibility is the one of the current slug. */
    @Override
    public Optional<Route> find(String slug) {
        Slugs asked = SLUGS.as("asked");
        Slugs current = SLUGS.as("current");
        return dsl.select(current.ENTITY_TYPE, current.ENTITY_ID, current.SLUG)
                .from(asked)
                .join(current)
                .on(current.ENTITY_TYPE.eq(asked.ENTITY_TYPE))
                .and(current.ENTITY_ID.eq(asked.ENTITY_ID))
                .and(current.IS_CURRENT)
                .where(asked.SLUG.eq(slug))
                .and(current.VISIBLE)
                .fetchOptional(row -> new Route(
                        new EntityRef(EntityType.valueOf(row.value1()), row.value2()),
                        row.value3(),
                        !row.value3().equals(slug)));
    }

    private void store(EntityRef entity, Slug slug, boolean visible, @Nullable String previous) {
        if (previous != null) {
            lockInOrder(previous, slug.value());
            // First, because an entity has one current slug at most.
            dsl.update(SLUGS)
                    .set(SLUGS.IS_CURRENT, false)
                    .where(SLUGS.SLUG.eq(previous))
                    .execute();
        }
        OffsetDateTime now = Utc.now(clock);
        // Waits for whoever is taking or giving up the same slug, and then sees whose it has become.
        int stored = dsl.insertInto(SLUGS)
                .set(SLUGS.SLUG, slug.value())
                .set(SLUGS.ENTITY_TYPE, entity.type().name())
                .set(SLUGS.ENTITY_ID, entity.id())
                .set(SLUGS.IS_CURRENT, true)
                .set(SLUGS.VISIBLE, visible)
                .set(SLUGS.ASSIGNED_AT, now)
                .onConflict(SLUGS.SLUG)
                .doUpdate()
                .set(SLUGS.IS_CURRENT, true)
                .set(SLUGS.VISIBLE, visible)
                .set(SLUGS.ASSIGNED_AT, now)
                .where(belongsTo(entity))
                .execute();
        if (stored == 0) {
            throw new DomainException(RoutingErrorCode.SLUG_TAKEN, "The slug is, or was, the address of another page.");
        }
    }

    /**
     * Two entities that want each other's slug would each give up its own and then wait for the other one. A slug that is not
     * there yet cannot be locked, and need not be: whoever adds it has all of its other locks by then.
     */
    private void lockInOrder(String... slugs) {
        dsl.select(SLUGS.SLUG)
                .from(SLUGS)
                .where(SLUGS.SLUG.in(slugs))
                .orderBy(SLUGS.SLUG)
                .forNoKeyUpdate()
                .execute();
    }

    /**
     * One assignment per entity at a time, until the transaction ends. A row lock would not do: after waiting for it, the
     * query would still not see the slug the other transaction has added.
     */
    private void lock(EntityRef entity) {
        AdvisoryLock.acquireFor(dsl, "routing.slugs:" + entity);
    }

    private static Condition isCurrentSlugOf(EntityRef entity) {
        return belongsTo(entity).and(SLUGS.IS_CURRENT);
    }

    private static Condition belongsTo(EntityRef entity) {
        return SLUGS.ENTITY_TYPE.eq(entity.type().name()).and(SLUGS.ENTITY_ID.eq(entity.id()));
    }
}
