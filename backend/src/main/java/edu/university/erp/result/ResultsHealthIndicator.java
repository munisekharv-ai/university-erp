package edu.university.erp.result;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Staging and production observability for M09: /actuator/health shows "results" with release counts by status.
 * Any FAILED release (attempts used up, needs a human) reports DOWN so monitoring raises it.
 */
@Component("results")
public class ResultsHealthIndicator implements HealthIndicator {
    private final JdbcClient db;

    public ResultsHealthIndicator(JdbcClient db) {
        this.db = db;
    }

    @Override
    public Health health() {
        Map<String, Object> counts = new LinkedHashMap<>();
        for (String s : new String[]{"RECEIVED", "PARTIAL", "PROCESSED", "FAILED"}) counts.put(s, 0L);
        db.sql("SELECT status, count(*) AS n FROM result_release_inbox GROUP BY status").query()
                .listOfRows().forEach(r -> counts.put((String) r.get("status"), ((Number) r.get("n")).longValue()));
        long failed = (Long) counts.get("FAILED");
        return (failed > 0 ? Health.down() : Health.up()).withDetails(counts)
                .withDetail("action", failed > 0 ? "Releases need a human: Results > Release processing" : "none").build();
    }
}
