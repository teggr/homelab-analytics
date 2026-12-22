package dev.homelab.analytics;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest(properties = {
  "spring.datasource.url=jdbc:h2:mem:access;DB_CLOSE_DELAY=-1",
  "homelab.admin.username=owner", "homelab.admin.password=correct-horse",
  "homelab.collect.rate-per-minute=3", "homelab.collect.max-body-bytes=200"})
@AutoConfigureMockMvc
class AccessControlTest {
  @Autowired MockMvc mvc;

  private static RequestPostProcessor from(String ip) {
    return r -> { r.setRemoteAddr(ip); return r; };
  }

  private static String body(int padding) {
    return "{\"site\":\"nokey\",\"path\":\"/" + "a".repeat(padding) + "\"}";
  }

  private void assertDenied(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
    int status = mvc.perform(request).andReturn().getResponse().getStatus();
    assertTrue(status == 302 || status == 401 || status == 403, "unexpected status " + status);
  }

  @Test
  void dashboardRequiresLoginAndThereIsNoSignup() throws Exception {
    assertDenied(get("/"));
    assertDenied(get("/sites/new"));
    assertDenied(get("/register"));
    assertDenied(post("/register").with(from("9.9.9.9")));
  }

  @Test
  void ownerCanLogIn() throws Exception {
    mvc.perform(post("/login").with(from("8.8.8.8")).with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf())
        .param("username", "owner").param("password", "correct-horse"))
      .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/"));
  }

  @Test
  void normalCollectionIsHandledAndOversizedOrExcessiveIsRejected() throws Exception {
    // unknown site key: handled by the controller (rejected as bad/forbidden), not by the limits
    int normal = mvc.perform(post("/api/collect").with(from("7.7.7.1")).contentType(MediaType.APPLICATION_JSON)
        .header("Origin", "https://blog.test").content(body(10))).andReturn().getResponse().getStatus();
    assertNotEquals(413, normal);
    assertNotEquals(429, normal);

    mvc.perform(post("/api/collect").with(from("7.7.7.2")).contentType(MediaType.APPLICATION_JSON)
        .content(body(300))).andExpect(status().isPayloadTooLarge());

    for (int i = 0; i < 3; i++) {
      assertNotEquals(429, mvc.perform(post("/api/collect").with(from("7.7.7.3")).contentType(MediaType.APPLICATION_JSON)
        .content(body(1))).andReturn().getResponse().getStatus());
    }
    mvc.perform(post("/api/collect").with(from("7.7.7.3")).contentType(MediaType.APPLICATION_JSON).content(body(1)))
      .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
    // other clients unaffected
    assertNotEquals(429, mvc.perform(post("/api/collect").with(from("7.7.7.4")).contentType(MediaType.APPLICATION_JSON)
      .content(body(1))).andReturn().getResponse().getStatus());
  }

  @Test
  void fiveFailedLoginsThrottleTheClientEvenWithCorrectPassword() throws Exception {
    var csrf = org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf();
    for (int i = 0; i < 5; i++) {
      mvc.perform(post("/login").with(from("6.6.6.6")).with(csrf).param("username", "owner").param("password", "wrong"))
        .andExpect(status().is3xxRedirection()).andExpect(redirectedUrl("/login?error"));
    }
    mvc.perform(post("/login").with(from("6.6.6.6")).with(csrf).param("username", "owner").param("password", "correct-horse"))
      .andExpect(status().isTooManyRequests());
    mvc.perform(get("/").with(from("6.6.6.6")).header("Authorization", "Basic b3duZXI6Y29ycmVjdC1ob3JzZQ=="))
      .andExpect(status().isTooManyRequests());
    mvc.perform(post("/login").with(from("6.6.6.7")).with(csrf).param("username", "owner").param("password", "correct-horse"))
      .andExpect(redirectedUrl("/"));
  }

  @Test
  void startupFailsWithoutCredentials() {
    var config = new SecurityConfig();
    var encoder = new BCryptPasswordEncoder();
    assertThrows(IllegalStateException.class, () -> config.userDetailsService(encoder, "", "x"));
    assertThrows(IllegalStateException.class, () -> config.userDetailsService(encoder, "owner", " "));
    assertThrows(IllegalStateException.class, () -> config.userDetailsService(encoder, null, null));
  }
}
