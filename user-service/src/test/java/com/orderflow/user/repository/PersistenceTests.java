package com.orderflow.user.repository;

import com.orderflow.user.domain.Role;
import com.orderflow.user.entity.RefreshToken;
import com.orderflow.user.entity.User;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(showSql = false)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
class PersistenceTests {
    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final Instant ISSUED = Instant.parse("2026-01-01T00:00:00Z");
    private static final String HASH = "a".repeat(64);

    @Autowired UserRepository users;
    @Autowired RefreshTokenRepository tokens;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    private User saveCustomer() {
        return users.saveAndFlush(new User(" Sam ", " Sam@Example.org ", "test-hash"));
    }

    @Test
    void mapsCustomerAndFindsMixedCaseEmail() {
        var id = saveCustomer().getId();
        entityManager.clear();
        var customer = users.findByEmailIgnoreCase("SAM@example.org").orElseThrow();
        assertThat(customer.getId()).isEqualTo(id);
        assertThat(customer.getEmail()).isEqualTo("sam@example.org");
        assertThat(customer.getName()).isEqualTo("Sam");
        assertThat(customer.getRole()).isEqualTo(Role.CUSTOMER);
        assertThat(customer.getCreatedAt()).isNotNull();
        assertThat(customer.getUpdatedAt()).isNotNull();
    }

    @Test
    void databaseEnforcesCaseInsensitiveUniquenessEvenOutsideJpa() {
        saveCustomer();
        assertThatThrownBy(() -> jdbc.update("""
                insert into users (id, name, email, password_hash, role)
                values (gen_random_uuid(), 'Sam', 'SAM@example.org', 'test-hash', 'CUSTOMER')
                """)).isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    void loadsTokenUnderLockAndPreservesFirstRevocation() {
        var customer = saveCustomer();
        var family = UUID.randomUUID();
        var expiry = ISSUED.plusSeconds(60);
        var token = tokens.saveAndFlush(new RefreshToken(customer, HASH, family, ISSUED, expiry));
        entityManager.clear();
        var stored = tokens.findByTokenHash(HASH).orElseThrow();
        assertThat(stored.getId()).isEqualTo(token.getId());
        assertThat(stored.getFamilyId()).isEqualTo(family);
        assertThat(stored.getUser().getId()).isEqualTo(customer.getId());
        assertThat(entityManager.getLockMode(stored)).isEqualTo(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        assertThat(stored.isActiveAt(ISSUED)).isTrue();
        assertThat(stored.isActiveAt(expiry)).isFalse();
        stored.revoke(ISSUED.plusSeconds(5));
        stored.revoke(ISSUED.plusSeconds(10));
        entityManager.flush();
        entityManager.clear();
        var revoked = tokens.findByTokenHash(HASH).orElseThrow();
        assertThat(revoked.getRevokedAt()).isEqualTo(ISSUED.plusSeconds(5));
        assertThat(revoked.isActiveAt(ISSUED.plusSeconds(11))).isFalse();
    }

    @Test
    void rejectsDuplicateTokenHashesAcrossSessions() {
        var customer = saveCustomer();
        tokens.saveAndFlush(new RefreshToken(customer, HASH, UUID.randomUUID(), ISSUED, ISSUED.plusSeconds(60)));
        assertThatThrownBy(() -> tokens.saveAndFlush(new RefreshToken(customer, HASH,
                UUID.randomUUID(), ISSUED, ISSUED.plusSeconds(90))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("refresh_tokens_token_hash_key");
    }

    @Test
    void rejectsMalformedDigest() {
        var customer = saveCustomer();
        assertThatThrownBy(() -> tokens.saveAndFlush(new RefreshToken(customer, "invalid",
                UUID.randomUUID(), ISSUED, ISSUED.plusSeconds(60))))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("refresh_tokens_token_hash_check");
    }
}
