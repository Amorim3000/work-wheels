package pt.ua.workwheels.reporting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import pt.ua.workwheels.reporting.application.MobilityCursors;
import pt.ua.workwheels.reporting.domain.HistoryPosition;
import pt.ua.workwheels.reporting.domain.InvalidCursorException;

/** WW-89 FR-003: the history cursor is bound to its subject and organization and signed. */
class MobilityCursorsTest {
    private static final UUID ORG = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
    private static final HistoryPosition AT =
            new HistoryPosition(
                    Instant.parse("2026-12-18T10:15:30.123456Z"),
                    UUID.fromString("10000000-0000-0000-0000-000000000001"));

    private final MobilityCursors cursors = new MobilityCursors("unit-test-key");

    @Test
    void theIssuerReadsItsOwnPositionBackExactly() {
        String cursor = cursors.issue(AT, "marta|odd:subject", ORG);

        assertThat(cursors.read(cursor, "marta|odd:subject", ORG)).isEqualTo(AT);
    }

    @Test
    void anotherSubjectOrOrganizationIsRefused() {
        String cursor = cursors.issue(AT, "marta", ORG);

        assertThatThrownBy(() -> cursors.read(cursor, "rui", ORG))
                .isInstanceOf(InvalidCursorException.class);
        assertThatThrownBy(() -> cursors.read(cursor, "marta", UUID.randomUUID()))
                .isInstanceOf(InvalidCursorException.class);
    }

    @Test
    void anAlteredOrForeignCursorIsRefused() {
        String cursor = cursors.issue(AT, "marta", ORG);
        String body = cursor.substring(0, cursor.indexOf('.'));
        String forged = new MobilityCursors("another-key").issue(AT, "marta", ORG);

        for (String bad :
                new String[] {
                    forged,
                    body + "." + "AAAA",
                    body,
                    "x.y.z",
                    "",
                    "%%%.%%%",
                    cursor.replace('.', '-')
                }) {
            assertThatThrownBy(() -> cursors.read(bad, "marta", ORG))
                    .as(bad)
                    .isInstanceOf(InvalidCursorException.class);
        }
    }

    @Test
    void withoutAConfiguredKeyEachInstanceSignsWithItsOwnRandomKey() {
        String cursor = new MobilityCursors("").issue(AT, "marta", ORG);

        assertThatThrownBy(() -> new MobilityCursors("").read(cursor, "marta", ORG))
                .isInstanceOf(InvalidCursorException.class);
    }
}
