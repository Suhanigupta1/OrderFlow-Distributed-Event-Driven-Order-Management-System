package com.orderflow.user.security;

import com.orderflow.user.repository.UserRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;

@Configuration(proxyBeanMethods = false)
class PasswordAuthentication {
    @Bean
    UserDetailsService customers(UserRepository users) {
        return email -> {
            var account = users.findByEmailIgnoreCase(email)
                    .orElseThrow(() -> new UsernameNotFoundException("Unknown account"));
            // Use the immutable account ID as the authenticated principal.
            return User.withUsername(account.getId().toString())
                    .password(account.getPasswordHash())
                    .roles(account.getRole().name())
                    .build();
        };
    }

    @Bean
    AuthenticationManager authenticationManager(UserDetailsService customers, PasswordEncoder passwords) {
        var provider = new DaoAuthenticationProvider(customers);
        provider.setPasswordEncoder(passwords);
        return new ProviderManager(provider);
    }
}
