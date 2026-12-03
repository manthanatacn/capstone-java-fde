package com.healthdekho.insurance.ai;

import java.util.ArrayList;
import java.util.List;

import com.healthdekho.insurance.domain.Suitability;

/**
 * Keeps the suitability grades of a ranked list meaningful, whoever produced them:
 * <ol>
 *   <li>grades never rise down the list (a later pick is never graded above an earlier one);</li>
 *   <li>HIGH only for the first pick, and only when the system's fit score backs it (at least
 *       {@link #MIN_POINTS_FOR_HIGH} of {@link FitSignals#MAX_POINTS});</li>
 *   <li>three or more picks never all share one grade: the last is lowered one step, or, when all are LOW,
 *       the first is raised to MEDIUM if its fit score supports that.</li>
 * </ol>
 * The model is asked to follow the same rules; this makes sure the customer sees them even when it does not.
 */
public final class SuitabilityCalibrator {

    static final int MIN_POINTS_FOR_HIGH = 2;
    static final int MIN_POINTS_FOR_MEDIUM = 2;
    private static final int MIN_PICKS_FOR_SPREAD = 3;

    private SuitabilityCalibrator() {
    }

    /**
     * @param given     grades in rank order
     * @param fitPoints the matching {@link FitSignals#points()}, same order and size
     */
    public static List<Suitability> calibrate(List<Suitability> given, List<Integer> fitPoints) {
        if (given.size() != fitPoints.size()) {
            throw new IllegalArgumentException("one fit score per grade");
        }
        List<Suitability> grades = new ArrayList<>(given.size());
        for (int i = 0; i < given.size(); i++) {
            Suitability grade = given.get(i);
            if (!grades.isEmpty() && grade.ordinal() < grades.getLast().ordinal()) {
                grade = grades.getLast();
            }
            if (grade == Suitability.HIGH && (i > 0 || fitPoints.get(i) < MIN_POINTS_FOR_HIGH)) {
                grade = Suitability.MEDIUM;
            }
            grades.add(grade);
        }
        if (grades.size() >= MIN_PICKS_FOR_SPREAD && grades.stream().distinct().count() == 1) {
            Suitability only = grades.getFirst();
            if (only != Suitability.LOW) {
                grades.set(grades.size() - 1, Suitability.values()[only.ordinal() + 1]);
            } else if (fitPoints.getFirst() >= MIN_POINTS_FOR_MEDIUM) {
                grades.set(0, Suitability.MEDIUM);
            }
        }
        return grades;
    }
}
