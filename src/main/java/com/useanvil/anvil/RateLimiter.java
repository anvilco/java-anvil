package com.useanvil.anvil;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Keeps requests within the API's rate limit, and says how long to wait before retrying those
 * that were not.
 *
 * <p>The API counts requests over a sliding window: at most {@code X-RateLimit-Limit} requests in
 * any {@code X-RateLimit-Interval-Ms}. The limiter counts the same way, so it only holds a request
 * back when the limit has been reached, and never delays requests within it.
 *
 * <p>The API counts a request from the moment it arrives, which the client cannot see. It is
 * somewhere between when the request was sent and when the response came back, so a request counts
 * here from when it is sent until an interval after its response. That way the API never counts
 * more requests in its window than the client counted in its own, whatever the latency.
 *
 * <p>Every response carries those headers, so the client's first request goes out alone, and the
 * limits in its response become the limits for every request after it. Requests made in the
 * meantime wait for that first response.
 *
 * <p>The API's limit is per account, so every client in the process with the same base URL and
 * credentials shares one limiter ({@link #shared}), and with it the limits the first response
 * taught. Separate processes cannot share one; each learns the limits for itself.
 */
public final class RateLimiter {

  /** Requests per interval until the first response says what the account's limit is. */
  public static final int DEFAULT_REQUEST_LIMIT = 1;

  /** The interval, in milliseconds, those requests are counted over. */
  public static final long DEFAULT_REQUEST_LIMIT_MS = 1000;

  /**
   * Added to every wait for the rate limit, and to a 429's {@code Retry-After}, to allow for
   * requests that were sent further apart than they arrive.
   */
  public static final long RETRY_BUFFER_MS = 50;

  /** How long to wait before retrying a 429 whose response carried no usable Retry-After. */
  public static final long DEFAULT_RETRY_AFTER_MS = 1000;

  /** The most a Retry-After header can make the client wait. */
  public static final long MAX_RETRY_AFTER_MS = 60_000;

  static final String LIMIT_HEADER = "x-ratelimit-limit";
  static final String INTERVAL_HEADER = "x-ratelimit-interval-ms";
  static final String RETRY_AFTER_HEADER = "retry-after";

  private final ReentrantLock lock = new ReentrantLock();
  private final Condition changed = lock.newCondition();

  private int limit = DEFAULT_REQUEST_LIMIT;
  private long intervalMs = DEFAULT_REQUEST_LIMIT_MS;

  // How many requests are out now, and when the responses of recent ones arrived, oldest
  // first. A request counts from when it is sent until an interval after its response.
  private int inFlight;
  private final Deque<Long> finishedAt = new ArrayDeque<>();

  private boolean hasSetFromResponse;
  // Whether the first response has arrived, whatever it carried. Until it has, only the
  // request whose response it will be may go.
  private boolean gateOpen;
  private boolean settingInProgress;

  /**
   * A limiter of its own, which no other client shares.
   *
   * @param limit requests per interval until the API says otherwise
   * @param intervalMs the interval in milliseconds
   */
  public RateLimiter(int limit, long intervalMs) {
    setLimits(limit, intervalMs);
  }

  /**
   * Sets the limits, if both are positive.
   *
   * @param newLimit requests per interval
   * @param newIntervalMs the interval in milliseconds
   * @return whether they were positive, and so were applied
   */
  public boolean setLimits(long newLimit, long newIntervalMs) {
    if (newLimit <= 0 || newIntervalMs <= 0) {
      return false;
    }
    lock.lock();
    try {
      // Requests already sent still count against the new limits
      this.limit = (int) Math.min(newLimit, Integer.MAX_VALUE);
      this.intervalMs = newIntervalMs;
      changed.signalAll();
    } finally {
      lock.unlock();
    }
    return true;
  }

  /**
   * Sets the limits from a response's rate limit headers.
   *
   * <p>The first response, whatever it carries, lets the requests waiting on it go. The limits are
   * taken from the first response that has them: a response from a proxy, or an error served
   * before the API's rate limit middleware, does not fix the client at its starting limits for
   * good.
   *
   * @param headers the response headers
   */
  public void updateFromHeaders(Headers headers) {
    lock.lock();
    try {
      openGate();
      if (hasSetFromResponse) {
        return;
      }
      if (setLimits(positiveLong(headers.first(LIMIT_HEADER)), positiveLong(headers.first(INTERVAL_HEADER)))) {
        hasSetFromResponse = true;
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * Waits until a request may be sent: for the first response, if it has not arrived, and then
   * until another request would keep within {@code limit} requests in any {@code intervalMs},
   * counting the ones out now and those whose response arrived within the last interval.
   *
   * <p>Takes a slot, which {@link #finish()} gives back.
   *
   * @throws InterruptedException if the thread is interrupted while waiting
   */
  public void acquire() throws InterruptedException {
    lock.lock();
    // Whether this call is the one holding the first-response gate shut. If it leaves without
    // a slot, by an interrupt in either wait below, the gate has to be reopened: the limiter is
    // shared per process, so a gate left shut blocks every other thread on it forever.
    boolean claimedGate = false;
    try {
      // Until the first response has arrived, only the request whose response it will be may go
      while (settingInProgress && !gateOpen) {
        changed.await();
      }
      if (!gateOpen) {
        settingInProgress = true;
        claimedGate = true;
      }

      while (true) {
        // nanoTime, not currentTimeMillis, so changes to the system clock cannot hold requests up
        long now = nowMs();
        // Responses that arrived before this no longer count. The buffer allows for the API's
        // clock and the client's ticking apart.
        long windowStart = now - intervalMs - RETRY_BUFFER_MS;
        while (!finishedAt.isEmpty() && finishedAt.peekFirst() <= windowStart) {
          finishedAt.removeFirst();
        }

        if (inFlight + finishedAt.size() < limit) {
          inFlight++;
          // Handed out a slot, so this call is no longer the one that might abandon the gate
          claimedGate = false;
          return;
        }

        if (!finishedAt.isEmpty()) {
          // Wait for the oldest response to leave the window, or for the limits to change
          changed.await(Math.max(finishedAt.peekFirst() - windowStart, 1), TimeUnit.MILLISECONDS);
        } else {
          // Every slot is a request still out; a response will wake us
          changed.await();
        }
      }
    } finally {
      if (claimedGate) {
        // Interrupted while waiting for a slot: let the next request be the first instead
        settingInProgress = false;
        changed.signalAll();
      }
      lock.unlock();
    }
  }

  /** A request's response arrived, or it failed: it counts for another interval. */
  public void finish() {
    lock.lock();
    try {
      inFlight--;
      finishedAt.addLast(nowMs());
      changed.signalAll();
    } finally {
      lock.unlock();
    }
  }

  /**
   * The request whose response was to set the limits failed without one. Lets the next waiting
   * request be the first instead.
   */
  public void releaseSetupGate() {
    lock.lock();
    try {
      if (!gateOpen) {
        settingInProgress = false;
        changed.signalAll();
      }
    } finally {
      lock.unlock();
    }
  }

  /**
   * Requests allowed per {@link #intervalMs()}, from the API once it has answered.
   *
   * @return the limit
   */
  public int limit() {
    lock.lock();
    try {
      return limit;
    } finally {
      lock.unlock();
    }
  }

  /**
   * The interval the limit is counted over.
   *
   * @return the interval in milliseconds
   */
  public long intervalMs() {
    lock.lock();
    try {
      return intervalMs;
    } finally {
      lock.unlock();
    }
  }

  /**
   * Whether the limits have been read from an API response yet.
   *
   * @return true once a response carried them
   */
  public boolean hasSetFromResponse() {
    lock.lock();
    try {
      return hasSetFromResponse;
    } finally {
      lock.unlock();
    }
  }

  private void openGate() {
    if (!gateOpen) {
      gateOpen = true;
      settingInProgress = false;
      changed.signalAll();
    }
  }

  private static long nowMs() {
    return System.nanoTime() / 1_000_000;
  }

  private static long positiveLong(String value) {
    if (value == null) {
      return 0;
    }
    try {
      return Long.parseLong(value.trim());
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  /**
   * How long to wait before retrying a 429: its {@code Retry-After} plus the buffer. Without a
   * usable {@code Retry-After}, a second: retrying every 50ms would hammer a server that is
   * already turning requests away.
   *
   * @param retryAfter the header value, or null
   * @return the wait in milliseconds
   */
  public static long retryDelayMs(String retryAfter) {
    Long parsed = parseRetryAfterMs(retryAfter);
    return (parsed == null ? DEFAULT_RETRY_AFTER_MS : parsed) + RETRY_BUFFER_MS;
  }

  /**
   * A {@code Retry-After} header as milliseconds, capped, or null if it is not a number of
   * seconds.
   *
   * <p>The header may also be an HTTP date, which is not honored. A cap, because the header is the
   * server's to set, and a proxy's mistake should not hold a thread for an hour.
   *
   * @param retryAfter the header value, or null
   * @return the wait in milliseconds, or null
   */
  public static Long parseRetryAfterMs(String retryAfter) {
    if (retryAfter == null) {
      return null;
    }
    double seconds;
    try {
      seconds = Math.abs(Double.parseDouble(retryAfter.trim()));
    } catch (NumberFormatException e) {
      return null;
    }
    if (Double.isNaN(seconds) || Double.isInfinite(seconds)) {
      return null;
    }
    return Math.min(Math.round(seconds * 1000), MAX_RETRY_AFTER_MS);
  }

  // Keyed on a hash of the credentials, not the credentials, and holding each limiter only as
  // long as a client does: a service that makes a client per OAuth token must not keep every
  // token it has ever seen.
  private static final Map<String, WeakReference<RateLimiter>> SHARED = new HashMap<>();

  /**
   * The limiter every client with this base URL and credentials shares.
   *
   * <p>The starting limits only apply when this makes the limiter, i.e. for the first client;
   * after that the limits come from the API anyway. A limiter lives as long as a client holds it;
   * the next client made after the last one is gone learns the limits again from its first
   * response.
   *
   * @param baseUrl the environment
   * @param authHeader the credentials
   * @param limit requests per interval until the API says otherwise
   * @param intervalMs the interval in milliseconds
   * @return the shared limiter
   */
  public static RateLimiter shared(String baseUrl, String authHeader, int limit, long intervalMs) {
    String key = baseUrl + "\n" + sha256(authHeader);
    synchronized (SHARED) {
      WeakReference<RateLimiter> ref = SHARED.get(key);
      RateLimiter limiter = ref == null ? null : ref.get();
      if (limiter == null) {
        limiter = new RateLimiter(limit, intervalMs);
        SHARED.put(key, new WeakReference<>(limiter));
        SHARED.values().removeIf(entry -> entry.get() == null);
      }
      return limiter;
    }
  }

  private static String sha256(String value) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
      StringBuilder hex = new StringBuilder(digest.length * 2);
      for (byte b : digest) {
        hex.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
      }
      return hex.toString();
    } catch (NoSuchAlgorithmException e) {
      // Every JRE ships SHA-256
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }
}
