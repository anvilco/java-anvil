package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.SocketPolicy;
import org.junit.jupiter.api.Test;

/**
 * The Java 8 transport, exercised directly.
 *
 * <p>It is only what {@link Transports} hands back on Java 8, but it needs nothing newer than
 * {@code HttpURLConnection}, so it runs on every JDK the suite does. Testing it here rather than
 * only on the Java 8 leg means every leg covers it.
 */
class UrlConnectionTransportTest {

  private static final Duration SHORT = Duration.ofMillis(300);

  private static Map<String, String> headers(String name, String value) {
    Map<String, String> headers = new LinkedHashMap<>();
    headers.put(name, value);
    return headers;
  }

  @Test
  void sendsARequestAndReadsTheResponse() throws Exception {
    try (MockApi api = new MockApi(); Transport transport = new UrlConnectionTransport(SHORT)) {
      api.enqueueJson("{\"ok\":true}");

      TransportResponse response = transport.send(
          "POST", URI.create(api.baseUrl() + "/api/v1/thing"),
          headers("Authorization", "Basic secret"),
          BodySource.ofString("{\"a\":1}"),
          SHORT);

      assertEquals(200, response.status());
      assertEquals("POST", api.server().takeRequest().getMethod());
    }
  }

  @Test
  void refusesPatchWithAMessageThatNamesTheFix() throws Exception {
    try (MockApi api = new MockApi(); Transport transport = new UrlConnectionTransport(SHORT)) {
      IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class, () ->
          transport.send("PATCH", URI.create(api.baseUrl() + "/x"),
              Collections.emptyMap(), BodySource.ofString("{}"), SHORT));

      assertTrue(thrown.getMessage().contains("Java 11 or newer"),
          "the message has to say what to do about it, got: " + thrown.getMessage());
    }
  }

  @Test
  void statesContentLengthForABodyItCanMeasure() throws Exception {
    try (MockApi api = new MockApi(); Transport transport = new UrlConnectionTransport(SHORT)) {
      api.enqueueJson("{}");

      transport.send("POST", URI.create(api.baseUrl() + "/x"),
          Collections.emptyMap(), BodySource.ofString("{\"a\":1}"), SHORT);

      assertEquals("7", api.server().takeRequest().getHeader("Content-Length"),
          "a known length must go out as Content-Length rather than chunked");
    }
  }

  @Test
  void callsAnUnreachableHostAConnectTimeoutSoItIsRetried() {
    // 192.0.2.0/24 is TEST-NET-1, reserved by RFC 5737 and routed nowhere, so the connection
    // never establishes and the API cannot have seen the request. That is the half of the
    // distinction HttpURLConnection does not draw for us.
    try (Transport transport = new UrlConnectionTransport(Duration.ofMillis(250))) {
      TransportException thrown = assertThrows(TransportException.class, () ->
          transport.send("POST", URI.create("http://192.0.2.1/x"),
              Collections.emptyMap(), BodySource.ofString("{}"), Duration.ofSeconds(30)));

      assertEquals(TransportException.Kind.CONNECT_TIMEOUT, thrown.kind(),
          "a connection that never established must be retryable, not a read timeout");
    }
  }

  @Test
  void refusesToFollowARedirectOnARequestWithABodyRatherThanResendingIt() throws Exception {
    try (MockApi api = new MockApi(); Transport transport = new UrlConnectionTransport(SHORT)) {
      api.enqueue(new MockResponse().setResponseCode(302)
          .setHeader("Location", api.baseUrl() + "/moved"));

      TransportException thrown = assertThrows(TransportException.class, () ->
          transport.send("POST", URI.create(api.baseUrl() + "/x"),
              Collections.emptyMap(), BodySource.ofString("{\"a\":1}"), SHORT));

      assertEquals(TransportException.Kind.NOT_RETRYABLE, thrown.kind(),
          "a redirect that cannot be followed must not be retried as an IO failure");
      assertEquals(1, api.server().getRequestCount(), "the body must not go out a second time");
    }
  }

  @Test
  void treatsASubMillisecondTimeoutAsAlmostNoWaitRatherThanNoLimit() throws Exception {
    try (MockApi api = new MockApi(); Transport transport = new UrlConnectionTransport(SHORT)) {
      // setReadTimeout(0) means no limit, so rounding a real wait down to 0 would wait forever.
      api.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));

      TransportException thrown = assertTimeoutPreemptively(Duration.ofSeconds(10), () ->
          assertThrows(TransportException.class, () ->
              transport.send("POST", URI.create(api.baseUrl() + "/x"),
                  Collections.emptyMap(), BodySource.ofString("{}"), Duration.ofNanos(500_000))));

      assertEquals(TransportException.Kind.READ_TIMEOUT, thrown.kind());
    }
  }

  @Test
  void callsAStalledResponseAReadTimeoutSoItIsNeverRetried() throws Exception {
    try (MockApi api = new MockApi(); Transport transport = new UrlConnectionTransport(SHORT)) {
      // Accepted, then silence: the request was delivered, so the API may have acted on it.
      api.enqueue(new MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));

      TransportException thrown = assertThrows(TransportException.class, () ->
          transport.send("POST", URI.create(api.baseUrl() + "/x"),
              Collections.emptyMap(), BodySource.ofString("{}"), SHORT));

      assertEquals(TransportException.Kind.READ_TIMEOUT, thrown.kind());
    }
  }
}
