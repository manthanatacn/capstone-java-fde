package com.healthdekho.insurance.ai;

import static com.healthdekho.insurance.domain.Suitability.HIGH;
import static com.healthdekho.insurance.domain.Suitability.LOW;
import static com.healthdekho.insurance.domain.Suitability.MEDIUM;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.Test;

class SuitabilityCalibratorTest {

    @Test
    void aWellSpreadListIsLeftAlone() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(HIGH, MEDIUM, LOW), List.of(7, 4, 0)))
                .containsExactly(HIGH, MEDIUM, LOW);
    }

    @Test
    void onlyOnePickCanBeHigh() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(HIGH, HIGH, HIGH), List.of(7, 7, 5)))
                .containsExactly(HIGH, MEDIUM, MEDIUM);
    }

    @Test
    void gradesNeverRiseDownTheList() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(MEDIUM, HIGH, LOW), List.of(2, 7, 0)))
                .containsExactly(MEDIUM, MEDIUM, LOW);
    }

    @Test
    void threeEqualGradesLoseOneStepAtTheEnd() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(MEDIUM, MEDIUM, MEDIUM), List.of(2, 2, 2)))
                .containsExactly(MEDIUM, MEDIUM, LOW);
    }

    @Test
    void allLowRaisesTheFirstOnlyWhenTheFitBacksIt() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(LOW, LOW, LOW), List.of(3, 0, 0)))
                .containsExactly(MEDIUM, LOW, LOW);
        assertThat(SuitabilityCalibrator.calibrate(List.of(LOW, LOW, LOW), List.of(0, 0, 0)))
                .containsExactly(LOW, LOW, LOW);
    }

    @Test
    void highWithoutAnyMatchingSignalBecomesMedium() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(HIGH), List.of(0))).containsExactly(MEDIUM);
        assertThat(SuitabilityCalibrator.calibrate(List.of(HIGH), List.of(2))).containsExactly(HIGH);
    }

    @Test
    void twoEqualPicksAreAllowed() {
        assertThat(SuitabilityCalibrator.calibrate(List.of(MEDIUM, MEDIUM), List.of(2, 2)))
                .containsExactly(MEDIUM, MEDIUM);
    }

    @Test
    void needsOneFitScorePerGrade() {
        assertThatThrownBy(() -> SuitabilityCalibrator.calibrate(List.of(HIGH), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
