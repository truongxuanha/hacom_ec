package vn.oks.catalog.adapter.in.job;

import org.springframework.stereotype.Component;
import vn.oks.catalog.application.RebuildPagesJob;
import vn.oks.catalog.application.command.RebuildAllPages;
import vn.oks.shared.jobs.BackgroundJobHandler;
import vn.oks.shared.runtime.WorkerRole;

@Component
@WorkerRole
class RebuildPagesJobHandler implements BackgroundJobHandler<RebuildPagesJob> {

    private final RebuildAllPages rebuildAllPages;

    RebuildPagesJobHandler(RebuildAllPages rebuildAllPages) {
        this.rebuildAllPages = rebuildAllPages;
    }

    @Override
    public Class<RebuildPagesJob> jobType() {
        return RebuildPagesJob.class;
    }

    @Override
    public void handle(RebuildPagesJob job) {
        rebuildAllPages.execute();
    }
}
