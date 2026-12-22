package dev.homelab.analytics;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class ClientLimitsTest {
  static class MutableClock extends Clock {
    Instant now = Instant.parse("2026-01-01T00:00:00Z");
    @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
    @Override public Clock withZone(java.time.ZoneId zone) { return this; }
    @Override public Instant instant() { return now; }
  }

  @Test
  void rateLimitAllowsLimitThenRejectsUntilWindowPasses() {
    MutableClock clock = new MutableClock();
    ClientLimits limits = new ClientLimits(clock, 120, Duration.ofMinutes(1), Duration.ZERO);
    for (int i = 0; i < 120; i++) assertFalse(limits.record("1.1.1.1"), "request " + i);
    assertTrue(limits.record("1.1.1.1"));
    assertFalse(limits.record("2.2.2.2"));
    clock.now = clock.now.plusSeconds(61);
    assertFalse(limits.record("1.1.1.1"));
  }

  @Test
  void failedLoginsLockClientForFifteenMinutes() {
    MutableClock clock = new MutableClock();
    ClientLimits limits = new ClientLimits(clock, 4, Duration.ofMinutes(15), Duration.ofMinutes(15));
    for (int i = 0; i < 4; i++) assertFalse(limits.record("1.1.1.1"));
    assertFalse(limits.isBlocked("1.1.1.1"));
    assertTrue(limits.record("1.1.1.1"));
    assertTrue(limits.isBlocked("1.1.1.1"));
    assertFalse(limits.isBlocked("2.2.2.2"));
    clock.now = clock.now.plus(Duration.ofMinutes(14));
    assertTrue(limits.isBlocked("1.1.1.1"));
    clock.now = clock.now.plus(Duration.ofMinutes(2));
    assertFalse(limits.isBlocked("1.1.1.1"));
  }

  @Test
  void failuresOutsideWindowDoNotAccumulate() {
    MutableClock clock = new MutableClock();
    ClientLimits limits = new ClientLimits(clock, 4, Duration.ofMinutes(15), Duration.ofMinutes(15));
    for (int i = 0; i < 4; i++) {
      assertFalse(limits.record("1.1.1.1"));
      clock.now = clock.now.plus(Duration.ofMinutes(5));
    }
    assertFalse(limits.isBlocked("1.1.1.1"));
  }
}
