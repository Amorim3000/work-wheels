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
    private final AuthentikPersonDirectory directory = new AuthentikPersonDirectory(authentik);

    @Test
    void returnsTheNameOfEachKnownSubjectAndOmitsTheOthers() {
        given(authentik.displayName("a")).willReturn(Optional.of("Ana"));
        given(authentik.displayName("b")).willReturn(Optional.empty());

        assertThat(directory.displayNames(List.of("a", "b")))
                .containsOnly(java.util.Map.entry("a", "Ana"));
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
}
