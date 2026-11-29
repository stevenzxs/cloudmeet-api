package com.jitsimeet.api.auth;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class CsrfTokenController {
    public record TokenResponse(String token, String headerName, String cookieName) { }
    @GetMapping("/auth/csrf")
    public TokenResponse csrf(CsrfToken token) { return new TokenResponse(token.getToken(), token.getHeaderName(), "XSRF-TOKEN"); }
}
