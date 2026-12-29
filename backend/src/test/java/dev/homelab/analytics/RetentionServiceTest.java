package dev.homelab.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;

@DataJpaTest
@Import(RetentionService.class)
class RetentionServiceTest {
  @Autowired SiteRepository sites;
  @Autowired PageviewRepository pageviews;
  @Autowired RetentionService retention;

  @Test
  void removesOnlyPageviewsOlderThan366Days() {
    Site site = new Site();
    site.setHostname("blog.test");
    site.setPublicKey("key");
    sites.save(site);
    save(site, "/old", Instant.now().minus(367, ChronoUnit.DAYS));
    save(site, "/edge", Instant.now().minus(365, ChronoUnit.DAYS));
    save(site, "/new", Instant.now());

    retention.enforceRetention();

    List<String> remaining = pageviews.findAll().stream().map(Pageview::getPathname).sorted().toList();
    assertEquals(List.of("/edge", "/new"), remaining);
  }

  private void save(Site site, String path, Instant at) {
    Pageview view = new Pageview();
    view.setSite(site);
    view.setPathname(path);
    view.setReceivedAt(at);
    pageviews.save(view);
  }
}
