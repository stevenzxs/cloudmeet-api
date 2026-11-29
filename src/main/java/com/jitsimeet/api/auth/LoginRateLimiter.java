package com.jitsimeet.api.auth;

import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Process-local, configurable throttle; resets on restart and is not a distributed defense. */
@Component
public class LoginRateLimiter {
    private final int maxFailures;
    private final long windowSeconds;
    private final Clock clock;
    private final Map<String, Attempt> attempts = new ConcurrentHashMap<>();
    private record Attempt(int failures, long windowStart) { }
    @org.springframework.beans.factory.annotation.Autowired
    public LoginRateLimiter(@Value("${app.auth.login-max-failures:10}") int maxFailures,
                            @Value("${app.auth.login-window-seconds:300}") long windowSeconds) { this(maxFailures, windowSeconds, Clock.systemUTC(), true); }
    public LoginRateLimiter(int maxFailures, long windowSeconds, boolean test) { this(maxFailures, windowSeconds, Clock.systemUTC(), test); }
    LoginRateLimiter(int maxFailures, long windowSeconds, Clock clock) { this(maxFailures,windowSeconds,clock,true); }
    private LoginRateLimiter(int maxFailures, long windowSeconds, Clock clock, boolean ignored) { this.maxFailures=maxFailures; this.windowSeconds=windowSeconds; this.clock=clock; }
    public void check(String account) { var a=attempts.get(key(account)); if (a != null && a.failures >= maxFailures && clock.instant().getEpochSecond()-a.windowStart < windowSeconds) throw new RateLimitedException(); }
    public void recordFailure(String account) { var key=key(account); var now=clock.instant().getEpochSecond(); attempts.compute(key,(k,a)->a==null || now-a.windowStart>=windowSeconds ? new Attempt(1,now) : new Attempt(a.failures+1,a.windowStart)); }
    public void recordSuccess(String account) { attempts.remove(key(account)); }
    private static String key(String account) { return account == null ? "" : account.trim().toLowerCase(java.util.Locale.ROOT); }
    public static class RateLimitedException extends RuntimeException { }
}
