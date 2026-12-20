package vn.oks.shared.jobs;

/** Hands work to the {@code worker} role. */
public interface BackgroundJobs {

    /**
     * Stores the job, to be run as soon as a worker is free.
     * <p>
     * Call it inside the transaction of the business write: the job is stored in that transaction, so it exists exactly
     * when the write is committed. Without a transaction it is stored at once. When storing fails, the transaction can
     * no longer be committed, even if the caller catches the exception.
     */
    void enqueue(BackgroundJob job);

    /**
     * Runs the job on a schedule, on one worker at a time. Scheduling an id again replaces its schedule and job.
     *
     * @param id unique name of the schedule, {@code <module>.<kebab-name>}
     * @param cron five fields: minute, hour, day of month, month, day of week; read in the time zone
     *     {@code Asia/Ho_Chi_Minh}, whatever the zone of the server
     */
    void scheduleRecurring(String id, String cron, BackgroundJob job);
}
