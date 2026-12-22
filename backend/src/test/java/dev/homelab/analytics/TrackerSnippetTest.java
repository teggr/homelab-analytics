package dev.homelab.analytics;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class TrackerSnippetTest {
  private Site site() {
    Site site = new Site();
    site.setHostname("blog.test");
    site.setPublicKey("abc123");
    return site;
  }

  @Test
  void usesConfiguredUrlAndExactSiteKey() {
    TrackerSnippet snippet = new TrackerSnippet("https://stats.test/");
    String html = snippet.snippet(site()).orElseThrow();
    assertEquals("<script async src=\"https://stats.test/tracker.js\" data-site=\"abc123\"></script>", html);
    assertFalse(html.contains("example.com"));
    assertFalse(html.contains("blog.test"));
  }

  @Test
  void surfacesMissingOrInvalidUrl() {
    for (String bad : new String[] {"", "  ", "stats.test", "ftp://stats.test", "https://stats.test/path", "https://u@stats.test"}) {
      TrackerSnippet snippet = new TrackerSnippet(bad);
      assertFalse(snippet.isConfigured(), bad);
      assertTrue(snippet.snippet(site()).isEmpty());
      assertTrue(snippet.getError().contains("HOMELAB_PUBLIC_URL"));
    }
  }
}
