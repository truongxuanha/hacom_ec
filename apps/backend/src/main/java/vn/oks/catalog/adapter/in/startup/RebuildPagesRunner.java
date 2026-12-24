package vn.oks.catalog.adapter.in.startup;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import vn.oks.catalog.CatalogProperties;
import vn.oks.catalog.application.RebuildPagesJob;
import vn.oks.shared.jobs.BackgroundJobs;
import vn.oks.shared.runtime.WorkerRole;

/**
 * Asks for all product pages to be built again when the setting says so: after a deployment that changed what is stored of a
 * page, or another public address of the pictures. More than one worker may do so; what is built already stays as it is.
 */
@Component
@WorkerRole
@EnableConfigurationProperties(CatalogProperties.class)
class RebuildPagesRunner implements ApplicationRunner {

    private final CatalogProperties properties;
    private final BackgroundJobs jobs;

    RebuildPagesRunner(CatalogProperties properties, BackgroundJobs jobs) {
        this.properties = properties;
        this.jobs = jobs;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (properties.rebuildPages()) {
            jobs.enqueue(new RebuildPagesJob());
        }
    }
}
