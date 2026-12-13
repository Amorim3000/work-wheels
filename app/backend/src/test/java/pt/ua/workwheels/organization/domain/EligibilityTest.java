package pt.ua.workwheels.organization.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * T019. FR-011 deny-list (Reviewer decision, Pending PO approval RQ-08): allowed = catalogue minus
 * restrictions; no restrictions = every type; every type restricted = none. F-08: "a type added to
 * the catalogue later is allowed until restricted" is only testable with a synthetic catalogue.
 */
class EligibilityTest {
    private static final Set<String> CATALOGUE = Set.of("ELECTRIC_BIKE", "CARGO_BIKE");

    @Test
    void noRestrictionAllowsEveryType() {
        assertThat(Eligibility.allowed(CATALOGUE, Set.of()))
                .containsExactlyInAnyOrder("ELECTRIC_BIKE", "CARGO_BIKE");
    }

    @Test
    void aRestrictedTypeIsNotAllowed() {
        assertThat(Eligibility.allowed(CATALOGUE, Set.of("CARGO_BIKE")))
                .containsExactly("ELECTRIC_BIKE");
    }

    @Test
    void everyTypeRestrictedAllowsNone() {
        assertThat(Eligibility.allowed(CATALOGUE, CATALOGUE)).isEmpty();
    }

    @Test
    void aTypeAddedToTheCatalogueLaterIsAllowedUntilRestricted() {
        Set<String> grown = Set.of("ELECTRIC_BIKE", "CARGO_BIKE", "SYNTHETIC_SCOOTER");
        assertThat(Eligibility.allowed(grown, Set.of("CARGO_BIKE")))
                .containsExactlyInAnyOrder("ELECTRIC_BIKE", "SYNTHETIC_SCOOTER");
    }

    @Test
    void aRestrictionNoLongerInTheCatalogueNeverWidensOrBreaksTheResult() {
        assertThat(Eligibility.allowed(CATALOGUE, Set.of("RETIRED_TYPE", "CARGO_BIKE")))
                .containsExactly("ELECTRIC_BIKE");
    }

    @Test
    void requestedRestrictionsAreNormalizedToASortedSetWithoutDuplicates() {
        assertThat(
                        Eligibility.requireKnown(
                                CATALOGUE, List.of("CARGO_BIKE", "ELECTRIC_BIKE", "CARGO_BIKE")))
                .containsExactly("CARGO_BIKE", "ELECTRIC_BIKE");
        assertThat(Eligibility.requireKnown(CATALOGUE, List.of())).isEmpty();
    }

    @Test
    void anUnknownTypeIsAFieldErrorOnRestricted() {
        assertThatThrownBy(() ->
                        Eligibility.requireKnown(CATALOGUE, List.of("CARGO_BIKE", "HOVERBOARD")))
                .isInstanceOfSatisfying(
                        UseRulesValidationException.class,
                        e -> {
                            assertThat(e.fields())
                                    .extracting(FieldError::field)
                                    .containsExactly("restricted");
                            assertThat(e.fields().get(0).message()).contains("HOVERBOARD");
                        });
    }

    @Test
    void aMissingListOrANullEntryIsAFieldErrorOnRestricted() {
        assertThatThrownBy(() -> Eligibility.requireKnown(CATALOGUE, null))
                .isInstanceOf(UseRulesValidationException.class);
        assertThatThrownBy(() ->
                        Eligibility.requireKnown(CATALOGUE, Arrays.asList("CARGO_BIKE", null)))
                .isInstanceOf(UseRulesValidationException.class);
    }
}
