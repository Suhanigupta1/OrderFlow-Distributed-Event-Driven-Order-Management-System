package com.orderflow.user.security;

import com.orderflow.user.dto.AuthResponse;
import com.orderflow.user.entity.RefreshToken;
import com.orderflow.user.entity.User;
import com.orderflow.user.repository.RefreshTokenRepository;
import com.orderflow.user.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class TokenIssuer {
    private final SecureRandom random = new SecureRandom();
    private final JwtEncoder encoder;
    private final UserRepository users;
    private final RefreshTokenRepository tokens;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public TokenIssuer(JwtEncoder encoder, UserRepository users, RefreshTokenRepository tokens,
                       @Value("${orderflow.jwt.access-ttl:15m}") Duration accessTtl,
                       @Value("${orderflow.jwt.refresh-ttl:7d}") Duration refreshTtl) {
        if (accessTtl.toSeconds() < 1 || refreshTtl.compareTo(accessTtl) <= 0) {
            throw new IllegalArgumentException("Require 1 second <= access TTL < refresh TTL");
        }
        this.encoder = encoder;
        this.users = users;
        this.tokens = tokens;
        this.accessTtl = accessTtl;
        this.refreshTtl = refreshTtl;
    }

    public AuthResponse issue(Authentication principal) {
        var now = Instant.now();
        var roles = principal.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .filter(value -> value != null && value.startsWith("ROLE_"))
                .map(value -> value.substring("ROLE_".length()))
                .toList();
        var user = users.getReferenceById(UUID.fromString(principal.getName()));
        return issuePair(user, roles, UUID.randomUUID(), now, now.plus(refreshTtl));
    }

    public AuthResponse replace(RefreshToken previous, Instant now) {
        var user = previous.getUser();
        return issuePair(user, List.of(user.getRole().name()), previous.getFamilyId(), now, previous.getExpiresAt());
    }

    private AuthResponse issuePair(User user, List<String> roles, UUID family, Instant now, Instant expiry) {
        var claims = JwtClaimsSet.builder()
                .issuer(JwtConfig.ISSUER).audience(List.of(JwtConfig.AUDIENCE))
                .subject(user.getId().toString()).id(UUID.randomUUID().toString())
                .issuedAt(now).expiresAt(now.plus(accessTtl)).claim("roles", roles).build();
        var header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        var access = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        var refresh = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new RefreshToken(user, digest(refresh), family, now, expiry));
        return new AuthResponse(access, refresh, "Bearer", accessTtl.toSeconds());
    }

    public static String digest(String token) {
        try {
            var hash = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
