package vn.oks.fixtures;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.oks.shared.jobs.BackgroundJobs;

/** Stands in for a use case that asks for background work inside its transaction. */
@Profile("fixtures")
@Service
public class ProbeJobService {

    private final BackgroundJobs jobs;
    private final DSLContext dsl;

    ProbeJobService(BackgroundJobs jobs, DSLContext dsl) {
        this.jobs = jobs;
        this.dsl = dsl;
    }

    /** A business write, then its job. The row goes to {@code platform.job_business_probe}, created by the test. */
    @Transactional
    public void writeAndEnqueueAndCommit(String marker) {
        write(marker);
        jobs.enqueue(new ProbeJob(marker));
    }

    @Transactional
    public void writeAndEnqueueAndRollback(String marker) {
        write(marker);
        jobs.enqueue(new ProbeJob(marker));
        throw new IllegalStateException("The business write fails after the job was enqueued");
    }

    private void write(String marker) {
        dsl.insertInto(DSL.table(DSL.name("platform", "job_business_probe")))
                .set(DSL.field(DSL.name("marker"), SQLDataType.CLOB), marker)
                .execute();
    }

    @Transactional
    public void enqueueAndCommit(String marker) {
        jobs.enqueue(new ProbeJob(marker));
    }

    @Transactional
    public void enqueueAndRollback(String marker) {
        jobs.enqueue(new ProbeJob(marker));
        throw new IllegalStateException("The business write fails after the job was enqueued");
    }
}
