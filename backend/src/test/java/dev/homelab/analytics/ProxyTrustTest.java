package dev.homelab.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/** Real Tomcat on loopback: X-Forwarded-For must only be honored when the connecting peer is a trusted proxy. */
class ProxyTrustTest {

  private static int post(int port, String forwardedFor) throws Exception {
    HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/collect"))
      .header("Content-Type", "application/json").header("X-Forwarded-For", forwardedFor)
      .POST(HttpRequest.BodyPublishers.ofString("{\"site\":\"k\",\"path\":\"/\"}")).build();
    return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  @Nested
  @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:proxy1;DB_CLOSE_DELAY=-1", "homelab.admin.username=owner",
    "homelab.admin.password=pw", "homelab.collect.rate-per-minute=1"})
  class DefaultLoopbackOnly {
    @LocalServerPort int port;

    @Test
    void trustedLoopbackProxySeparatesClientsByForwardedFor() throws Exception {
      post(port, "203.0.113.1");
      assertEquals(429, post(port, "203.0.113.1"));
      org.junit.jupiter.api.Assertions.assertNotEquals(429, post(port, "203.0.113.2"));
    }
  }

  @Nested
  @SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:proxy2;DB_CLOSE_DELAY=-1", "homelab.admin.username=owner",
    "homelab.admin.password=pw", "homelab.collect.rate-per-minute=1",
    "server.tomcat.remoteip.internal-proxies=10\\.99\\.0\\.1"})
  class UntrustedPeer {
    @LocalServerPort int port;

    @Test
    void forwardedForFromUntrustedPeerIsIgnored() throws Exception {
      post(port, "203.0.113.1");
      assertEquals(429, post(port, "203.0.113.2"));
    }
  }
}
