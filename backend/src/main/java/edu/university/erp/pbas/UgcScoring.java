package edu.university.erp.pbas;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Set;

/**
 * UGC Regulations, 2018, Appendix II. Table 1 grades teaching and activities; Table 2 scores academic and research
 * work. The point values below are the regulation's; changing them is a policy change for Ramesh to approve.
 */
public final class UgcScoring {
    private UgcScoring() {}

    public static final String GOOD = "GOOD", SATISFACTORY = "SATISFACTORY", NOT_SATISFACTORY = "NOT_SATISFACTORY";

    // ---- Table 1

    /** Teaching: classes taken as a share of classes assigned. 80% and above is good, 70% to 80% satisfactory. */
    public static String teachingGrade(BigDecimal pct) {
        if (pct.compareTo(BigDecimal.valueOf(80)) >= 0) return GOOD;
        if (pct.compareTo(BigDecimal.valueOf(70)) >= 0) return SATISFACTORY;
        return NOT_SATISFACTORY;
    }

    /** Involvement in activities (a) to (g): three or more is good, one or two satisfactory. */
    public static String activityGrade(int distinctActivities) {
        if (distinctActivities >= 3) return GOOD;
        if (distinctActivities >= 1) return SATISFACTORY;
        return NOT_SATISFACTORY;
    }

    /** Overall: good in teaching and at least satisfactory in activities is good; satisfactory in both is satisfactory. */
    public static String overallGrade(String teaching, String activities) {
        boolean act = !NOT_SATISFACTORY.equals(activities);
        if (GOOD.equals(teaching) && act) return GOOD;
        if (SATISFACTORY.equals(teaching) && act) return SATISFACTORY;
        return NOT_SATISFACTORY;
    }

    // ---- Table 2

    /** Fixed points per item. PAPER and PROJECT_* are computed separately. */
    static final Map<String, Integer> POINTS = Map.ofEntries(
            Map.entry("BOOK_INTERNATIONAL", 12), Map.entry("BOOK_NATIONAL", 10), Map.entry("CHAPTER", 5),
            Map.entry("EDITOR_INTERNATIONAL", 10), Map.entry("EDITOR_NATIONAL", 8),
            Map.entry("TRANSLATION_CHAPTER", 3), Map.entry("TRANSLATION_BOOK", 8),
            Map.entry("PEDAGOGY", 5), Map.entry("CURRICULUM", 2), Map.entry("MOOC_COURSE", 20), Map.entry("ECONTENT_COURSE", 12),
            Map.entry("PHD_AWARDED", 10), Map.entry("PHD_SUBMITTED", 5), Map.entry("MPHIL_PG", 2), Map.entry("CONSULTANCY", 3),
            Map.entry("PATENT_INTERNATIONAL", 10), Map.entry("PATENT_NATIONAL", 7),
            Map.entry("POLICY_INTERNATIONAL", 10), Map.entry("POLICY_NATIONAL", 7), Map.entry("POLICY_STATE", 4),
            Map.entry("AWARD_INTERNATIONAL", 7), Map.entry("AWARD_NATIONAL", 5),
            Map.entry("LECTURE_ABROAD", 7), Map.entry("LECTURE_INTERNATIONAL_INDIA", 5), Map.entry("LECTURE_NATIONAL", 3), Map.entry("LECTURE_STATE", 2));

    public static final Set<String> CATEGORIES;
    static {
        var all = new java.util.TreeSet<>(POINTS.keySet());
        all.addAll(Set.of("PAPER", "PROJECT_COMPLETED", "PROJECT_ONGOING"));
        CATEGORIES = java.util.Collections.unmodifiableSet(all);
    }

    /** Policy documents and invited lectures together may be at most 30% of the research score. */
    static boolean cappedGroup(String category) {
        return category.startsWith("POLICY_") || category.startsWith("LECTURE_");
    }

    /** The six headings of Table 2; a CAS promotion needs the score to come from at least three of them. */
    static String heading(String category) {
        if (category.equals("PAPER")) return "1 Research papers";
        if (category.startsWith("BOOK_") || category.equals("CHAPTER") || category.startsWith("EDITOR_") || category.startsWith("TRANSLATION_")) return "2 Publications other than papers";
        if (Set.of("PEDAGOGY", "CURRICULUM", "MOOC_COURSE", "ECONTENT_COURSE").contains(category)) return "3 ICT-mediated teaching and learning";
        if (Set.of("PHD_AWARDED", "PHD_SUBMITTED", "MPHIL_PG").contains(category)) return "4 Research guidance";
        if (category.startsWith("PROJECT_") || category.equals("CONSULTANCY")) return "5 Research projects and consultancy";
        return "6 Patents, policy documents, awards and lectures";
    }

    private static final BigDecimal TEN_LAKH = new BigDecimal("1000000");

    /** Points for one item, before the 30% cap. */
    public static BigDecimal points(String category, String discipline, BigDecimal impactFactor, int authors, boolean principal, boolean joint, BigDecimal amount) {
        BigDecimal p;
        switch (category) {
            case "PAPER" -> {
                int base = "HUMANITIES".equals(discipline) ? 10 : 8;
                p = BigDecimal.valueOf(base + impactBonus(impactFactor));
                if (authors == 2) p = p.multiply(new BigDecimal("0.70"));
                else if (authors > 2) p = principal ? p.multiply(new BigDecimal("0.70"))
                        : p.multiply(new BigDecimal("0.30")).divide(BigDecimal.valueOf(authors - 1), 4, RoundingMode.HALF_UP);
            }
            case "PROJECT_COMPLETED", "PROJECT_ONGOING" -> {
                boolean large = amount != null && amount.compareTo(TEN_LAKH) > 0;
                int v = category.equals("PROJECT_COMPLETED") ? (large ? 10 : 5) : (large ? 5 : 2);
                p = BigDecimal.valueOf(v);
                if (joint) p = p.multiply(new BigDecimal("0.50"));
            }
            case "PHD_AWARDED" -> p = BigDecimal.valueOf(joint ? 7 : 10);
            default -> {
                Integer v = POINTS.get(category);
                if (v == null) throw new IllegalArgumentException(category);
                p = BigDecimal.valueOf(v);
            }
        }
        return p.setScale(2, RoundingMode.HALF_UP);
    }

    /** Papers are augmented by impact factor: none 5, below 1 10, 1-2 15, 2-5 20, 5-10 25, above 10 30. */
    static int impactBonus(BigDecimal f) {
        if (f == null || f.signum() == 0) return 5;
        double v = f.doubleValue();
        if (v < 1) return 10;
        if (v < 2) return 15;
        if (v < 5) return 20;
        if (v < 10) return 25;
        return 30;
    }
}
