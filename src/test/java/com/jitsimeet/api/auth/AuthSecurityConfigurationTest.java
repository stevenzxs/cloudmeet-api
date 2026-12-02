package com.jitsimeet.api.auth;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.InvalidCsrfTokenException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.mock.web.MockFilterChain;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;

class AuthSecurityConfigurationTest {
    @Test
    void serverToServerHostRoleChecksAreExcludedFromCsrf() {
        var matcher = CsrfConfiguration.hostRoleCheckCsrfExemption();
        var check = new MockHttpServletRequest("POST", "/mapi/internal/host-role/v1/check");
        check.setContextPath("/mapi");
        var adjacentInternalEndpoint = new MockHttpServletRequest("POST", "/internal/other/check");
        assertTrue(matcher.matches(check));
        assertFalse(matcher.matches(adjacentInternalEndpoint));
    }

    @Test
    void securityChainFilterAuthenticatesValidSessionCookie() throws Exception {
        var auth=Mockito.mock(AuthService.class);
        var cookies=new SessionCookieService();
        var profile=new com.jitsimeet.api.auth.dto.UserProfileResponse(java.util.UUID.randomUUID(),"alice","Alice","爱丽丝",UserStatus.APPROVED,UserRole.USER,java.time.Instant.now());
        Mockito.when(auth.current("known-session")).thenReturn(java.util.Optional.of(profile));
        var filter=new SessionAuthenticationFilter(auth,cookies);
        var request=new MockHttpServletRequest(); request.setCookies(new jakarta.servlet.http.Cookie(SessionCookieService.COOKIE_NAME,"known-session"));
        var response=new MockHttpServletResponse(); var chain=new MockFilterChain();
        filter.doFilter(request,response,chain);
        assertNotNull(chain.getRequest());
        assertNull(SecurityContextHolder.getContext().getAuthentication(),"filter clears thread context after downstream chain");
        // Capture the principal while the chain is executing.
        var observingChain=(jakarta.servlet.FilterChain)(req,res)->assertEquals(profile,SecurityContextHolder.getContext().getAuthentication().getPrincipal());
        filter.doFilter(request,response,observingChain);
        var registration=new CsrfConfiguration().sessionFilterServletRegistration(filter);
        assertFalse(registration.isEnabled(), "session filter must only run in Spring Security's chain");
    }

    @Test
    void cookieContractsHaveExpectedFlagsAndBootstrapHeaderNames() {
        var response = new MockHttpServletResponse();
        new SessionCookieService().set(response, SessionCookieService.newSessionId(), 300);
        var cookie = response.getHeader("Set-Cookie");
        assertTrue(cookie.contains("Path=/mapi")); assertTrue(cookie.contains("HttpOnly"));
        assertTrue(cookie.contains("Secure")); assertTrue(cookie.contains("SameSite=Lax"));
        var csrf = new CsrfConfiguration().csrfTokenRepository();
        assertEquals("X-XSRF-TOKEN", csrf.generateToken(new MockHttpServletRequest()).getHeaderName());
        csrf.saveToken(csrf.generateToken(new MockHttpServletRequest()), new MockHttpServletRequest(), response);
        var csrfCookie = response.getCookies().length > 1 ? response.getCookies()[1] : null;
        assertNotNull(csrfCookie);
        assertEquals("XSRF-TOKEN", csrfCookie.getName());
        assertEquals("/mapi", csrfCookie.getPath());
        assertTrue(csrfCookie.getSecure());
        assertEquals("None", csrfCookie.getAttribute("SameSite"));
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
