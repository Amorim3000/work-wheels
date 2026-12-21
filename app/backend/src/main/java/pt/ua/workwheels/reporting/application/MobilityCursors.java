package pt.ua.workwheels.reporting.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pt.ua.workwheels.reporting.domain.HistoryPosition;
import pt.ua.workwheels.reporting.domain.InvalidCursorException;

/**
 * WW-89 FR-003: an opaque history cursor bound to the subject and organization it was issued for,
 * signed with HMAC-SHA256. The cursor is only a position; every read still filters by the caller.
 * Without a configured key one is generated at start, so a restart only invalidates open cursors.
 */
@Component
public class MobilityCursors {
    private static final String ALGORITHM = "HmacSHA256";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final SecretKeySpec key;

    public MobilityCursors(@Value("${work-wheels.reporting.cursor-key:}") String configuredKey) {
        byte[] bytes;
        if (configuredKey == null || configuredKey.isBlank()) {
            bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
        } else {
            bytes = configuredKey.getBytes(StandardCharsets.UTF_8);
        }
        this.key = new SecretKeySpec(bytes, ALGORITHM);
    }

    public String issue(HistoryPosition position, String subject, UUID organizationId) {
        String payload =
                position.actualStart().getEpochSecond()
                        + ":"
                        + position.actualStart().getNano()
                        + "|"
                        + position.tripId()
                        + "|"
                        + organizationId
                        + "|"
                        + ENCODER.encodeToString(subject.getBytes(StandardCharsets.UTF_8));
        byte[] body = payload.getBytes(StandardCharsets.UTF_8);
        return ENCODER.encodeToString(body) + "." + ENCODER.encodeToString(sign(body));
    }

    public HistoryPosition read(String cursor, String subject, UUID organizationId) {
        try {
            int dot = cursor.indexOf('.');
            if (dot < 1 || dot != cursor.lastIndexOf('.')) throw invalid();
            byte[] body = DECODER.decode(cursor.substring(0, dot));
            byte[] signature = DECODER.decode(cursor.substring(dot + 1));
            if (!MessageDigest.isEqual(sign(body), signature)) throw invalid();
            String[] parts = new String(body, StandardCharsets.UTF_8).split("\\|", -1);
            if (parts.length != 4) throw invalid();
            String[] instant = parts[0].split(":", -1);
            if (instant.length != 2) throw invalid();
            UUID cursorOrganization = UUID.fromString(parts[2]);
            String cursorSubject = new String(DECODER.decode(parts[3]), StandardCharsets.UTF_8);
            if (!cursorOrganization.equals(organizationId) || !cursorSubject.equals(subject))
                throw invalid();
            return new HistoryPosition(
                    Instant.ofEpochSecond(Long.parseLong(instant[0]), Long.parseLong(instant[1])),
                    UUID.fromString(parts[1]));
        } catch (IllegalArgumentException | java.time.DateTimeException e) {
            throw invalid();
        }
    }

    private byte[] sign(byte[] body) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(body);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC-SHA256 is not available", e);
        }
    }

    private static InvalidCursorException invalid() {
        return new InvalidCursorException("The history cursor is not valid for this account");
    }
}
