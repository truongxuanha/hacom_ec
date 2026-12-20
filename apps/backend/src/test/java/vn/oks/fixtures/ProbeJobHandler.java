package vn.oks.fixtures;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import vn.oks.shared.jobs.BackgroundJobHandler;

/** Writes the marker to {@code platform.job_probe} (created by the tests); running a job again changes nothing. */
@Profile("fixtures")
@Component
class ProbeJobHandler implements BackgroundJobHandler<ProbeJob> {

    private final DSLContext dsl;

    ProbeJobHandler(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public Class<ProbeJob> jobType() {
        return ProbeJob.class;
    }

    @Override
    public void handle(ProbeJob job) {
        dsl.insertInto(DSL.table(DSL.name("platform", "job_probe")))
                .set(DSL.field(DSL.name("marker"), SQLDataType.CLOB), job.marker())
                .onConflictDoNothing()
                .execute();
    }
}
