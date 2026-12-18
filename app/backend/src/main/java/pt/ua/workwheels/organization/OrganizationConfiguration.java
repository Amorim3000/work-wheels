package pt.ua.workwheels.organization;

import jakarta.persistence.EntityManagerFactory;
import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Also enables scheduling for the WW-86 identity synchronization retry (AccountIdentitySync). */
@Configuration(proxyBeanMethods = false)
@org.springframework.scheduling.annotation.EnableScheduling
class OrganizationConfiguration {
    @Bean
    @ConditionalOnMissingBean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Replaces Boot's JpaTransactionManager so every transaction carries the tenant scope for
     * row-level security (ADR 0016).
     */
    @Bean
    TenantTransactionManager transactionManager(
            EntityManagerFactory entityManagerFactory, DataSource dataSource) {
        return new TenantTransactionManager(entityManagerFactory, dataSource);
    }
}
