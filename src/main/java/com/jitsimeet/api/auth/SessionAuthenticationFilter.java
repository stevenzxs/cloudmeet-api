package com.jitsimeet.api.auth;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

@Component
public class SessionAuthenticationFilter extends OncePerRequestFilter {
    private final AuthService auth;
    private final SessionCookieService cookies;
    public SessionAuthenticationFilter(AuthService auth, SessionCookieService cookies) { this.auth=auth; this.cookies=cookies; }
    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws ServletException, IOException {
        var id=cookies.read(request);
        if (id != null) auth.current(id).ifPresent(profile -> SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(profile, null, java.util.List.of(new SimpleGrantedAuthority("ROLE_" + profile.role().name())))));
        try { chain.doFilter(request,response); }
        finally { SecurityContextHolder.clearContext(); }
    }
}
