package com.orderflow.user.repository;

import com.orderflow.user.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID> {
    @Transactional
    @Modifying
    @Query(value = """
            INSERT INTO users (id, name, email, password_hash, role)
            VALUES (:id, :name, :email, :hash, 'CUSTOMER')
            ON CONFLICT (lower(email)) DO NOTHING
            """, nativeQuery = true)
    int insertCustomer(@Param("id") UUID id, @Param("name") String name,
                       @Param("email") String email, @Param("hash") String hash);

    @Query("select u from User u where lower(u.email) = lower(:email)")
    Optional<User> findByEmailIgnoreCase(@Param("email") String email);
}
