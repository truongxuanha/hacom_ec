/**
 * Background jobs on JobRunr: the only place that knows the job library. It implements the
 * {@link vn.oks.shared.jobs.BackgroundJobs} port and hands each job to the {@link vn.oks.shared.jobs.BackgroundJobHandler}
 * of its type.
 * <p>
 * A job is inserted by the JobRunr storage provider of {@code spring-modulith-events-jobrunr}, which takes part in the
 * running Spring transaction. That library is used for this only; its event externalization stays off.
 */
@NullMarked
package vn.oks.platform.jobs;

import org.jspecify.annotations.NullMarked;
