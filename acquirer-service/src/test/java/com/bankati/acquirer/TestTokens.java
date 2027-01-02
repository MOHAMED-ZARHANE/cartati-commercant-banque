package com.bankati.acquirer;

import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

/** Joue le rôle de user-service : signe de vrais jetons, avec une clé créée pour les tests. */
public final class TestTokens {

    private static final RSAKey KEY = newKey();

    /** Ce que user-service publie sur /.well-known/jwks.json : la partie publique de la clé seulement. */
    public static final String PUBLIC_KEYS = new JWKSet(KEY.toPublicJWK()).toString();

    private TestTokens() {
    }

    public static String of(String role, UUID userId) {
        return sign(KEY, role, userId, "cartati-front", Instant.now().plusSeconds(600));
    }

    public static String expired(UUID userId) {
        return sign(KEY, "COMMERCANT", userId, "cartati-front", Instant.now().minusSeconds(600));
    }

    /** Par exemple le jeton d'un compte qui doit d'abord changer son mot de passe. */
    public static String forAudience(String audience, UUID userId) {
        return sign(KEY, "COMMERCANT", userId, audience, Instant.now().plusSeconds(600));
    }

    /** Un jeton fabriqué par quelqu'un d'autre : même numéro de clé, mais pas la même clé. */
    public static String forged(UUID userId) {
        return sign(newKey(), "COMMERCANT", userId, "cartati-front", Instant.now().plusSeconds(600));
    }

    private static String sign(RSAKey key, String role, UUID userId, String audience, Instant expiresAt) {
        try {
            SignedJWT token = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
                    new JWTClaimsSet.Builder().issuer("cartati-user-service").subject(userId.toString())
                            .audience(audience).claim("role", role)
                            .issueTime(Date.from(expiresAt.minusSeconds(1800)))
                            .expirationTime(Date.from(expiresAt)).build());
            token.sign(new RSASSASigner(key));
            return token.serialize();
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static RSAKey newKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test").generate();
        } catch (JOSEException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
