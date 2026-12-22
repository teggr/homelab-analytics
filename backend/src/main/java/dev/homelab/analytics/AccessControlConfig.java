package dev.homelab.analytics;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.EventListener;
import org.springframework.security.authentication.event.AbstractAuthenticationFailureEvent;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Collection size/rate limits and failed-login throttling, keyed by client IP. The IP is
 * {@code getRemoteAddr()}, which Tomcat rewrites from X-Forwarded-For only for trusted proxies
 * (see HOMELAB_TRUSTED_PROXIES).
 */
@Configuration
public class AccessControlConfig {
  @Bean
  Clock clock() { return Clock.systemUTC(); }

  @Bean
  ClientLimits collectionLimits(Clock clock,
      @Value("${homelab.collect.rate-per-minute}") int perMinute) {
    return new ClientLimits(clock, perMinute, Duration.ofMinutes(1), Duration.ZERO);
  }

  @Bean
  ClientLimits loginLimits(Clock clock,
      @Value("${homelab.login.max-failures}") int maxFailures,
      @Value("${homelab.login.window-minutes}") int windowMinutes,
      @Value("${homelab.login.lockout-minutes}") int lockoutMinutes) {
    // record() trips when events exceed the limit, so allow maxFailures-1 before the failure that blocks.
    return new ClientLimits(clock, maxFailures - 1, Duration.ofMinutes(windowMinutes), Duration.ofMinutes(lockoutMinutes));
  }

  @Bean
  FilterRegistrationBean<OncePerRequestFilter> accessControlFilter(ClientLimits collectionLimits,
      ClientLimits loginLimits, @Value("${homelab.collect.max-body-bytes}") int maxBytes) {
    OncePerRequestFilter filter = new OncePerRequestFilter() {
      @Override
      protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
          FilterChain chain) throws ServletException, IOException {
        String client = request.getRemoteAddr();
        boolean post = "POST".equals(request.getMethod());
        if (post && "/api/collect".equals(request.getRequestURI())) {
          if (collectionLimits.record(client)) {
            reject(response, 429, collectionLimits.retryAfterSeconds(client));
            return;
          }
          if (request.getContentLengthLong() > maxBytes) {
            reject(response, 413, 0);
            return;
          }
          byte[] body = request.getInputStream().readNBytes(maxBytes + 1);
          if (body.length > maxBytes) {
            reject(response, 413, 0);
            return;
          }
          chain.doFilter(new CachedBodyRequest(request, body), response);
          return;
        }
        boolean loginAttempt = (post && "/login".equals(request.getRequestURI()))
          || request.getHeader("Authorization") != null;
        if (loginAttempt && loginLimits.isBlocked(client)) {
          reject(response, 429, loginLimits.retryAfterSeconds(client));
          return;
        }
        chain.doFilter(request, response);
      }
    };
    FilterRegistrationBean<OncePerRequestFilter> registration = new FilterRegistrationBean<>(filter);
    registration.setOrder(-200);
    return registration;
  }

  @Bean
  LoginFailureListener loginFailureListener(ClientLimits loginLimits) {
    return new LoginFailureListener(loginLimits);
  }

  static void reject(HttpServletResponse response, int status, long retryAfter) throws IOException {
    response.setStatus(status);
    if (retryAfter > 0) response.setHeader("Retry-After", Long.toString(retryAfter));
    response.setHeader("Cache-Control", "no-store");
  }

  static class LoginFailureListener {
    private final ClientLimits loginLimits;

    LoginFailureListener(ClientLimits loginLimits) { this.loginLimits = loginLimits; }

    @EventListener
    void onFailure(AbstractAuthenticationFailureEvent event) {
      if (event.getAuthentication().getDetails() instanceof WebAuthenticationDetails details) {
        loginLimits.record(details.getRemoteAddress());
      }
    }
  }

  private static final class CachedBodyRequest extends HttpServletRequestWrapper {
    private final byte[] body;

    CachedBodyRequest(HttpServletRequest request, byte[] body) {
      super(request);
      this.body = body;
    }

    @Override
    public ServletInputStream getInputStream() {
      ByteArrayInputStream in = new ByteArrayInputStream(body);
      return new ServletInputStream() {
        @Override public int read() { return in.read(); }
        @Override public boolean isFinished() { return in.available() == 0; }
        @Override public boolean isReady() { return true; }
        @Override public void setReadListener(ReadListener listener) {}
      };
    }

    @Override
    public int getContentLength() { return body.length; }

    @Override
    public long getContentLengthLong() { return body.length; }
  }
}
