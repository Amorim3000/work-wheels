package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import pt.ua.workwheels.telemetry.api.CategorySeverity;
import pt.ua.workwheels.telemetry.api.FaultCategories;
import pt.ua.workwheels.telemetry.api.FaultCategory;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;

/**
 * WW-116 reuses the fault categories of the telemetry catalogue (approved by the Product Owner on
 * 2026-11-27, doc/content/architecture/telemetry-contract.md) through telemetry.api instead of
 * copying them. Expected values are the contract table, written out here independently.
 */
class FaultCategoriesTest {
    @ParameterizedTest
    @CsvSource({
        "E10,BRAKES,true",
        "E20,BATTERY,true",
        "E30,MOTOR,true",
        "E42,SAFETY,true",
        "C01,COSMETIC_BODY,false",
        "C02,COSMETIC_SADDLE,false"
    })
    void everyCodeOfTheApprovedTableMapsToItsCategoryAndSeverity(
            String code, String category, boolean blocking) {
        FaultCategory found = FaultCategories.forCode(code);

        assertThat(found.code()).isEqualTo(code);
        assertThat(found.category()).isEqualTo(category);
        assertThat(found.blocking()).isEqualTo(blocking);
    }

    @Test
    void matchingIgnoresCaseAndSurroundingSpaceLikeTheCatalog() {
        assertThat(FaultCategories.forCode(" e10 ").category()).isEqualTo("BRAKES");
    }

    @Test
    void d12AnUnknownCodeIsUnknownAndBlocksFailSafe() {
        FaultCategory unknown = FaultCategories.forCode("Z99");

        assertThat(unknown.category()).isEqualTo("UNKNOWN");
        assertThat(unknown.blocking()).isTrue();
    }

    @Test
    void theApiAndTheCatalogNeverDisagreeOnSeverity() {
        for (FaultCategory category : FaultCategories.all()) {
            assertThat(FaultCatalog.blocks(List.of(category.code())))
                    .as("code %s", category.code())
                    .isEqualTo(category.blocking());
        }
        assertThat(FaultCatalog.blocks(List.of("Z99")))
                .isEqualTo(FaultCategories.forCode("Z99").blocking());
    }

    @Test
    void theListedCategoriesAreExactlyTheSixApprovedOnes() {
        assertThat(FaultCategories.all())
                .extracting(FaultCategory::code)
                .containsExactlyInAnyOrder("E10", "E20", "E30", "E42", "C01", "C02");
    }

    @ParameterizedTest
    @CsvSource({
        "BRAKES,true",
        "BATTERY,true",
        "MOTOR,true",
        "SAFETY,true",
        "COSMETIC_BODY,true",
        "COSMETIC_SADDLE,true",
        "UNKNOWN,true",
        "RELOCATION,false",
        "brakes,false",
        "' ',false"
    })
    void aTicketFaultCategoryMustBeOneOfTheCatalogueCategories(String key, boolean known) {
        assertThat(FaultCategories.isKnownCategory(key)).isEqualTo(known);
    }

    @Test
    void severityIsLookedUpByCategoryKeyToo() {
        assertThat(FaultCategories.isBlockingCategory("BRAKES")).isTrue();
        assertThat(FaultCategories.isBlockingCategory("COSMETIC_SADDLE")).isFalse();
        assertThat(FaultCategories.isBlockingCategory("UNKNOWN")).isTrue();
    }

    @Test
    void aMissingCodeIsUnknownAndBlocksInsteadOfFailingWithANullPointer() {
        assertThat(FaultCategories.forCode(null).category()).isEqualTo("UNKNOWN");
        assertThat(FaultCategories.forCode(null).blocking()).isTrue();
    }

    @Test
    void categoriesListsEachKeyOnceInCatalogueOrderWithItsSeverityAndEndsWithUnknown() {
        assertThat(FaultCategories.categories())
                .extracting(CategorySeverity::category)
                .containsExactly(
                        "BRAKES",
                        "BATTERY",
                        "MOTOR",
                        "SAFETY",
                        "COSMETIC_BODY",
                        "COSMETIC_SADDLE",
                        "UNKNOWN");
        assertThat(FaultCategories.categories())
                .filteredOn(c -> !c.blocking())
                .extracting(CategorySeverity::category)
                .containsExactly("COSMETIC_BODY", "COSMETIC_SADDLE");
    }

    @Test
    void everyKeyOfTheCategoriesListIsAcceptedAsAKnownCategory() {
        assertThat(FaultCategories.categories())
                .allSatisfy(
                        c -> assertThat(FaultCategories.isKnownCategory(c.category())).isTrue());
    }
}
