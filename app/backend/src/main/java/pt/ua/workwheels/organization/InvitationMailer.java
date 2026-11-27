package pt.ua.workwheels.organization;

import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

/** Sends the activation link. The link carries only the single-use Authentik invitation token. */
@Component
class InvitationMailer {
    private final JavaMailSender sender;
    private final String publicUrl;
    private final String from;

    InvitationMailer(
            JavaMailSender sender,
            @Value("${work-wheels.public-url}") String publicUrl,
            @Value("${work-wheels.mail.from}") String from) {
        this.sender = sender;
        this.publicUrl = stripTrailingSlashes(publicUrl);
        this.from = from;
    }

    /**
     * A loop, not a regex: the pattern "/+$" backtracks quadratically on long runs of slashes
     * (Sonar java:S8786).
     */
    private static String stripTrailingSlashes(String url) {
        int end = url.length();
        while (end > 0 && url.charAt(end - 1) == '/') {
            end--;
        }
        return url.substring(0, end);
    }

    void send(String to, String name, UUID invitationToken) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject("Activate your Work Wheels account");
        message.setText(
                "Hello "
                        + name
                        + ",\n\nYou have been invited to Work Wheels. Activate your account and choose a password:\n\n"
                        + publicUrl
                        + "/if/flow/ww-invitation-enrollment/?itoken="
                        + invitationToken
                        + "\n\nThe link is valid for 72 hours and can be used once.\n");
        sender.send(message);
    }
}
