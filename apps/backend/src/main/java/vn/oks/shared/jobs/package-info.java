/**
 * Background work, as the application layer sees it: a job is data ({@link vn.oks.shared.jobs.BackgroundJob}), a module
 * handles it ({@link vn.oks.shared.jobs.BackgroundJobHandler}) and asks for it through the
 * {@link vn.oks.shared.jobs.BackgroundJobs} port. The platform module implements the port; nothing here depends on the
 * job library.
 */
@NullMarked
package vn.oks.shared.jobs;

import org.jspecify.annotations.NullMarked;
