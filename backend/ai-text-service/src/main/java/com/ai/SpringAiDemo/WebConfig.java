package com.ai.SpringAiDemo;

import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Allows the React frontend (running on a different origin/port during
 * development, e.g. http://localhost:3000) to call this API.
 *
 * In development the React app also proxies requests through package.json's
 * "proxy" field, so this CORS config mainly matters if you run the frontend
 * with `npm start` without the proxy, or serve it from a different host in
 * production.
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Value("${AI_GATEWAY_ORIGIN:http://localhost:8095}")
    private String gatewayOrigin;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/**")
                .allowedOrigins(
                        "http://localhost:3000",
                        "http://127.0.0.1:3000",
                        gatewayOrigin,
                        "http://127.0.0.1:8095"
                )
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*");
    }
}
