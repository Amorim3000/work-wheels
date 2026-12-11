package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** DEC-14 oracle values from the test design (AC1 outlines): 1 and 120 accepted, 0 and 121 not. */
class DepartmentNameTest {
    @Test
    void aNameIsStoredTrimmed() {
        assertThat(DepartmentName.normalize("  Cardiology ")).contains("Cardiology");
    }

    @Test
    void oneAndOneHundredTwentyCharactersAreAcceptedCountingCharactersNotBytes() {
        assertThat(DepartmentName.normalize("A")).contains("A");
        assertThat(DepartmentName.normalize(" " + "é".repeat(120) + " ")).contains("é".repeat(120));
    }

    @Test
    void blankMissingOrOverOneHundredTwentyCharactersIsInvalid() {
        assertThat(DepartmentName.normalize(null)).isEmpty();
        assertThat(DepartmentName.normalize("")).isEmpty();
        assertThat(DepartmentName.normalize("   ")).isEmpty();
        assertThat(DepartmentName.normalize("é".repeat(121))).isEmpty();
    }
}
