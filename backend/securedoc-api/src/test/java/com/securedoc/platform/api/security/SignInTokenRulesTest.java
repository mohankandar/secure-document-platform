package com.securedoc.platform.api.security;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.util.Base64URL;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Hardening (task 0051): the sign-in decoder LexaVault really uses ({@link SecurityConfig#jwtDecoder}, which reads the
 * login system's published details and keys) takes only tokens signed with one of the login system's keys, for this
 * audience, from this issuer and in their time. A local stand-in login system publishes one key.
 */
class SignInTokenRulesTest {
    private static final String AUDIENCE = "lexavault-api";
    private static final String KEY_ID = "login-key-1";

    private static HttpServer login;
    private static String issuer;
    private static KeyPair loginKeys;
    private static KeyPair otherKeys;
    private static JwtDecoder decoder;

    @BeforeAll
    static void start() throws Exception {
        loginKeys = rsa();
        otherKeys = rsa();
        login = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        issuer = "http://127.0.0.1:" + login.getAddress().getPort() + "/realms/proof";
        String keys = new JWKSet(new RSAKey.Builder((RSAPublicKey) loginKeys.getPublic()).keyID(KEY_ID).build()).toString();
        String discovery = "{\"issuer\":\"" + issuer + "\",\"jwks_uri\":\"" + issuer + "/keys\","
                + "\"authorization_endpoint\":\"" + issuer + "/auth\",\"token_endpoint\":\"" + issuer + "/token\","
                + "\"subject_types_supported\":[\"public\"],\"id_token_signing_alg_values_supported\":[\"RS256\"]}";
        login.createContext("/realms/proof/.well-known/openid-configuration", x -> answer(x, discovery));
        login.createContext("/realms/proof/keys", x -> answer(x, keys));
        login.start();

        SecurityProperties properties = new SecurityProperties();
        properties.getOidc().setIssuerUri(issuer);
        properties.getOidc().setAudience(AUDIENCE);
        decoder = new SecurityConfig().jwtDecoder(properties);
    }

    @AfterAll
    static void stop() {
        login.stop(0);
    }

    @Test
    void aTokenSignedWithTheLoginSystemsKeyIsTaken() throws Exception {
        assertEquals("person-1", decoder.decode(signed(claims().build(), loginKeys, KEY_ID)).getSubject());
    }

    @Test
    void aTokenWithoutASignatureIsRefused() {
        String unsigned = new PlainJWT(claims().build()).serialize();
        assertThrows(JwtException.class, () -> decoder.decode(unsigned));
        // The same with the header saying none and an empty signature part.
        String[] parts = assertDoesNotThrow(() -> signed(claims().build(), loginKeys, KEY_ID)).split("\\.");
        String none = Base64URL.encode("{\"alg\":\"none\",\"kid\":\"" + KEY_ID + "\"}").toString();
        assertThrows(JwtException.class, () -> decoder.decode(none + "." + parts[1] + "."));
        assertThrows(JwtException.class, () -> decoder.decode(none + "." + parts[1] + "." + parts[2]));
    }

    @Test
    void aTokenWhoseContentChangedAfterSigningIsRefused() throws Exception {
        String[] parts = signed(claims().build(), loginKeys, KEY_ID).split("\\.");
        String changed = Base64URL.encode(claims().subject("person-2").claim("groups", List.of("TenantITAdmins"))
                .build().toString()).toString();
        assertThrows(JwtException.class, () -> decoder.decode(parts[0] + "." + changed + "." + parts[2]));
    }

    @Test
    void aTokenSignedWithAnyOtherKeyOrMethodIsRefused() throws Exception {
        // Another key, under the login system's key name and under a name it does not publish.
        assertThrows(JwtException.class, () -> decoder.decode(signed(claims().build(), otherKeys, KEY_ID)));
        assertThrows(JwtException.class, () -> decoder.decode(signed(claims().build(), otherKeys, "unknown-key")));
        // A shared-secret signature made with the published key's own bytes.
        SignedJWT hmac = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(KEY_ID).build(), claims().build());
        byte[] publicBytes = new RSAKey.Builder((RSAPublicKey) loginKeys.getPublic()).build().toJSONString()
                .getBytes(StandardCharsets.UTF_8);
        hmac.sign(new MACSigner(publicBytes));
        assertThrows(JwtException.class, () -> decoder.decode(hmac.serialize()));
    }

    @Test
    void aTokenForAnotherAudienceOrIssuerOrOutOfTimeIsRefused() {
        assertThrows(JwtException.class, () -> decoder.decode(signed(claims().audience("other-api").build(), loginKeys, KEY_ID)));
        assertThrows(JwtException.class, () -> decoder.decode(signed(claims().issuer(issuer + "-other").build(), loginKeys, KEY_ID)));
        assertThrows(JwtException.class, () -> decoder.decode(signed(claims()
                .issueTime(Date.from(Instant.now().minusSeconds(900))).expirationTime(Date.from(Instant.now().minusSeconds(600)))
                .build(), loginKeys, KEY_ID)));
        assertThrows(JwtException.class, () -> decoder.decode(signed(claims()
                .notBeforeTime(Date.from(Instant.now().plusSeconds(600))).build(), loginKeys, KEY_ID)));
        assertThrows(JwtException.class, () -> decoder.decode("not-a-token"));
    }

    private static JWTClaimsSet.Builder claims() {
        Instant now = Instant.now();
        return new JWTClaimsSet.Builder().issuer(issuer).subject("person-1").audience(AUDIENCE)
                .issueTime(Date.from(now.minusSeconds(5))).expirationTime(Date.from(now.plusSeconds(300)));
    }

    private static String signed(JWTClaimsSet claims, KeyPair keys, String keyId) throws Exception {
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keyId).type(JOSEObjectType.JWT).build(), claims);
        jwt.sign(new RSASSASigner((RSAPrivateKey) keys.getPrivate()));
        return jwt.serialize();
    }

    private static KeyPair rsa() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static void answer(com.sun.net.httpserver.HttpExchange exchange, String body) throws java.io.IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (var out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
