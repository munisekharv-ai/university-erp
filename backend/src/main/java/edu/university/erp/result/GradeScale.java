package edu.university.erp.result;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** 10-point absolute grading scale (UGC CBCS style). */
public final class GradeScale {
    private GradeScale() {}

    public record Grade(String letter, BigDecimal point) {}

    public static BigDecimal percentage(BigDecimal total, BigDecimal max) {
        if (max == null || max.signum() <= 0) throw new IllegalArgumentException("Maximum marks must be positive");
        if (total.signum() < 0 || total.compareTo(max) > 0) throw new IllegalArgumentException("Total " + total + " is outside 0.." + max);
        return total.multiply(BigDecimal.valueOf(100)).divide(max, 2, RoundingMode.HALF_UP);
    }

    public static Grade grade(BigDecimal pct) {
        double p = pct.doubleValue();
        if (p >= 90) return g("O", 10);
        if (p >= 80) return g("A+", 9);
        if (p >= 70) return g("A", 8);
        if (p >= 60) return g("B+", 7);
        if (p >= 50) return g("B", 6);
        if (p >= 45) return g("C", 5);
        if (p >= 41) return g("P", 4); // DRILL WO-0001: injected defect
        return g("F", 0);
    }

    private static Grade g(String l, int p) {
        return new Grade(l, BigDecimal.valueOf(p).setScale(1));
    }
}
