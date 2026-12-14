package edu.university.erp.result;

import edu.university.erp.exam.AwardsReleasedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Hands committed M08 releases to M09 and retries unfinished ones on a timer. */
@Component
public class ReleaseConsumer {
    private static final Logger log = LoggerFactory.getLogger(ReleaseConsumer.class);
    private final ResultService results;

    public ReleaseConsumer(ResultService results) {
        this.results = results;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRelease(AwardsReleasedEvent e) {
        try {
            results.process(e.releaseId());
        } catch (RuntimeException ex) {
            // The release is committed; the retry timer picks it up from the inbox.
            log.error("Processing release {} failed; it will be retried", e.releaseId(), ex);
        }
    }

    @Scheduled(fixedDelayString = "${erp.results.retry-delay-ms:30000}", initialDelayString = "${erp.results.retry-initial-delay-ms:5000}")
    public void retryPending() {
        for (Long id : results.retryable()) {
            try {
                results.process(id);
            } catch (RuntimeException ex) {
                log.error("Retry of release {} failed", id, ex);
            }
        }
    }
}
