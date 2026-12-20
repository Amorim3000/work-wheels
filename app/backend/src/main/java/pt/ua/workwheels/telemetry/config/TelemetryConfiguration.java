package pt.ua.workwheels.telemetry.config;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pt.ua.workwheels.fleet.api.FleetApi;
import pt.ua.workwheels.organization.api.TenantContext;
import pt.ua.workwheels.telemetry.adapter.mqtt.MqttHealthIndicator;
import pt.ua.workwheels.telemetry.adapter.mqtt.MqttTelemetryConsumer;
import pt.ua.workwheels.telemetry.adapter.mqtt.TelemetryMessageParser;
import pt.ua.workwheels.telemetry.adapter.persistence.JdbcFaultOutbox;
import pt.ua.workwheels.telemetry.adapter.persistence.JdbcLatestTelemetryStore;
import pt.ua.workwheels.telemetry.adapter.persistence.JdbcTelemetryAlerts;
import pt.ua.workwheels.telemetry.api.FreshnessPolicy;
import pt.ua.workwheels.telemetry.api.LatestTelemetry;
import pt.ua.workwheels.telemetry.api.LatestTelemetryQuery;
import pt.ua.workwheels.telemetry.api.TelemetryAlerts;
import pt.ua.workwheels.telemetry.application.LatestTelemetryService;
import pt.ua.workwheels.telemetry.application.TelemetryAlertService;
import pt.ua.workwheels.telemetry.application.TelemetryMetrics;
import pt.ua.workwheels.telemetry.application.TelemetryService;
import pt.ua.workwheels.telemetry.domain.AlertRules;
import pt.ua.workwheels.telemetry.domain.AlertStore;
import pt.ua.workwheels.telemetry.domain.FaultOutbox;
import pt.ua.workwheels.telemetry.domain.LatestTelemetryStore;
import pt.ua.workwheels.telemetry.domain.TelemetryIngestion;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TelemetryProperties.class)
class TelemetryConfiguration {
    @Bean
    LatestTelemetryStore latestTelemetryStore(
            JdbcClient jdbc,
            @Value("${work-wheels.telemetry.stale-after:PT50S}") Duration staleAfter) {
        // R-4: the stationary proof survives a gap between readings only up to the BR5 limit.
        return new JdbcLatestTelemetryStore(jdbc, staleAfter);
    }

    /**
     * The fault outbox (WW-28, decision E2); also published as {@code telemetry.api.PendingFaults}
     * for maintenance. Its table is not tenant-owned, so it needs no scope.
     */
    @Bean
    JdbcFaultOutbox faultOutbox(JdbcClient jdbc) {
        return new JdbcFaultOutbox(jdbc);
    }

    @Bean
    LatestTelemetryQuery latestTelemetryQuery(
            LatestTelemetryStore store,
            TelemetryProperties properties,
            TransactionTemplate transaction) {
        LatestTelemetryService service =
                new LatestTelemetryService(store, properties.lowBatteryPercent());
        // The read joins the vehicle table, which row-level security guards (ADR 0016). Keep the
        // caller's scope when there is one (a booking/search transaction); a job or a test without
        // a caller runs operator-scoped, as before. One transaction per call, and the batch call is
        // one SQL query, not a loop over findByVehicleId (A7).
        return new LatestTelemetryQuery() {
            @Override
            public Optional<LatestTelemetry> findByVehicleId(UUID vehicleId) {
                return inReadScope(() -> service.findByVehicleId(vehicleId));
            }

            @Override
            public Map<UUID, LatestTelemetry> findByVehicleIds(Collection<UUID> vehicleIds) {
                return inReadScope(() -> service.findByVehicleIds(vehicleIds));
            }

            private <T> T inReadScope(Supplier<T> work) {
                Supplier<T> inTransaction = () -> transaction.execute(status -> work.get());
                return TenantContext.current() == null
                        ? TenantContext.system(inTransaction)
                        : inTransaction.get();
            }
        };
    }

    /**
     * BR5, five publish intervals of 10 s, shared by every module that judges freshness (WW-117
     * FR-016).
     */
    @Bean
    FreshnessPolicy freshnessPolicy(
            @Value("${work-wheels.telemetry.stale-after:PT50S}") Duration staleAfter) {
        return new FreshnessPolicy(staleAfter);
    }

    /** WW-28 AC6. */
    @Bean
    AlertStore telemetryAlertStore(JdbcClient jdbc) {
        return new JdbcTelemetryAlerts(jdbc);
    }

    /**
     * WW-28 AC6: read and dismissed by a fleet manager's request, which already carries the
     * operator scope; one transaction per call.
     */
    @Bean
    TelemetryAlerts telemetryAlerts(
            AlertStore store,
            TelemetryProperties properties,
            FreshnessPolicy freshness,
            TransactionTemplate transaction) {
        TelemetryProperties.Alerts config = properties.alerts();
        FreshnessPolicy offline =
                config.offlineAfter() == null
                        ? freshness
                        : new FreshnessPolicy(config.offlineAfter());
        TelemetryAlertService service =
                new TelemetryAlertService(store, offline, config.window(), Clock.systemUTC());
        return new TelemetryAlerts() {
            @Override
            public Current current() {
                return transaction.execute(status -> service.current());
            }

            @Override
            public boolean dismiss(UUID alertId, String subject) {
                return Boolean.TRUE.equals(
                        transaction.execute(status -> service.dismiss(alertId, subject)));
            }
        };
    }

    /** WW-28 AC6 thresholds, or null when the alerts are switched off. */
    static AlertRules.Thresholds thresholds(TelemetryProperties properties) {
        TelemetryProperties.Alerts config = properties.alerts();
        return config.enabled()
                ? new AlertRules.Thresholds(
                        config.batteryDropPoints(),
                        config.batteryDropWindow(),
                        config.movementMinimumMeters())
                : null;
    }

    @Bean
    TelemetryMetrics telemetryMetrics(MeterRegistry registry) {
        return new TelemetryMetrics(registry);
    }

    /**
     * Ingestion exists only while a source is enabled, so contexts without MQTT need no FleetApi.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "work-wheels.telemetry.mqtt.enabled", havingValue = "true")
    static class MqttIngestion {
        @Bean
        TelemetryIngestion telemetryIngestion(
                FleetApi fleet,
                LatestTelemetryStore store,
                FaultOutbox faults,
                TelemetryMetrics metrics,
                TelemetryProperties properties,
                TransactionTemplate transaction,
                AlertStore alerts) {
            TelemetryService service =
                    new TelemetryService(
                            fleet,
                            store,
                            faults,
                            metrics,
                            Clock.systemUTC(),
                            properties.maxFutureSkew(),
                            MqttIngestion::afterCommit,
                            alerts,
                            thresholds(properties));
            // The upsert, the fault outbox rows and the vehicle block commit or roll back together.
            // The MQTT thread has no caller, so it states its scope explicitly (ADR 0016); it must
            // be bound before the transaction begins.
            return observation ->
                    TenantContext.system(
                            () -> transaction.execute(status -> service.ingest(observation)));
        }

        /** Ingestion always runs inside the transaction above; a rollback drops the task. */
        private static void afterCommit(Runnable task) {
            TransactionSynchronizationManager.registerSynchronization(
                    new TransactionSynchronization() {
                        @Override
                        public void afterCommit() {
                            task.run();
                        }
                    });
        }

        @Bean
        MqttTelemetryConsumer mqttTelemetryConsumer(
                TelemetryIngestion ingestion,
                TelemetryMetrics metrics,
                TelemetryProperties properties,
                MeterRegistry registry) {
            TelemetryProperties.Mqtt mqtt = properties.mqtt();
            MqttTelemetryConsumer consumer =
                    new MqttTelemetryConsumer(
                            mqtt.brokerUri(),
                            mqtt.clientId(),
                            mqtt.topicFilter(),
                            mqtt.keepAliveSeconds(),
                            new TelemetryMessageParser(mqtt.maxPayloadBytes()),
                            ingestion,
                            metrics);
            consumer.setCredentials(mqtt.username(), mqtt.password());
            // 1 while the broker accepted the subscription, else 0: the signal the MQTT outage
            // alert (WW-77) fires on.
            io.micrometer.core.instrument.Gauge.builder(
                            "telemetry.mqtt.subscribed", consumer, c -> c.isSubscribed() ? 1 : 0)
                    .register(registry);
            return consumer;
        }

        @Bean
        MqttHealthIndicator mqttHealthIndicator(MqttTelemetryConsumer consumer) {
            return new MqttHealthIndicator(consumer);
        }
    }
}
