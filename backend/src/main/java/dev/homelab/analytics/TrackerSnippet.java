package dev.homelab.analytics;

import java.net.URI;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class TrackerSnippet {
  private final String publicUrl;
  private final String error;

  public TrackerSnippet(@Value("${homelab.public-url:}") String configured) {
    String value = configured == null ? "" : configured.trim();
    String url = null;
    String problem = null;
    if (value.isEmpty()) {
      problem = "HOMELAB_PUBLIC_URL is not set. Set it to the public https URL of this analytics deployment.";
    } else {
      try {
        URI uri = URI.create(value);
        String scheme = uri.getScheme();
        boolean validScheme = "https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme);
        boolean bare = uri.getHost() != null && uri.getRawUserInfo() == null && uri.getRawQuery() == null
          && uri.getRawFragment() == null && (uri.getRawPath() == null || uri.getRawPath().matches("/*"));
        if (validScheme && bare) url = scheme.toLowerCase() + "://" + uri.getRawAuthority();
        else problem = "HOMELAB_PUBLIC_URL must be an absolute http(s) origin such as https://host, without a path.";
      } catch (IllegalArgumentException ex) {
        problem = "HOMELAB_PUBLIC_URL is not a valid URL.";
      }
    }
    this.publicUrl = url;
    this.error = problem;
  }

  public boolean isConfigured() { return publicUrl != null; }

  public String getError() { return error; }

  public Optional<String> snippet(Site site) {
    if (publicUrl == null) return Optional.empty();
    return Optional.of("<script async src=\"" + publicUrl + "/tracker.js\" data-site=\""
      + site.getPublicKey() + "\"></script>");
  }
}
