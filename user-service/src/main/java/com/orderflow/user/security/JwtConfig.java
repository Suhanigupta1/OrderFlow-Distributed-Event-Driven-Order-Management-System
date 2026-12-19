package com.orderflow.user.security;

import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.JWKSet;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Configuration(proxyBeanMethods = false)
public class JwtConfig {
    static final String ISSUER = "orderflow-user-service";
    static final String AUDIENCE = "orderflow-api";

    @Bean
    RSAKey signingKey(@Value("${orderflow.jwt.private-key:#{null}}") Resource file)
            throws GeneralSecurityException, IOException {
        RSAPrivateCrtKey key;
        if (file == null) {
            LoggerFactory.getLogger(JwtConfig.class).warn("Using ephemeral RSA key for local development");
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            key = (RSAPrivateCrtKey) generator.generateKeyPair().getPrivate();
        } else {
            try (var stream = file.getInputStream()) {
                key = (RSAPrivateCrtKey) RsaKeyConverters.pkcs8().convert(stream);
            }
        }
        if (key == null || key.getModulus().bitLength() < 2048) {
            throw new IllegalArgumentException("An RSA private key of at least 2048 bits is required");
        }
        var spec = new RSAPublicKeySpec(key.getModulus(), key.getPublicExponent());
        var publicKey = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(spec);
        return new RSAKey.Builder(publicKey).privateKey(key).build();
    }

    @Bean
    JwtEncoder jwtEncoder(RSAKey key) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    @Bean
    JwtDecoder jwtDecoder(RSAKey key) throws com.nimbusds.jose.JOSEException {
        var decoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO),
                new JwtIssuerValidator(ISSUER),
                new JwtClaimValidator<List<String>>("aud", aud -> aud != null && aud.contains(AUDIENCE)),
                new JwtClaimValidator<Instant>("exp", exp -> exp != null),
                new JwtClaimValidator<String>("sub", JwtConfig::isAccountId)));
        return decoder;
    }

    private static boolean isAccountId(String subject) {
        if (subject == null) return false;
        try {
            return UUID.fromString(subject).toString().equalsIgnoreCase(subject);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
