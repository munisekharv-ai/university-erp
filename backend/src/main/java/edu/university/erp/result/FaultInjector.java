package edu.university.erp.result;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Staging-only failure injection for the Week 9 recovery drill: makes result generation fail
 * a set number of times for chosen students. Disabled unless ERP_FAULT_INJECTION=true.
 */
@Component
public class FaultInjector {
    private final boolean enabled;
    private final Map<Long, Integer> remaining = new ConcurrentHashMap<>();

    public FaultInjector(@Value("${erp.pilot.fault-injection:false}") boolean enabled) {
        this.enabled = enabled;
    }

    public boolean enabled() { return enabled; }

    public void failStudent(Long studentId, int times) {
        if (!enabled) throw new IllegalStateException("Fault injection is disabled");
        if (times <= 0) remaining.remove(studentId); else remaining.put(studentId, times);
    }

    public Map<Long, Integer> pending() { return Map.copyOf(remaining); }

    void check(Long studentId) {
        if (!enabled) return;
        Integer left = remaining.computeIfPresent(studentId, (k, v) -> v - 1);
        if (left != null) {
            if (left <= 0) remaining.remove(studentId);
            throw new IllegalStateException("Injected failure for student " + studentId);
        }
    }
}
