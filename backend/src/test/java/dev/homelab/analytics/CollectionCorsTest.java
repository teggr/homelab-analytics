package dev.homelab.analytics;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.filter.CorsFilter;

class CollectionCorsTest {
  private static final String BODY = "{\"site\":\"key\",\"path\":\"/\",\"referrer\":\"\",\"arrival\":true,"
    + "\"timezone\":\"UTC\",\"device\":\"Desktop\",\"browser\":\"Chrome\"}";
  private MockMvc mvc;
  private PageviewRepository pageviews;

  @BeforeEach
  void setUp() {
    Site site = new Site();
    site.setHostname("blog.test");
    site.setAliases("www.blog.test, alias.test");
    site.setPublicKey("key");
    SiteRepository sites = mock(SiteRepository.class);
    pageviews = mock(PageviewRepository.class);
    when(sites.findByPublicKey("key")).thenReturn(Optional.of(site));
    when(sites.findAll()).thenReturn(List.of(site));
    AnalyticsService service = new AnalyticsService(sites, pageviews);
    mvc = MockMvcBuilders.standaloneSetup(
      new WebController(service, sites, pageviews, new TrackerSnippet("https://stats.test")))
      .addFilters(new CorsFilter(new CollectionCors().corsConfigurationSource(service))).build();
  }

  @Test
  void preflightAllowsCanonicalAndAliasOriginsOnly() throws Exception {
    for (String origin : new String[] {"https://blog.test", "https://www.blog.test", "https://alias.test"}) {
      mvc.perform(options("/api/collect").header("Origin", origin)
          .header("Access-Control-Request-Method", "POST")
          .header("Access-Control-Request-Headers", "content-type"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", origin))
        .andExpect(header().string("Access-Control-Allow-Methods", "POST,OPTIONS"))
        .andExpect(header().string("Access-Control-Allow-Headers", "content-type"))
        .andExpect(header().string("Vary", "Origin"));
    }
  }

  @Test
  void preflightRejectsUnconfiguredOriginWithoutCorsHeaders() throws Exception {
    for (String origin : new String[] {"https://evil.test", "ftp://blog.test", "null"}) {
      mvc.perform(options("/api/collect").header("Origin", origin)
          .header("Access-Control-Request-Method", "POST"))
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
  }

  @Test
  void postFromApprovedOriginIsCollectedWithExactOrigin() throws Exception {
    mvc.perform(post("/api/collect").contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header("Origin", "https://alias.test").header("User-Agent", "Mozilla/5.0"))
      .andExpect(status().isNoContent())
      .andExpect(header().string("Access-Control-Allow-Origin", "https://alias.test"));
    verify(pageviews).save(any(Pageview.class));
  }

  @Test
  void postFromRejectedOrMissingOriginIsForbiddenAndNotStored() throws Exception {
    mvc.perform(post("/api/collect").contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header("Origin", "https://evil.test").header("User-Agent", "Mozilla/5.0"))
      .andExpect(status().isForbidden())
      .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    mvc.perform(post("/api/collect").contentType(MediaType.APPLICATION_JSON).content(BODY)
        .header("User-Agent", "Mozilla/5.0"))
      .andExpect(status().isForbidden());
    verify(pageviews, never()).save(any(Pageview.class));
  }
}
