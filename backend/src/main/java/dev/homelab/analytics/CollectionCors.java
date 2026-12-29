package dev.homelab.analytics;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
public class CollectionCors {
  @Bean
  CorsConfigurationSource corsConfigurationSource(AnalyticsService analytics) {
    return (HttpServletRequest request) -> {
      String origin = request.getHeader("Origin");
      if (!"/api/collect".equals(request.getRequestURI())) return null;
      CorsConfiguration config = new CorsConfiguration();
      if (analytics.originConfigured(origin)) {
        config.setAllowedOrigins(List.of(origin));
      }
      config.setAllowedMethods(List.of("POST", "OPTIONS"));
      config.setAllowedHeaders(List.of("Content-Type"));
      config.setMaxAge(300L);
      return config;
    };
  }
}
