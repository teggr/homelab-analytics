package dev.homelab.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;

@DataJpaTest
class PageviewMetricTest {
  @Autowired SiteRepository sites;
  @Autowired PageviewRepository pageviews;

  @Test
  void countsArrivalsInternalNavigationAndReloadsAsPageviews() {
    Site site = new Site();
    site.setHostname("blog.test");
    site.setPublicKey("key");
    sites.save(site);
    save(site, "/", "Direct", true);
    save(site, "/", "google.com", true);
    save(site, "/about", "Direct", false);
    save(site, "/about", "Direct", false);

    Instant now = Instant.now();
    assertEquals(4, pageviews.countPageviews(site.getId(), now.minus(1, ChronoUnit.DAYS), now.plusSeconds(60)));
    assertEquals(2, pageviews.pageCounts(site.getId(), now.minus(1, ChronoUnit.DAYS), now.plusSeconds(60)).size());
  }

  private void save(Site site, String path, String referrer, boolean arrival) {
    Pageview view = new Pageview();
    view.setSite(site);
    view.setPathname(path);
    view.setReferralHostname(referrer);
    view.setArrival(arrival);
    view.setReceivedAt(Instant.now());
    pageviews.save(view);
  }
}
