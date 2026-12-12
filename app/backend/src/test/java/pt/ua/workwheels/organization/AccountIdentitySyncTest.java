package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/** The retry backoff of the Authentik synchronization (WW-86 FR-012): exponential and bounded. */
class AccountIdentitySyncTest {
    private final AccountIdentitySync sync =
            new AccountIdentitySync(
                    mock(JdbcClient.class),
                    mock(TransactionTemplate.class),
                    mock(AuthentikClient.class),
                    Clock.systemUTC(),
                    Duration.ofSeconds(60),
                    Duration.ofSeconds(30),
                    Duration.ofMinutes(30));

    @Test
    void theFirstAttemptDoesNotWaitAndLaterOnesDoubleUpToTheBound() {
        assertThat(sync.backoff(0)).isZero();
        assertThat(sync.backoff(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(sync.backoff(2)).isEqualTo(Duration.ofSeconds(60));
        assertThat(sync.backoff(3)).isEqualTo(Duration.ofSeconds(120));
        assertThat(sync.backoff(7)).isEqualTo(Duration.ofMinutes(30));
        assertThat(sync.backoff(10_000)).isEqualTo(Duration.ofMinutes(30));
    }
}
