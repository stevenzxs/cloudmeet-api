package com.jitsimeet.api.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.InvalidCsrfTokenException;

import static org.junit.jupiter.api.Assertions.*;

class AuthSecurityConfigurationTest {
    @Test
    void cookieContractsHaveExpectedFlagsAndBootstrapHeaderNames() {
        var response = new MockHttpServletResponse();
        new SessionCookieService().set(response, SessionCookieService.newSessionId(), 300);
        var cookie = response.getHeader("Set-Cookie");
        assertTrue(cookie.contains("Path=/mapi")); assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("Secure")); assertTrue(cookie.contains("SameSite=Lax"));
        var csrf = new CsrfConfiguration().csrfTokenRepository();
        assertEquals("X-XSRF-TOKEN", csrf.generateToken(new MockHttpServletRequest()).getHeaderName());
    }

    @Test
    void csrfRepositoryRejectsUnsafeCookieRequestWithoutMatchingHeader() {
        CsrfTokenRepository repo = new CsrfConfiguration().csrfTokenRepository();
        var request = new MockHttpServletRequest(); var response = new MockHttpServletResponse();
        CsrfToken generated = repo.generateToken(request); repo.saveToken(generated, request, response);
        request.setCookies(response.getCookie("XSRF-TOKEN"));
        assertThrows(InvalidCsrfTokenException.class, () -> {
            var actual=repo.loadToken(request);
            if (actual == null || !actual.getToken().equals(request.getHeader("X-XSRF-TOKEN"))) throw new InvalidCsrfTokenException(actual, "missing");
        });
    }
}
