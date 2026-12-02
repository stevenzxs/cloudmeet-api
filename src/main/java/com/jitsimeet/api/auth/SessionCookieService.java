package com.jitsimeet.api.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.Base64;

@Component
public class SessionCookieService {
    public static final String COOKIE_NAME = "CM_SESSION";
    private static final SecureRandom RANDOM = new SecureRandom();
    public static String newSessionId() { byte[] bytes = new byte[32]; RANDOM.nextBytes(bytes); return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes); }
    public void set(HttpServletResponse response, String id, long maxAge) {
        response.addHeader(HttpHeaders.SET_COOKIE, COOKIE_NAME + "=" + id + "; Path=/mapi; Max-Age=" + maxAge + "; HttpOnly; Secure; SameSite=None");
    }
    public void clear(HttpServletResponse response) { response.addHeader(HttpHeaders.SET_COOKIE, COOKIE_NAME + "=; Path=/mapi; Max-Age=0; HttpOnly; Secure; SameSite=None"); }
    public String read(jakarta.servlet.http.HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) for (var cookie : cookies) if (COOKIE_NAME.equals(cookie.getName())) return cookie.getValue();
        return null;
    }
}
