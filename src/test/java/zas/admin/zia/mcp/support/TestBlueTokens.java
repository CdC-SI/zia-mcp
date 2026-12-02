package zas.admin.zia.mcp.support;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Instant;
import java.util.Base64;

/**
 * Jetons Blue de test signés par une clé de « gateway » générée pour la JVM de test. Avec le profil {@code internal}
 * (zas-common-security-starter), les tests publient la clé publique ({@link #PUBLIC_KEY_PROPERTY}) et envoient
 * {@link #bearer()} dans l'en-tête {@code Blue} ; sans le profil, l'en-tête est seulement transmis aux outils.
 */
public final class TestBlueTokens {

    public static final String PUBLIC_KEY_PROPERTY = "zas.security.blue-token.public-key";

    private static final KeyPair GATEWAY_KEYS = generateRsaKeyPair();

    private TestBlueTokens() {
    }

    /** Clé publique de la gateway de test, encodée en Base64 (X.509). */
    public static String publicKey() {
        return Base64.getEncoder().encodeToString(GATEWAY_KEYS.getPublic().getEncoded());
    }

    /** Valeur de l'en-tête {@code Blue} : {@code Bearer <jwt>} valable cinq minutes. */
    public static String bearer() {
        return "Bearer " + token(Instant.now().plusSeconds(300));
    }

    private static String token(Instant expiration) {
        String subject = """
                {"userUID":"test-user","visa":"TST","firstname":"Test","lastname":"User","roles":[\
                "cn=USER,ou=DEV,ou=ZIA,ou=Applications,ou=Groups,dc=example,dc=org"]}""";
        String header = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
        String payload = "{\"sub\":\"%s\",\"exp\":%d}"
                .formatted(subject.replace("\"", "\\\""), expiration.getEpochSecond());
        String signingInput = base64Url(header.getBytes(StandardCharsets.UTF_8)) + "."
                + base64Url(payload.getBytes(StandardCharsets.UTF_8));
        try {
            Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initSign(GATEWAY_KEYS.getPrivate());
            signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + base64Url(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String base64Url(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static KeyPair generateRsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
