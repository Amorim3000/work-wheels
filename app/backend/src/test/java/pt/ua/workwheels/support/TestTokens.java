package pt.ua.workwheels.support;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

/**
 * Mints real RS256-signed access tokens shaped like the ones Authentik issues (sub = username,
 * groups claim). Pair with {@link TestJwtConfiguration}, which validates them with the production
 * issuer and audience rules. These are test identities; they prove the API's authorization, not
 * Authentik itself.
 */
public final class TestTokens {
    public static final String ISSUER = "https://authentik.test/application/o/work-wheels/";
    public static final String AUDIENCE = "work-wheels-api";
    static final RSAPublicKey PUBLIC_KEY;
    private static final RSAPrivateKey PRIVATE_KEY;

    static {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair pair = generator.generateKeyPair();
            PUBLIC_KEY = (RSAPublicKey) pair.getPublic();
            PRIVATE_KEY = (RSAPrivateKey) pair.getPrivate();
        } catch (java.security.GeneralSecurityException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private TestTokens() {}

    /** The four synthetic personas of the local Authentik blueprint. */
    public static String fleetManager() {
        return token("ines.duarte", "work-wheels-fleet-manager");
    }

    public static String clientManager() {
        return token("rui.tavares", "work-wheels-client-manager");
    }

    public static String employee() {
        return token("marta.oliveira", "work-wheels-employee");
    }

    public static String technician() {
        return token("carlos.mendes", "work-wheels-technician");
    }

    public static String admin() {
        return token("platform.admin", "work-wheels-admin");
    }

    /** An ID token for the same identity: same key, issuer and audience, but no `scope` claim. */
    public static String idToken(String username, String... groups) {
        return sign(
                new JWTClaimsSet.Builder()
                        .issuer(ISSUER)
                        .subject(username)
                        .audience(AUDIENCE)
                        .issueTime(Date.from(Instant.now()))
                        .expirationTime(Date.from(Instant.now().plusSeconds(300)))
                        .claim("groups", List.of(groups))
                        .build());
    }

    /**
     * An access token with extra claims (an invitation's first sign-in: ww_invite, ww_role, email).
     */
    public static String tokenWithClaims(
            String username, java.util.Map<String, Object> extra, String... groups) {
        Instant now = Instant.now();
        JWTClaimsSet.Builder claims =
                new JWTClaimsSet.Builder()
                        .issuer(ISSUER)
                        .subject(username)
                        .audience(AUDIENCE)
                        .issueTime(Date.from(now))
                        .expirationTime(Date.from(now.plusSeconds(300)))
                        .claim("groups", List.of(groups))
                        .claim("scope", "openid profile email");
        extra.forEach(claims::claim);
        return sign(claims.build());
    }

    public static String token(String username, String... groups) {
        try {
            Instant now = Instant.now();
            JWTClaimsSet claims =
                    new JWTClaimsSet.Builder()
                            .issuer(ISSUER)
                            .subject(username)
                            .audience(AUDIENCE)
                            .issueTime(Date.from(now))
                            .expirationTime(Date.from(now.plusSeconds(300)))
                            .claim("groups", List.of(groups))
                            .claim("scope", "openid profile email")
                            .build();
            return sign(claims);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Cannot sign test token", e);
        }
    }

    /** A token that breaks exactly one validation rule; see {@link Defect}. */
    public static String defective(String username, Defect defect, String... groups) {
        Instant now = Instant.now();
        JWTClaimsSet claims =
                new JWTClaimsSet.Builder()
                        .issuer(
                                defect == Defect.OTHER_ISSUER
                                        ? "https://other.test/application/o/work-wheels/"
                                        : ISSUER)
                        .subject(username)
                        .audience(defect == Defect.OTHER_AUDIENCE ? "another-api" : AUDIENCE)
                        .issueTime(Date.from(now.minusSeconds(600)))
                        // The decoder allows 60 s of clock difference.
                        .expirationTime(
                                Date.from(
                                        defect == Defect.EXPIRED
                                                ? now.minusSeconds(61)
                                                : now.plusSeconds(300)))
                        .claim("groups", List.of(groups))
                        .claim("scope", "openid profile email")
                        .build();
        if (defect == Defect.UNSIGNED) {
            return new com.nimbusds.jwt.PlainJWT(claims).serialize();
        }
        String signed = sign(claims);
        if (defect == Defect.BAD_SIGNATURE) {
            int at = signed.lastIndexOf('.') + 1;
            return signed.substring(0, at)
                    + (signed.charAt(at) == 'A' ? 'B' : 'A')
                    + signed.substring(at + 1);
        }
        return signed;
    }

    public enum Defect {
        EXPIRED,
        OTHER_ISSUER,
        OTHER_AUDIENCE,
        BAD_SIGNATURE,
        UNSIGNED
    }

    static String sign(JWTClaimsSet claims) {
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), claims);
            jwt.sign(new RSASSASigner(PRIVATE_KEY));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Cannot sign test token", e);
        }
    }
}
