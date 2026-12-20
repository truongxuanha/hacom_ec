package vn.oks.shared.jobs;

/**
 * Does the work of one type of {@link BackgroundJob}. Register it as a bean; there is one handler per job type.
 * <p>
 * It must be idempotent: a job runs again after a failure, and can run again after a worker stops in the middle of it.
 * Throwing makes the job fail, and it is retried later.
 */
public interface BackgroundJobHandler<T extends BackgroundJob> {

    /** The job class this handler is for. */
    Class<T> jobType();

    void handle(T job) throws Exception;
}
