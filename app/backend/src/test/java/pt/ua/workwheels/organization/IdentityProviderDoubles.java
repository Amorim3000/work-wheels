package pt.ua.workwheels.organization;

import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Acceptance boundary doubles: Authentik (the external identity provider) and the invitation mail.
 * The acceptance suite has no Authentik; the WW-22 identity regression stubs only what an
 * invitation needs from it. Implemented by the Cucumber context configuration.
 */
@MockitoBean(types = {AuthentikClient.class, InvitationMailer.class})
public interface IdentityProviderDoubles {}
