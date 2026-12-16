package pt.ua.workwheels.organization;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.springframework.context.ApplicationContext;

/**
 * Lets acceptance steps outside this package use the mail double, whose type is package-private
 * ({@link IdentityProviderDoubles}).
 */
public final class MailerProbe {
    private MailerProbe() {}

    public static void clear(ApplicationContext context) {
        clearInvocations(context.getBean(InvitationMailer.class));
    }

    public static void verifyNoMailTo(ApplicationContext context, String to) {
        verify(context.getBean(InvitationMailer.class), never()).send(eq(to), anyString(), any());
    }
}
