package pt.ua.workwheels.booking.domain;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class BlockedDecisionTest {
    @Test
    void anyOpenBlockingTicketOrBlockingOrUnknownFaultBlocksReturn() {
        assertTrue(BlockedDecision.blocks(true, List.of()));
        assertTrue(BlockedDecision.blocks(false, List.of("C01", "E10")));
        assertTrue(BlockedDecision.blocks(false, List.of("NEW_CODE")));
    }

    @Test
    void cosmeticFaultsDoNotBlockReturn() {
        assertFalse(BlockedDecision.blocks(false, List.of("C01", "C02")));
        assertFalse(BlockedDecision.blocks(false, List.of()));
    }
}
