package vn.oks.platform.jobs;

import org.jobrunr.jobs.lambdas.JobRequest;
import org.jobrunr.jobs.lambdas.JobRequestHandler;

/**
 * The one kind of job JobRunr sees. Stored jobs name this class, so it must keep its name.
 *
 * @param jobType class name of the {@link vn.oks.shared.jobs.BackgroundJob}
 * @param payload that job as JSON, written by the application's mapper
 */
public record DispatchJobRequest(String jobType, String payload) implements JobRequest {

    @Override
    public Class<? extends JobRequestHandler> getJobRequestHandler() {
        return DispatchJobRequestHandler.class;
    }
}
