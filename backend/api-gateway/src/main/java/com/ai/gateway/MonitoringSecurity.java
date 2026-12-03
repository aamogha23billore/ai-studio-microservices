package com.ai.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.web.server.util.matcher.ServerWebExchangeMatchers;
import org.springframework.security.authentication.UserDetailsRepositoryReactiveAuthenticationManager;
import org.springframework.security.core.userdetails.MapReactiveUserDetailsService;

@Configuration
@Profile("monitoring")
public class MonitoringSecurity {
    @Bean
    @Order(0)
    SecurityWebFilterChain metricsSecurity(ServerHttpSecurity http,
            @Value("${MONITORING_PASSWORD}") String password) throws Exception {
        if (password.length() < 24) throw new IllegalArgumentException("Monitoring password must contain at least 24 characters");
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        var user = User.withUsername("prometheus").password(encoder.encode(password)).roles("METRICS").build();
        var manager = new UserDetailsRepositoryReactiveAuthenticationManager(new MapReactiveUserDetailsService(user));
        manager.setPasswordEncoder(encoder);
        return http.securityMatcher(ServerWebExchangeMatchers.pathMatchers("/actuator/prometheus"))
            .authenticationManager(manager)
            .authorizeExchange(a -> a.anyExchange().hasRole("METRICS"))
            .httpBasic(Customizer.withDefaults())
            .build();
    }
}
