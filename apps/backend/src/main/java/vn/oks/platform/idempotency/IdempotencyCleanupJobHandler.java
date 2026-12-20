package vn.oks.platform.idempotency;

import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import vn.oks.shared.jobs.BackgroundJobHandler;

/** Expired keys already count as free; deleting them only keeps the table small. */
@Component
class IdempotencyCleanupJobHandler implements BackgroundJobHandler<IdempotencyCleanupJob> {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyCleanupJobHandler.class);

    private final IdempotencyStore store;

    IdempotencyCleanupJobHandler(IdempotencyStore store) {
        this.store = store;
    }

    @Override
    public Class<IdempotencyCleanupJob> jobType() {
        return IdempotencyCleanupJob.class;
    }

    @Override
    public void handle(IdempotencyCleanupJob job) {
        int deleted = store.deleteExpired(Instant.now());
        log.debug("Deleted {} expired idempotency keys", deleted);
    }
}
