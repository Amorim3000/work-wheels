package pt.ua.workwheels.organization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** Display names come from Authentik and are best effort: a failure never breaks the caller. */
class AuthentikPersonDirectoryTest {
    private final AuthentikClient authentik = mock(AuthentikClient.class);
    private final java.util.concurrent.atomic.AtomicReference<java.time.Instant> now =
            new java.util.concurrent.atomic.AtomicReference<>(
                    java.time.Instant.parse("2026-12-07T09:00:00Z"));
    private final java.time.Clock clock =
            new java.time.Clock() {
                public java.time.ZoneId getZone() {
                    return java.time.ZoneOffset.UTC;
                }

                public java.time.Clock withZone(java.time.ZoneId zone) {
                    return this;
                }

                public java.time.Instant instant() {
                    return now.get();
                }
            };
    private final AuthentikPersonDirectory directory =
            new AuthentikPersonDirectory(authentik, clock);

    @Test
    void returnsTheNameOfEachKnownSubjectAndOmitsTheOthers() {
        given(authentik.displayName("a")).willReturn(Optional.of("Ana"));
        given(authentik.displayName("b")).willReturn(Optional.empty());

        assertThat(directory.displayNames(List.of("a", "b")))
                .containsOnly(java.util.Map.entry("a", "Ana"));
    }

    @Test
    void aSubjectAuthentikRefusesHasNoNameButTheOthersAreStillAsked() {
        // The history of a telemetry ticket has the actor "telemetry", which Authentik rejects
        // with 400 because it is not a UUID; that must not hide the names of the people after it.
        given(authentik.displayName("telemetry"))
                .willThrow(
                        org.springframework.web.client.HttpClientErrorException.create(
                                org.springframework.http.HttpStatus.BAD_REQUEST,
                                "Bad Request",
                                org.springframework.http.HttpHeaders.EMPTY,
                                new byte[0],
                                null));
        given(authentik.displayName("a")).willReturn(Optional.of("Ana"));

        assertThat(directory.displayNames(List.of("telemetry", "a")))
                .containsOnly(java.util.Map.entry("a", "Ana"));
        assertThat(directory.displayNames(List.of("a", "telemetry")))
                .containsOnly(java.util.Map.entry("a", "Ana"));
        verify(authentik, times(1)).displayName("telemetry");
    }

    @Test
    void anUnreachableAuthentikGivesNoNamesInsteadOfAnError() {
        given(authentik.displayName(anyString())).willThrow(new IllegalStateException("down"));

        assertThat(directory.displayNames(List.of("a", "b"))).isEmpty();
    }

    @Test
    void aResolvedNameIsAskedForOnlyOnce() {
        given(authentik.displayName("a")).willReturn(Optional.of("Ana"));

        directory.displayNames(List.of("a"));
        directory.displayNames(List.of("a"));

        verify(authentik, times(1)).displayName("a");
    }

    @Test
    void aFailureIsNotAskedAgainStraightAwayButIsRetriedAfterAWhile() {
        given(authentik.displayName("a")).willThrow(new IllegalStateException("down"));

        directory.displayNames(List.of("a"));
        directory.displayNames(List.of("a"));
        verify(authentik, times(1)).displayName("a");

        now.set(now.get().plusSeconds(120));
        org.mockito.Mockito.doReturn(Optional.of("Ana")).when(authentik).displayName("a");

        assertThat(directory.displayNames(List.of("a"))).containsEntry("a", "Ana");
    }

    @Test
    void anUnknownSubjectIsNotAskedAgainStraightAway() {
        given(authentik.displayName("ghost")).willReturn(Optional.empty());

        directory.displayNames(List.of("ghost"));
        directory.displayNames(List.of("ghost"));

        verify(authentik, times(1)).displayName("ghost");
    }

    @Test
    void
            afterTheFirstFailureOfACallTheOtherSubjectsAreNotAskedSoAnUnreachableAuthentikCostsOneTimeout() {
        given(authentik.displayName(anyString())).willThrow(new IllegalStateException("down"));

        assertThat(directory.displayNames(List.of("a", "b", "c", "d"))).isEmpty();

        verify(authentik, times(1)).displayName(anyString());
    }

    @Test
    void anUnreachableAuthentikIsNotAskedAboutAnySubjectInTheNextMinuteNotJustTheOneThatFailed() {
        given(authentik.displayName(anyString())).willThrow(new IllegalStateException("down"));

        directory.displayNames(List.of("a", "b", "c"));
        directory.displayNames(List.of("b"));
        directory.displayNames(List.of("c"));

        verify(authentik, times(1)).displayName(anyString());

        now.set(now.get().plusSeconds(120));
        org.mockito.Mockito.doReturn(Optional.of("Bea")).when(authentik).displayName("b");

        assertThat(directory.displayNames(List.of("b"))).containsEntry("b", "Bea");
    }
}
