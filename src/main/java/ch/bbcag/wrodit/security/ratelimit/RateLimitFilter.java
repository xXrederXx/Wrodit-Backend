package ch.bbcag.wrodit.security.ratelimit;

import ch.bbcag.wrodit.security.SecurityConstants;
import ch.bbcag.wrodit.util.JwtUtil;
import io.github.bucket4j.Bucket;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

public class RateLimitFilter extends OncePerRequestFilter {

  private final RateLimitService rateLimitService;

  public RateLimitFilter(RateLimitService rateLimitService) {
    this.rateLimitService = rateLimitService;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {

    // Skip CORS preflight requests.
    if (HttpMethod.OPTIONS.matches(request.getMethod())) {
      filterChain.doFilter(request, response);
      return;
    }

    String authHeader = request.getHeader(SecurityConstants.AUTHORIZATION_HEADER_NAME);

    Integer userId = null;

    // Try to identify authenticated users.
    if (authHeader != null && authHeader.startsWith("Bearer ")) {
      try {
        userId = JwtUtil.extractUserId(authHeader.substring(7));
      } catch (Exception ignored) {
        // Invalid JWT: fall back to IP-based rate limiting.
      }
    }

    Bucket bucket;

    if (userId != null) {
      // Authenticated user: limit by user ID.
      bucket =
          isReadRequest(request)
              ? rateLimitService.getReadBucket(userId)
              : rateLimitService.getWriteBucket(userId);
    } else {
      // Unauthenticated user: limit by IP.
      String ipAddress = getClientIp(request);

      bucket =
          isReadRequest(request)
              ? rateLimitService.getReadIpBucket(ipAddress)
              : rateLimitService.getWriteIpBucket(ipAddress);
    }

    if (bucket.tryConsume(1)) {
      filterChain.doFilter(request, response);
    } else {
      response.setStatus(429);
      response.setContentType(MediaType.APPLICATION_JSON_VALUE);
      response.setCharacterEncoding("UTF-8");
      response.getWriter().write("{\"error\":\"Too many requests. Please try again later.\"}");
    }
  }

  private boolean isReadRequest(HttpServletRequest request) {
    return HttpMethod.GET.matches(request.getMethod())
        || HttpMethod.HEAD.matches(request.getMethod());
  }

  private String getClientIp(HttpServletRequest request) {
    // Only trust X-Forwarded-For if your reverse proxy
    // is configured to overwrite it.
    return request.getRemoteAddr();
  }
}
