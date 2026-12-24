package vn.oks.delivery.adapter.in.job;

import org.springframework.stereotype.Component;
import vn.oks.delivery.application.RefreshPagesJob;
import vn.oks.delivery.application.command.RefreshPages;
import vn.oks.shared.jobs.BackgroundJobHandler;
import vn.oks.shared.runtime.WorkerRole;

@Component
@WorkerRole
class RefreshPagesJobHandler implements BackgroundJobHandler<RefreshPagesJob> {

    private final RefreshPages refreshPages;

    RefreshPagesJobHandler(RefreshPages refreshPages) {
        this.refreshPages = refreshPages;
    }

    @Override
    public Class<RefreshPagesJob> jobType() {
        return RefreshPagesJob.class;
    }

    @Override
    public void handle(RefreshPagesJob job) {
        refreshPages.execute(job);
    }
}
