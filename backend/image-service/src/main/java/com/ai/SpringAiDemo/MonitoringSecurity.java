package com.ai.SpringAiDemo;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;

@Configuration
@Profile("monitoring")
public class MonitoringSecurity {
    @Bean
    @Order(0)
    SecurityFilterChain metricsSecurity(HttpSecurity http,
            @Value("${MONITORING_PASSWORD}") String password) throws Exception {
        if (password.length() < 24) throw new IllegalArgumentException("Monitoring password must contain at least 24 characters");
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        var user = User.withUsername("prometheus").password(encoder.encode(password)).roles("METRICS").build();
        var provider = new DaoAuthenticationProvider(new InMemoryUserDetailsManager(user));
        provider.setPasswordEncoder(encoder);
        return http.securityMatcher("/actuator/prometheus")
            .authenticationProvider(provider)
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.anyRequest().hasRole("METRICS"))
            .httpBasic(Customizer.withDefaults())
            .build();
    }
}
