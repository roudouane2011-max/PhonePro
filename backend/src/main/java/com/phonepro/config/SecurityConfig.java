package com.phonepro.config;

import com.phonepro.security.JwtAuthenticationFilter;
import com.phonepro.security.LicenseEnforcementFilter;
import com.phonepro.service.LicensingService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.Arrays;
import java.util.List;

/**
 * PHASE 0 - rewritten.
 *
 * BEFORE:  .requestMatchers("/actuator/**", "/api/**").permitAll()  -> everything public
 * AFTER:   every /api/** call needs a valid Bearer token, except the auth endpoints
 *          and the public health check.
 *
 * The static HTML shell stays public on purpose: it contains no data, and the
 * security boundary is the API. assets/js/phonepro-api.js sends the user back to
 * login.html when a call returns 401.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final List<String> allowedOrigins;
    private final LicensingService licensingService;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthenticationFilter,
            LicensingService licensingService,
            @Value("${app.cors.allowed-origins:http://localhost:8095,http://127.0.0.1:8095}")
            String allowedOrigins) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.licensingService = licensingService;
        this.allowedOrigins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(csrf -> csrf.disable())          // stateless API + Bearer header, no cookies
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .headers(h -> h
                .frameOptions(f -> f.deny())
                .contentTypeOptions(c -> {})
            )
            .authorizeHttpRequests(auth -> auth
                // --- public ---
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/health").permitAll()
                .requestMatchers(HttpMethod.GET, "/actuator/health").permitAll()
                .requestMatchers("/", "/index.html", "/login.html", "/*.html").permitAll()
                .requestMatchers("/assets/**", "/favicon.ico", "/developer-emblem.png").permitAll()
                .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                // --- everything else needs a token ---
                .requestMatchers("/api/**").authenticated()
                .requestMatchers("/actuator/**").hasRole("OWNER")
                .anyRequest().authenticated()
            )
            .exceptionHandling(e -> e
                .authenticationEntryPoint((request, response, ex) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                        "{\"status\":401,\"error\":\"UNAUTHORIZED\",\"message\":\"الجلسة منتهية أو غير صالحة. يرجى تسجيل الدخول.\",\"path\":\""
                        + request.getRequestURI().replace("\"", "") + "\"}");
                })
                .accessDeniedHandler((request, response, ex) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write(
                        "{\"status\":403,\"error\":\"FORBIDDEN\",\"message\":\"لا تملك صلاحية لهذا الإجراء.\",\"path\":\""
                        + request.getRequestURI().replace("\"", "") + "\"}");
                })
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(new LicenseEnforcementFilter(licensingService), JwtAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(allowedOrigins);   // explicit list, never "*"
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "Accept", "X-Requested-With"));
        config.setExposedHeaders(List.of("Authorization"));
        config.setAllowCredentials(false);
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
