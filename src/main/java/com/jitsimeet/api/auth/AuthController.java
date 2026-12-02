package com.jitsimeet.api.auth;

import com.jitsimeet.api.auth.dto.UserProfileResponse;
import com.jitsimeet.api.auth.dto.RegisterRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.Optional;

@RestController
@RequestMapping("/auth")
public class AuthController {
    public record LoginRequest(@NotBlank String account, @NotBlank String password) { }
    public record MobileLoginResponse(String tokenType, String accessToken, long expiresIn, UserProfileResponse profile) { }
    private final AuthService auth;
    private final UserService users;
    private final SessionCookieService cookies;
    private final long sessionSeconds;
    @Autowired
    public AuthController(AuthService auth, UserService users, SessionCookieService cookies, @Value("${app.auth.session-seconds:43200}") long sessionSeconds) { this.auth=auth; this.users=users; this.cookies=cookies; this.sessionSeconds=sessionSeconds; }
    AuthController(AuthService auth, SessionCookieService cookies, long sessionSeconds) { this(auth, null, cookies, sessionSeconds); }
    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public UserProfileResponse register(@Valid @RequestBody RegisterRequest body) {
        if (users == null) throw new IllegalStateException("Registration service is unavailable");
        return users.register(body);
    }
    @PostMapping("/login")
    public UserProfileResponse login(@Valid @RequestBody LoginRequest body, HttpServletRequest request, HttpServletResponse response) {
        try { var result=auth.login(body.account(),body.password(),cookies.read(request)); cookies.set(response,result.sessionId(),sessionSeconds); return result.profile(); }
        catch (LoginRateLimiter.RateLimitedException e) { throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,"Login temporarily unavailable"); }
        catch (AuthService.AuthenticationFailedException e) { throw new ResponseStatusException(HttpStatus.UNAUTHORIZED,"Invalid account or password"); }
    }
    @PostMapping("/mobile/login")
    public MobileLoginResponse mobileLogin(@Valid @RequestBody LoginRequest body) {
        try {
            var result = auth.login(body.account(), body.password());
            return new MobileLoginResponse("Bearer", result.sessionId(), sessionSeconds, result.profile());
        } catch (LoginRateLimiter.RateLimitedException e) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Login temporarily unavailable");
        } catch (AuthService.AuthenticationFailedException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid account or password");
        }
    }

    @PostMapping("/mobile/logout")
    public void mobileLogout(@RequestHeader(value = "Authorization", required = false) String authorization) {
        auth.logout(bearerCredential(authorization));
    }

    @GetMapping("/mobile/me")
    public UserProfileResponse mobileMe(@RequestHeader(value = "Authorization", required = false) String authorization) {
        return auth.current(bearerCredential(authorization))
            .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    static String bearerCredential(String authorization) {
        if (authorization == null || !authorization.startsWith("Bearer ")) return null;
        var credential = authorization.substring(7).trim();
        return credential.isEmpty() ? null : credential;
    }
    @PostMapping("/logout")
    public void logout(HttpServletRequest request, HttpServletResponse response) { auth.logout(cookies.read(request)); cookies.clear(response); }
    @GetMapping("/me")
    public UserProfileResponse me(HttpServletRequest request) {
        return auth.current(cookies.read(request)).orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }
}
