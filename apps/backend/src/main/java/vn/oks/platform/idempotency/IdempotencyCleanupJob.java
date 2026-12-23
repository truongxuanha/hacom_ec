package vn.oks.platform.idempotency;

import vn.oks.shared.jobs.BackgroundJob;

/** Deletes the idempotency keys that have expired. Runs on a schedule. */
public record IdempotencyCleanupJob() implements BackgroundJob {}
