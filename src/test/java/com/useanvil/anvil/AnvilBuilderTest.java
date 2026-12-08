package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AnvilBuilderTest {

  @Test
  void refusesToBuildWithoutCredentials() {
    // The environment variable is the only fallback, and this suite does not set it
    IllegalArgumentException thrown = assertThrows(
        IllegalArgumentException.class,
        () -> Anvil.builder().apiKey(System.getenv("NO_SUCH_VARIABLE")).build());

    assertTrue(thrown.getMessage().contains(Anvil.API_KEY_ENV), thrown.getMessage());
  }

  @ParameterizedTest
  @ValueSource(strings = {"app.useanvil.com", "ftp://app.useanvil.com", "https://", "  "})
  void refusesABaseUrlThatIsNotAUrl(String baseUrl) {
    assertThrows(
        IllegalArgumentException.class,
        () -> Anvil.builder().apiKey("k").baseUrl(baseUrl).build());
  }

  @Test
  void refusesABaseUrlCarryingCredentialsRatherThanPrintingThemFromToString() {
    // toString() is documented as safe for a log line, so a password before the @ must not be
    // able to get into the client at all. The message must not quote the URL back either, or
    // the password simply moves into the exception.
    IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
        () -> Anvil.builder().apiKey("k").baseUrl("https://user:p4ssw0rd@app.useanvil.com").build());

    assertFalse(thrown.getMessage().contains("p4ssw0rd"), thrown.getMessage());
  }

  @Test
  void defaultsToProduction() {
    assertEquals(Anvil.DEFAULT_BASE_URL, Anvil.withApiKey("k").baseUrl());
  }

  @Test
  void stripsTrailingSlashesFromTheBaseUrl() {
    // Otherwise every path would be built with a double slash
    assertEquals(
        "https://staging.useanvil.com",
        Anvil.builder().apiKey("k").baseUrl("https://staging.useanvil.com//").build().baseUrl());
  }

  @Test
  void namesItselfAndItsVersionInTheUserAgent() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");
      Anvil anvil = api.client();

      anvil.getCurrentUser();

      RecordedRequest request = api.server().takeRequest();
      assertEquals("java-anvil/" + Version.VERSION, request.getHeader("User-Agent"));
      assertEquals("java-anvil/" + Version.VERSION, anvil.userAgent());
    }
  }

  @Test
  void sendsTheApiKeyAsBasicAuthOnEveryRequest() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");

      api.client().getCurrentUser();

      String expected = "Basic " + Base64.getEncoder()
          .encodeToString("test-key:".getBytes(StandardCharsets.US_ASCII));
      assertEquals(expected, api.server().takeRequest().getHeader("Authorization"));
    }
  }

  @Test
  void sendsAnAccessTokenAsBearerOnEveryRequest() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");
      String token = jwt();

      api.clientBuilder().apiKey(null).accessToken(token).build().getCurrentUser();

      assertEquals("Bearer " + token, api.server().takeRequest().getHeader("Authorization"));
    }
  }

  @Test
  void letsARequestAddItsOwnHeaders() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"ok\":true}");

      RestResponse response = api.client()
          .requestRest("GET", "/api/v1/anything", null, new RequestOptions().header("X-Trace", "abc"));
      response.close();

      assertEquals("abc", api.server().takeRequest().getHeader("X-Trace"));
    }
  }

  @Test
  void sendsRequestsThroughATransportOfYourOwn() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");
      java.util.concurrent.atomic.AtomicInteger sent = new java.util.concurrent.atomic.AtomicInteger();
      Transport counting = new Transport() {
        private final Transport real = Transports.create(java.time.Duration.ofSeconds(5));

        @Override
        public TransportResponse send(String method, java.net.URI uri,
            java.util.Map<String, String> headers, BodySource body, java.time.Duration timeout)
            throws TransportException, InterruptedException {
          sent.incrementAndGet();
          return real.send(method, uri, headers, body, timeout);
        }

        @Override
        public void close() {
          real.close();
        }
      };

      try (Anvil anvil = api.clientBuilder().transport(counting).build()) {
        assertEquals("u1", anvil.getCurrentUser().eid());
      }
      assertEquals(1, sent.get(), "the client did not go through the transport it was given");
    }
  }

  @Test
  void waitsForeverWhenToldToHaveNoTimeout() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");

      try (Anvil anvil = api.clientBuilder().timeout(null).build()) {
        assertEquals("u1", anvil.getCurrentUser().eid());
      }
    }
  }

  @Test
  void exposesTheVersionConstantsTheApiUsesForTemplateVersions() {
    assertEquals(-1, Anvil.VERSION_LATEST);
    assertEquals(-2, Anvil.VERSION_LATEST_PUBLISHED);
  }

  @Test
  void sharesOneRateLimiterPerEnvironmentAndCredentialsByDefault() {
    Anvil first = Anvil.builder().apiKey("same").build();
    Anvil second = Anvil.builder().apiKey("same").build();
    Anvil other = Anvil.builder().apiKey("different").build();

    assertEquals(first.rateLimiter(), second.rateLimiter());
    assertTrue(first.rateLimiter() != other.rateLimiter());
  }

  @Test
  void usesItsOwnLimiterWhenToldNotToShare() {
    Anvil shared = Anvil.builder().apiKey("solo").build();
    Anvil solo = Anvil.builder().apiKey("solo").shareRateLimiter(false).build();

    assertTrue(shared.rateLimiter() != solo.rateLimiter());
  }

  private static String jwt() {
    Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
    return encoder.encodeToString("{\"alg\":\"HS256\"}".getBytes(StandardCharsets.UTF_8))
        + "." + encoder.encodeToString("{\"sub\":\"u1\"}".getBytes(StandardCharsets.UTF_8))
        + ".";
  }
}
