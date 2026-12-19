package com.orderflow.user.security;

import com.orderflow.user.entity.User;
import com.orderflow.user.repository.RefreshTokenRepository;
import com.orderflow.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class TokenIssuerTests {
    @Test
    void onlyRoleAuthoritiesBecomeJwtRoles() {
        var id = UUID.randomUUID();
        var users = mock(UserRepository.class);
        var account = mock(User.class);
        when(account.getId()).thenReturn(id);
        when(users.getReferenceById(id)).thenReturn(account);
        JwtEncoder encoder = params -> {
            assertThat(params.getClaims().getClaimAsStringList("roles")).containsExactly("CUSTOMER");
            return Jwt.withTokenValue("test").header("alg", "RS256").subject(id.toString()).build();
        };
        var issuer = new TokenIssuer(encoder, users, mock(RefreshTokenRepository.class),
                Duration.ofMinutes(15), Duration.ofDays(7));
        var principal = UsernamePasswordAuthenticationToken.authenticated(id.toString(), null,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"), new SimpleGrantedAuthority("SCOPE_read")));
        issuer.issue(principal);
    }

    @Test
    void rejectsInvalidTokenLifetimesAtStartup() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new TokenIssuer(null, null, null, Duration.ZERO, Duration.ofDays(1)));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new TokenIssuer(null, null, null, Duration.ofHours(1), Duration.ofHours(1)));
    }
}
