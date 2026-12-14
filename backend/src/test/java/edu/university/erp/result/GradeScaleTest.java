package edu.university.erp.result;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class GradeScaleTest {
    private static BigDecimal d(String s) { return new BigDecimal(s); }

    @Test
    void boundaries() {
        assertEquals("O", GradeScale.grade(d("90")).letter());
        assertEquals("A+", GradeScale.grade(d("89.99")).letter());
        assertEquals("P", GradeScale.grade(d("40")).letter());
        assertEquals("F", GradeScale.grade(d("39.99")).letter());
        assertEquals(d("0.0"), GradeScale.grade(d("10")).point());
        assertEquals(d("10.0"), GradeScale.grade(d("100")).point());
    }

    @Test
    void percentageRoundsAndValidates() {
        assertEquals(d("66.67"), GradeScale.percentage(d("40"), d("60")));
        assertThrows(IllegalArgumentException.class, () -> GradeScale.percentage(d("61"), d("60")));
        assertThrows(IllegalArgumentException.class, () -> GradeScale.percentage(d("1"), d("0")));
    }
}
