package com.laptopoptimizer.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Keeps local localhost access friction-free by default (optimizer.auth-enabled=false),
 * and enables login protection for public deployments when optimizer.auth-enabled=true.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, OptimizerProperties properties) throws Exception {
        http.headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()));
        http.csrf(csrf -> csrf.ignoringRequestMatchers("/api/**", "/h2-console/**"));

        if (properties.isAuthEnabled()) {
            http.authorizeHttpRequests(auth -> auth
                    .requestMatchers("/actuator/health").permitAll()
                    .anyRequest().authenticated()
            );
            http.formLogin(Customizer.withDefaults());
            http.httpBasic(Customizer.withDefaults());
        } else {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        }
        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public UserDetailsService userDetailsService(OptimizerProperties properties, PasswordEncoder encoder) {
        if (!properties.isAuthEnabled()) {
            return new InMemoryUserDetailsManager();
        }
        if (properties.getAdminPassword() == null || properties.getAdminPassword().isBlank()) {
            throw new IllegalStateException(
                    "ADMIN_PASSWORD (optimizer.admin-password) must be configured when optimizer.auth-enabled=true"
            );
        }
        UserDetails admin = User.builder()
                .username(properties.getAdminUsername() == null || properties.getAdminUsername().isBlank()
                        ? "admin"
                        : properties.getAdminUsername())
                .password(encoder.encode(properties.getAdminPassword()))
                .roles("ADMIN")
                .build();
        return new InMemoryUserDetailsManager(admin);
    }
}
