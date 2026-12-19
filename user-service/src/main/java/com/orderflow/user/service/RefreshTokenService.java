package com.orderflow.user.service;

import com.orderflow.user.dto.AuthResponse;
import com.orderflow.user.entity.RefreshToken;
import com.orderflow.user.exception.InvalidRefreshTokenException;
import com.orderflow.user.repository.RefreshTokenRepository;
import com.orderflow.user.security.TokenIssuer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Service
public class RefreshTokenService {
    private static final Logger log = LoggerFactory.getLogger(RefreshTokenService.class);
    private final RefreshTokenRepository tokens;
    private final TokenIssuer issuer;

    public RefreshTokenService(RefreshTokenRepository tokens, TokenIssuer issuer) {
        this.tokens = tokens;
        this.issuer = issuer;
    }

    // A replay must commit family revocation even though the HTTP response is 401.
    @Transactional(noRollbackFor = InvalidRefreshTokenException.class)
    public AuthResponse rotate(String rawToken) {
        var token = lockSession(rawToken).orElseThrow(InvalidRefreshTokenException::new);
        var now = Instant.now();
        if (token.getRevokedAt() != null) {
            tokens.revokeFamily(token.getFamilyId(), now);
            log.warn("Rejected reuse of revoked refresh token for user {}", token.getUser().getId());
            throw new InvalidRefreshTokenException();
        }
        if (!token.isActiveAt(now)) {
            throw new InvalidRefreshTokenException();
        }
        token.revoke(now);
        tokens.flush();
        return issuer.replace(token, now);
    }

    @Transactional
    public void logout(String rawToken) {
        lockSession(rawToken).ifPresent(token -> tokens.revokeFamily(token.getFamilyId(), Instant.now()));
    }

    private Optional<RefreshToken> lockSession(String rawToken) {
        var hash = TokenIssuer.digest(rawToken);
        // Always acquire the same account lock before reading any generation of a session.
        return tokens.lockOwner(hash).flatMap(ignored -> tokens.findByTokenHash(hash));
    }
}
