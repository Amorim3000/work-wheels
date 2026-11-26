package pt.ua.workwheels.telemetry;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import pt.ua.workwheels.telemetry.domain.FaultCatalog;

/** ADR 0013 severity. The code table itself is PROPOSED (not confirmed by the product owner). */
class FaultCatalogTest {
    @ParameterizedTest
    @ValueSource(strings = {"E10", "E20", "E30", "E42"})
    void safetyCodesBlock(String code) {
        assertThat(FaultCatalog.blocks(List.of(code))).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"C01", "C02", "c01", " C02 "})
    void cosmeticCodesDoNotBlock(String code) {
        assertThat(FaultCatalog.blocks(List.of(code))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"X99", "E", "brakes", "C03"})
    void unknownCodesBlockBecauseFailSafe(String code) {
        assertThat(FaultCatalog.blocks(List.of(code))).isTrue();
    }

    @Test
    void oneBlockingOrUnknownCodeAmongCosmeticOnesBlocks() {
        assertThat(FaultCatalog.blocks(List.of("C01", "E10"))).isTrue();
        assertThat(FaultCatalog.blocks(List.of("C01", "X99"))).isTrue();
        assertThat(FaultCatalog.blocks(List.of("C01", "C02"))).isFalse();
    }

    @Test
    void noCodesNeverBlock() {
        assertThat(FaultCatalog.blocks(List.of())).isFalse();
    }
}
