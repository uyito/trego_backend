package com.trego.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Moves challenge statuses on (upcoming→active→completed) as their dates pass, so the app's realtime
 * listener on {@code challenges} sees the change without anyone calling the API. Runs every
 * {@code challenges.status-sweep-interval} (ISO-8601 duration, default 15 minutes); set
 * {@code challenges.status-sweep-enabled=false} to turn it off. Safe on several instances at once:
 * each change is a transaction that re-checks the status.
 */
@Component
@ConditionalOnProperty(name = "challenges.status-sweep-enabled", havingValue = "true", matchIfMissing = true)
public class ChallengeStatusSweeper {

    private static final Logger logger = LoggerFactory.getLogger(ChallengeStatusSweeper.class);

    private final ChallengeService service;

    public ChallengeStatusSweeper(ChallengeService service) {
        this.service = service;
    }

    @Scheduled(initialDelayString = "${challenges.status-sweep-initial-delay:PT1M}",
            fixedDelayString = "${challenges.status-sweep-interval:PT15M}")
    public void sweep() {
        try {
            int changed = service.advanceStatuses();
            if (changed > 0) logger.info("Challenge status sweep moved {} challenge(s) on", changed);
        } catch (RuntimeException e) {
            logger.warn("Challenge status sweep failed; retrying next run", e);
        }
    }
}
