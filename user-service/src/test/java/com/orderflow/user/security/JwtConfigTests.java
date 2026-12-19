package com.orderflow.user.security;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class JwtConfigTests {
    @Test
    void suppliedPrivateKeyKeepsTheSameVerificationKeyAcrossRestarts() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        var pair = generator.generateKeyPair();
        var pem = "-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder().encodeToString(pair.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----\n";
        var file = new ByteArrayResource(pem.getBytes(StandardCharsets.US_ASCII));
        assertThat(new JwtConfig().signingKey(file).toRSAPublicKey()).isEqualTo(pair.getPublic());
        assertThat(new JwtConfig().signingKey(file).toRSAPublicKey()).isEqualTo(pair.getPublic());
    }
}
