package dev.homelab.analytics;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Per-client sliding-window counter; used for collection rate limits and failed-login throttling. */
public class ClientLimits {
  private static final int PURGE_THRESHOLD = 10_000;

  private final Clock clock;
  private final int limit;
  private final Duration window;
  private final Duration lockout;
  private final Map<String, State> states = new ConcurrentHashMap<>();

  /**
   * Rejects once more than {@code limit} events occur in {@code window}. A non-zero {@code lockout} blocks the
   * client for that long after tripping; a zero lockout simply rejects until the window frees capacity.
   */
  public ClientLimits(Clock clock, int limit, Duration window, Duration lockout) {
    this.clock = clock;
    this.limit = limit;
    this.window = window;
    this.lockout = lockout;
  }

  public boolean isBlocked(String client) {
    State s = states.get(client);
    if (s == null) return false;
    synchronized (s) {
      return s.blockedUntil != null && clock.instant().isBefore(s.blockedUntil);
    }
  }

  /** Records one event and returns true if the client is now (or already) blocked. */
  public boolean record(String client) {
    Instant now = clock.instant();
    if (states.size() > PURGE_THRESHOLD) purge(now);
    State s = states.computeIfAbsent(client, k -> new State());
    synchronized (s) {
      if (s.blockedUntil != null) {
        if (now.isBefore(s.blockedUntil)) return true;
        s.blockedUntil = null;
        s.events.clear();
      }
      Instant cutoff = now.minus(window);
      while (!s.events.isEmpty() && s.events.peekFirst().isBefore(cutoff)) s.events.pollFirst();
      if (lockout.isZero()) {
        if (s.events.size() >= limit) return true;
        s.events.addLast(now);
        return false;
      }
      s.events.addLast(now);
      if (s.events.size() > limit) {
        s.blockedUntil = now.plus(lockout);
        s.events.clear();
        return true;
      }
      return false;
    }
  }

  public long retryAfterSeconds(String client) {
    State s = states.get(client);
    if (s == null) return 1;
    synchronized (s) {
      if (s.blockedUntil == null) {
        if (s.events.isEmpty()) return 1;
        return Math.max(1, Duration.between(clock.instant(), s.events.peekFirst().plus(window)).toSeconds() + 1);
      }
      return Math.max(1, Duration.between(clock.instant(), s.blockedUntil).toSeconds() + 1);
    }
  }

  public void reset(String client) { states.remove(client); }

  private void purge(Instant now) {
    Instant cutoff = now.minus(window);
    states.entrySet().removeIf(e -> {
      State s = e.getValue();
      synchronized (s) {
        boolean unblocked = s.blockedUntil == null || !now.isBefore(s.blockedUntil);
        return unblocked && (s.events.isEmpty() || s.events.peekLast().isBefore(cutoff));
      }
    });
  }

  private static final class State {
    final Deque<Instant> events = new ArrayDeque<>();
    Instant blockedUntil;
  }
}
