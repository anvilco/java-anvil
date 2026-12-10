package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class RateLimiterTest {

  @Test
  void startsAtOneRequestPerSecondUntilTheApiSaysOtherwise() {
    RateLimiter limiter = new RateLimiter(RateLimiter.DEFAULT_REQUEST_LIMIT, RateLimiter.DEFAULT_REQUEST_LIMIT_MS);

    assertEquals(1, limiter.limit());
    assertEquals(1000, limiter.intervalMs());
    assertFalse(limiter.hasSetFromResponse());
  }

  @Test
  void learnsTheRealLimitFromTheFirstResponseThatCarriesIt() {
    RateLimiter limiter = new RateLimiter(1, 1000);

    limiter.updateFromHeaders(headers("X-RateLimit-Limit", "10", "X-RateLimit-Interval-Ms", "2000"));

    assertEquals(10, limiter.limit());
    assertEquals(2000, limiter.intervalMs());
    assertTrue(limiter.hasSetFromResponse());
  }

  @Test
  void keepsLookingWhenAResponseHasNoUsableLimitHeaders() {
    // An error served before the API's rate limit middleware, or a proxy's response, must not fix
    // the client at its starting limits for good
    RateLimiter limiter = new RateLimiter(1, 1000);

    limiter.updateFromHeaders(headers("X-RateLimit-Limit", "nope"));
    assertFalse(limiter.hasSetFromResponse());

    limiter.updateFromHeaders(headers("X-RateLimit-Limit", "5", "X-RateLimit-Interval-Ms", "1000"));
    assertTrue(limiter.hasSetFromResponse());
    assertEquals(5, limiter.limit());
  }

  @Test
  void ignoresLimitsThatAreNotPositive() {
    RateLimiter limiter = new RateLimiter(4, 1000);

    assertFalse(limiter.setLimits(0, 1000));
    assertFalse(limiter.setLimits(4, -1));
    assertEquals(4, limiter.limit());
  }

  @Test
  void fallsBackToOnePerSecondWhenBuiltWithNonsense() {
    RateLimiter limiter = new RateLimiter(0, 0);

    assertEquals(1, limiter.limit());
    assertEquals(1000, limiter.intervalMs());
  }

  @Test
  void letsOnlyTheFirstRequestThroughUntilAResponseArrives() throws Exception {
    RateLimiter limiter = new RateLimiter(10, 1000);
    limiter.acquire();

    CountDownLatch secondAcquired = new CountDownLatch(1);
    Thread second = new Thread(() -> {
      try {
        limiter.acquire();
        secondAcquired.countDown();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    second.start();

    // The limit is 10, so only the first-response gate is holding this one back
    assertFalse(secondAcquired.await(150, TimeUnit.MILLISECONDS));

    limiter.updateFromHeaders(headers("X-RateLimit-Limit", "10", "X-RateLimit-Interval-Ms", "1000"));
    assertTrue(secondAcquired.await(2, TimeUnit.SECONDS));
    second.join(1000);
  }

  @Test
  void releasesTheGateWhenTheFirstRequestFailsWithoutAResponse() throws Exception {
    RateLimiter limiter = new RateLimiter(10, 1000);
    limiter.acquire();
    limiter.finish();
    limiter.releaseSetupGate();

    CountDownLatch acquired = new CountDownLatch(1);
    Thread next = new Thread(() -> {
      try {
        limiter.acquire();
        acquired.countDown();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    next.start();

    assertTrue(acquired.await(2, TimeUnit.SECONDS), "the next request should become the first instead");
    next.join(1000);
  }

  @Test
  void countsRequestsStillOutAgainstTheLimit() throws Exception {
    RateLimiter limiter = new RateLimiter(2, 60_000);
    limiter.updateFromHeaders(headers("X-RateLimit-Limit", "2", "X-RateLimit-Interval-Ms", "60000"));
    limiter.acquire();
    limiter.acquire();

    CountDownLatch third = new CountDownLatch(1);
    Thread thread = new Thread(() -> {
      try {
        limiter.acquire();
        third.countDown();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      }
    });
    thread.start();

    assertFalse(third.await(150, TimeUnit.MILLISECONDS), "two in flight already fills a limit of two");
    thread.interrupt();
    thread.join(1000);
  }

  @Test
  void sharesOneLimiterPerEnvironmentAndCredentials() {
    RateLimiter first = RateLimiter.shared("https://app.useanvil.com", "Basic abc", 1, 1000);
    RateLimiter same = RateLimiter.shared("https://app.useanvil.com", "Basic abc", 1, 1000);
    RateLimiter otherCredentials = RateLimiter.shared("https://app.useanvil.com", "Basic xyz", 1, 1000);
    RateLimiter otherEnvironment = RateLimiter.shared("https://staging.useanvil.com", "Basic abc", 1, 1000);

    assertSame(first, same);
    assertNotSame(first, otherCredentials);
    assertNotSame(first, otherEnvironment);
  }

  @Test
  void readsRetryAfterAsMillisecondsAndCapsIt() {
    assertEquals(2000L, RateLimiter.parseRetryAfterMs("2"));
    assertEquals(1500L, RateLimiter.parseRetryAfterMs("1.5"));
    assertEquals(RateLimiter.MAX_RETRY_AFTER_MS, RateLimiter.parseRetryAfterMs("3600"));
  }

  @Test
  void treatsAnHttpDateRetryAfterAsNoRetryAfter() {
    // The header may be a date, which is not honored
    assertNull(RateLimiter.parseRetryAfterMs("Wed, 21 Oct 2026 07:28:00 GMT"));
    assertNull(RateLimiter.parseRetryAfterMs(null));
  }

  @Test
  void waitsASecondAfterA429ThatSaysNothing() {
    // Retrying every 50ms would hammer a server that is already turning requests away
    assertEquals(
        RateLimiter.DEFAULT_RETRY_AFTER_MS + RateLimiter.RETRY_BUFFER_MS,
        RateLimiter.retryDelayMs(null));
    assertEquals(2000 + RateLimiter.RETRY_BUFFER_MS, RateLimiter.retryDelayMs("2"));
  }

  private static Headers headers(String... pairs) {
    Map<String, java.util.List<String>> map = new LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put(pairs[i], Collections.singletonList(pairs[i + 1]));
    }
    return Headers.of(map);
  }
}
