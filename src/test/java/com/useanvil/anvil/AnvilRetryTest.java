package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.errors.AnvilConnectionException;
import com.useanvil.anvil.errors.AnvilRateLimitException;
import com.useanvil.anvil.errors.AnvilRequestException;
import com.useanvil.anvil.errors.AnvilTimeoutException;
import com.useanvil.anvil.payloads.FillPdfRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AnvilRetryTest {

  @Test
  void givesTheRateLimitPermitBackWhenTheTransportFailsInSomeOtherWay() throws Exception {
    // Standing in for PATCH on Java 8, which requestRest documents as this exception, so a
    // caller catching it and carrying on is expected rather than exotic.
    Transport throwing = new Transport() {
      @Override
      public TransportResponse send(
          String method, URI uri, Map<String, String> headers, BodySource body, Duration timeout) {
        throw new IllegalArgumentException("PATCH is not available on Java 8");
      }

      @Override
      public void close() {
      }
    };

    try (MockApi api = new MockApi();
        Anvil anvil = api.clientBuilder().transport(throwing).build()) {
      assertThrows(IllegalArgumentException.class, () -> anvil.requestRest("PATCH", "/x"));

      assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
          assertThrows(IllegalArgumentException.class, () -> anvil.requestRest("PATCH", "/x")),
          "a second request must not park on the permit and gate the failed one never released");
    }
  }

  private static final byte[] PDF = "%PDF-1.4 fake".getBytes(StandardCharsets.UTF_8);

  @Test
  void retriesA429ForAsLongAsTheApiAsks() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
              .setResponseCode(429)
              .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
              .setHeader("Retry-After", "0")
              .setBody("{\"message\":\"Too many requests\"}"))
          .enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      byte[] pdf = api.client().fillPdf("tmpl123", new FillPdfRequest());

      assertArrayEquals(PDF, pdf);
      assertEquals(2, api.server().getRequestCount(), "the request was sent again after the 429");
    }
  }

  @Test
  void learnsTheRateLimitFromA429AndThenGivesUpWhenToldTo() throws Exception {
    // Unlimited retries are the default; a caller who would rather fail sets a count
    try (MockApi api = new MockApi()) {
      for (int i = 0; i < 3; i++) {
        api.enqueue(new MockResponse()
            .setResponseCode(429)
            .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
            .setHeader("Retry-After", "0")
            .setBody("{\"message\":\"Too many requests\"}"));
      }

      AnvilRateLimitException thrown = assertThrows(
          AnvilRateLimitException.class,
          () -> api.clientBuilder().maxRateLimitRetries(2).build().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(429, thrown.statusCode());
      assertEquals(0L, thrown.retryAfterMs());
      assertEquals(3, api.server().getRequestCount(), "the first send plus two retries");
    }
  }

  @Test
  void reportsNoRetryAfterWhenTheApiSentNone() {
    AnvilRateLimitException thrown = new AnvilRateLimitException(
        java.util.Collections.emptyList(), 429, java.util.Collections.emptyMap(), null, null);

    assertEquals(-1, thrown.retryAfterMs());
  }

  @Test
  void retriesA503AndThenSucceeds() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
          .enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      byte[] pdf = api.client().fillPdf("tmpl123", new FillPdfRequest());

      assertArrayEquals(PDF, pdf);
      assertEquals(2, api.server().getRequestCount());
    }
  }

  @Test
  void givesUpOnA500OnceTheRetriesAreUsed() throws Exception {
    try (MockApi api = new MockApi()) {
      for (int i = 0; i < 3; i++) {
        // Retry-After 0 on each, so this does not spend the real backoff
        api.enqueue(new MockResponse()
            .setResponseCode(500)
            .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
            .setHeader("Retry-After", "0")
            .setBody("{\"message\":\"Boom\"}"));
      }

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.clientBuilder().maxRetries(2).build().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(500, thrown.statusCode());
      assertEquals(3, api.server().getRequestCount(), "the first send plus two retries");
    }
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -5})
  void doesNotRetryWhenRetriesAreTurnedOff(int maxRetries) throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueError(500, MockApi.JSON_CONTENT_TYPE, "{\"message\":\"Boom\"}");

      assertThrows(
          AnvilRequestException.class,
          () -> api.clientBuilder().maxRetries(maxRetries).build().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(1, api.server().getRequestCount());
    }
  }

  @Test
  void doesNotRetryA400() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueError(400, MockApi.JSON_CONTENT_TYPE, "{\"message\":\"Nope\"}");

      assertThrows(
          AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(1, api.server().getRequestCount(), "a client error is the caller's to fix");
    }
  }

  @Test
  void neverRetriesATimeout() throws Exception {
    // The API may already have filled the PDF or sent the packet
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
          .setHeader("Content-Type", MockApi.PDF_CONTENT_TYPE)
          .setHeadersDelay(5, TimeUnit.SECONDS)
          .setBody("late"));

      AnvilTimeoutException thrown = assertThrows(
          AnvilTimeoutException.class,
          () -> api.clientBuilder()
              .timeout(Duration.ofMillis(200))
              .build()
              .fillPdf("tmpl123", new FillPdfRequest()));

      assertTrue(thrown.getMessage().contains("not retried"), thrown.getMessage());
      assertEquals(1, api.server().getRequestCount());
    }
  }

  @Test
  void honoursATimeoutSetOnOneRequest() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
          .setHeader("Content-Type", MockApi.PDF_CONTENT_TYPE)
          .setHeadersDelay(5, TimeUnit.SECONDS)
          .setBody("late"));

      assertThrows(
          AnvilTimeoutException.class,
          () -> api.client().fillPdf(
              "tmpl123",
              new FillPdfRequest(),
              new com.useanvil.anvil.RequestOptions().timeout(Duration.ofMillis(200))));
    }
  }

  @Test
  void retriesARequestThatCouldNotBeAnswered() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
          .enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      byte[] pdf = api.client().fillPdf("tmpl123", new FillPdfRequest());

      assertArrayEquals(PDF, pdf);
      assertEquals(2, api.server().getRequestCount());
    }
  }

  @Test
  void givesUpOnAConnectionThatKeepsFailing() throws Exception {
    // A port nothing is listening on: the server is started only to claim one, then stopped
    MockApi api = new MockApi();
    String baseUrl = api.baseUrl();
    api.close();

    assertThrows(
        AnvilConnectionException.class,
        () -> Anvil.builder()
            .apiKey("test-key")
            .baseUrl(baseUrl)
            .shareRateLimiter(false)
            .maxRetries(0)
            .build()
            .fillPdf("tmpl123", new FillPdfRequest()));
  }

  @Test
  void rebuildsTheBodyForEachRetry() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
          .enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      api.client().fillPdf("tmpl123", new FillPdfRequest().title("Order 1234"));

      String first = api.server().takeRequest().getBody().readUtf8();
      String second = api.server().takeRequest().getBody().readUtf8();
      assertEquals("{\"title\":\"Order 1234\"}", first);
      assertEquals(first, second, "the retry sent the same body, not an empty one");
    }
  }

  @Test
  void learnsTheRateLimitFromTheFirstResponse() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
          .setResponseCode(200)
          .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
          .setHeader("X-RateLimit-Limit", "25")
          .setHeader("X-RateLimit-Interval-Ms", "5000")
          .setBody("{\"data\":{\"currentUser\":{\"eid\":\"u1\"}}}"));
      Anvil anvil = api.client();

      assertEquals(false, anvil.hasSetLimiterFromResponse());
      anvil.getCurrentUser();

      assertEquals(true, anvil.hasSetLimiterFromResponse());
      assertEquals(25, anvil.limitTokens());
      assertEquals(5000, anvil.limitIntervalMs());
    }
  }

  @Test
  void tellsAListenerWhenTheApiRateLimitedARequest() throws Exception {
    // The client paces requests so the API should never answer 429. One arriving means something
    // else is using the same credentials, and a caller wants to know.
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
              .setResponseCode(429)
              .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
              .setHeader("Retry-After", "0")
              .setBody("{\"message\":\"Too many requests\"}"))
          .enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);
      List<Anvil.RateLimited> seen = new ArrayList<>();

      api.clientBuilder().onRateLimited(seen::add).build().fillPdf("tmpl123", new FillPdfRequest());

      assertEquals(1, seen.size());
      Anvil.RateLimited event = seen.get(0);
      assertEquals("POST", event.method());
      assertTrue(event.url().endsWith("/api/v1/fill/tmpl123.pdf"), event.url());
      assertEquals(RateLimiter.RETRY_BUFFER_MS, event.waitMs(), "Retry-After 0 plus the buffer");
      assertEquals(1, event.retry());
      assertTrue(event.toString().contains("retry 1"), event.toString());
    }
  }

  @Test
  void tellsNoListenerWhenNothingWasRateLimited() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);
      List<Anvil.RateLimited> seen = new ArrayList<>();

      api.clientBuilder().onRateLimited(seen::add).build().fillPdf("tmpl123", new FillPdfRequest());

      assertEquals(Collections.emptyList(), seen);
    }
  }

  @Test
  void carriesOnWhenAListenerThrows() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
              .setResponseCode(429)
              .setHeader("Retry-After", "0")
              .setBody(""))
          .enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      byte[] pdf = api.clientBuilder()
          .onRateLimited(event -> {
            throw new IllegalStateException("the listener is broken");
          })
          .build()
          .fillPdf("tmpl123", new FillPdfRequest());

      assertArrayEquals(PDF, pdf);
    }
  }

  @Test
  void burstingPastTheLimitNeverSurfacesA429() throws Exception {
    // What the test client checks against a real environment, in miniature
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse()
          .setResponseCode(200)
          .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
          .setHeader("X-RateLimit-Limit", "2")
          .setHeader("X-RateLimit-Interval-Ms", "100")
          .setBody("{\"data\":{\"currentUser\":{\"eid\":\"u1\"}}}"));
      for (int i = 0; i < 5; i++) {
        api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");
      }
      List<Anvil.RateLimited> seen = new ArrayList<>();
      Anvil anvil = api.clientBuilder()
          .requestLimit(2)
          .requestLimitMs(100)
          .onRateLimited(seen::add)
          .build();

      for (int i = 0; i < 6; i++) {
        assertEquals("u1", anvil.getCurrentUser().eid());
      }

      assertEquals(6, api.server().getRequestCount());
      assertEquals(Collections.emptyList(), seen, "the limiter paced them, so no 429 to retry");
    }
  }
}
