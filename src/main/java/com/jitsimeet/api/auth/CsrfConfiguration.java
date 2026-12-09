package com.jitsimeet.api.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.boot.web.servlet.FilterRegistrationBean;

@Configuration
public class CsrfConfiguration {
    @Bean
    FilterRegistrationBean<SessionAuthenticationFilter> sessionFilterServletRegistration(SessionAuthenticationFilter filter) {
        var registration = new FilterRegistrationBean<>(filter);
        registration.setEnabled(false);
        return registration;
    }
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, SessionAuthenticationFilter sessionFilter, CsrfTokenRepository csrfTokenRepository) throws Exception {
        var handler=new CsrfTokenRequestAttributeHandler(); handler.setCsrfRequestAttributeName(null);
        http.csrf(c -> c.csrfTokenRepository(csrfTokenRepository)
            .csrfTokenRequestHandler(handler)
                .ignoringRequestMatchers(hostRoleCheckCsrfExemption(), mobileBearerCsrfExemption(), transcriptIngestCsrfExemption()))
            .authorizeHttpRequests(a -> a.requestMatchers("/admin/**").hasRole("ADMIN")
                .requestMatchers("/actuator/**").hasRole("ADMIN")
                .requestMatchers("/open/desktop/meetings", "/open/desktop/meetings/**").authenticated()
                .anyRequest().permitAll())
            .httpBasic(b -> b.disable()).formLogin(f -> f.disable())
            .addFilterBefore(sessionFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
    static RequestMatcher hostRoleCheckCsrfExemption() {
        return request -> {
            String contextPath = request.getContextPath();
            String path = request.getRequestURI().substring(contextPath == null ? 0 : contextPath.length());
            return path.startsWith("/internal/host-role/v1/");
        };
    }
    static RequestMatcher mobileBearerCsrfExemption() {
        return request -> {
            String contextPath = request.getContextPath();
            String path = request.getRequestURI().substring(contextPath == null ? 0 : contextPath.length());
            return path.startsWith("/auth/mobile/");
        };
    }
    static RequestMatcher transcriptIngestCsrfExemption() {
        return request -> {
            String contextPath = request.getContextPath();
            String path = request.getRequestURI().substring(contextPath == null ? 0 : contextPath.length());
            return path.equals("/internal/transcripts/v1");
        };
    }
    @Bean
    CsrfTokenRepository csrfTokenRepository() {
        var repository=CookieCsrfTokenRepository.withHttpOnlyFalse();
        repository.setCookiePath("/mapi"); repository.setCookieName("XSRF-TOKEN"); repository.setHeaderName("X-XSRF-TOKEN");
        repository.setSecure(true);
        repository.setCookieCustomizer(cookie -> cookie.sameSite("None"));
        return repository;
    }
}
