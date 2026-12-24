package vn.oks.media.adapter.in.job;

import org.springframework.stereotype.Component;
import vn.oks.media.application.ProcessPicturesJob;
import vn.oks.media.application.command.ProcessPictures;
import vn.oks.shared.jobs.BackgroundJobHandler;
import vn.oks.shared.runtime.WorkerRole;

@Component
@WorkerRole
class ProcessPicturesJobHandler implements BackgroundJobHandler<ProcessPicturesJob> {

    private final ProcessPictures processPictures;

    ProcessPicturesJobHandler(ProcessPictures processPictures) {
        this.processPictures = processPictures;
    }

    @Override
    public Class<ProcessPicturesJob> jobType() {
        return ProcessPicturesJob.class;
    }

    @Override
    public void handle(ProcessPicturesJob job) {
        processPictures.execute();
    }
}
