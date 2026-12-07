package pt.ua.workwheels.maintenance.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import pt.ua.workwheels.maintenance.domain.StaleReading;
import pt.ua.workwheels.maintenance.domain.TicketPolicy;
import pt.ua.workwheels.maintenance.domain.TicketPolicy.InUseVehicle;
import pt.ua.workwheels.maintenance.domain.TicketPolicy.StricterRepeat;
import pt.ua.workwheels.maintenance.domain.TicketWorkPolicy;

/**
 * The settings that carry the open product decisions bind from configuration and default to the
 * documented choices.
 */
class MaintenancePropertiesTest {
    private static MaintenanceProperties bind(Map<String, String> source) {
        return new Binder(new MapConfigurationPropertySource(source))
                .bind("work-wheels.maintenance", MaintenanceProperties.class)
                .orElseGet(() ->
                        new Binder(
                                        new MapConfigurationPropertySource(
                                                Map.of("work-wheels.maintenance.sla-p1", "PT4H")))
                                .bind("work-wheels.maintenance", MaintenanceProperties.class)
                                .get());
    }

    @Test
    void withoutAnyConfigurationTheDefaultsAreTheDocumentedDecisions() {
        assertThat(bind(Map.of()).ticketPolicy()).isEqualTo(TicketPolicy.defaults());
        assertThat(bind(Map.of()).staleReading()).isEqualTo(StaleReading.SHOW_FLAGGED);
    }

    @Test
    void eachDecisionCanBeFlippedByConfigurationAlone() {
        MaintenanceProperties properties =
                bind(
                        Map.of(
                                "work-wheels.maintenance.in-use-vehicle", "MOVE_NOW",
                                "work-wheels.maintenance.stricter-repeat", "KEEP_EXISTING",
                                "work-wheels.maintenance.enforce-category-severity", "true",
                                "work-wheels.maintenance.stale-reading", "UNKNOWN"));

        assertThat(properties.ticketPolicy())
                .isEqualTo(
                        new TicketPolicy(
                                InUseVehicle.MOVE_NOW, StricterRepeat.KEEP_EXISTING, true));
    }

    @Test
    void theWw35DecisionsDefaultToTheDocumentedChoicesAndFlipByConfigurationAlone() {
        assertThat(bind(Map.of()).ticketWorkPolicy()).isEqualTo(TicketWorkPolicy.defaults());

        MaintenanceProperties flipped =
                bind(
                        Map.of(
                                "work-wheels.maintenance.resolve-from-assigned", "true",
                                "work-wheels.maintenance.release-fault-reading", "FRESH_ONLY"));

        assertThat(flipped.ticketWorkPolicy())
                .isEqualTo(new TicketWorkPolicy(true, TicketWorkPolicy.FaultReading.FRESH_ONLY));
    }
}
