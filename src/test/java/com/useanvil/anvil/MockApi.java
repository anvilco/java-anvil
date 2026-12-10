package com.useanvil.anvil;

import java.io.IOException;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;

/**
 * A stand-in for the Anvil API, and a client pointed at it.
 *
 * <p>The client it builds does not share a rate limiter and starts with a high limit, so a test
 * that makes several requests does not spend a second between each waiting for a limit the mock
 * never sends.
 */
final class MockApi implements AutoCloseable {

  static final String PDF_CONTENT_TYPE = "application/pdf";
  static final String JSON_CONTENT_TYPE = "application/json";

  private final MockWebServer server = new MockWebServer();

  MockApi() throws IOException {
    server.start();
  }

  MockWebServer server() {
    return server;
  }

  String baseUrl() {
    String url = server.url("/").toString();
    return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
  }

  Anvil.Builder clientBuilder() {
    return Anvil.builder()
        .apiKey("test-key")
        .baseUrl(baseUrl())
        .shareRateLimiter(false)
        .requestLimit(1000)
        .requestLimitMs(1000);
  }

  Anvil client() {
    return clientBuilder().build();
  }

  /** A JSON response, with the rate limit headers the API always sends. */
  MockApi enqueueJson(String body) {
    return enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", JSON_CONTENT_TYPE)
        .setHeader("X-RateLimit-Limit", "1000")
        .setHeader("X-RateLimit-Interval-Ms", "1000")
        .setBody(body));
  }

  /** A GraphQL response, which the API wraps in `data`. */
  MockApi enqueueGraphQl(String dataJson) {
    return enqueueJson("{\"data\":" + dataJson + "}");
  }

  MockApi enqueueBinary(String contentType, byte[] body) {
    okio.Buffer buffer = new okio.Buffer();
    buffer.write(body);
    return enqueue(new MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", contentType)
        .setHeader("X-RateLimit-Limit", "1000")
        .setHeader("X-RateLimit-Interval-Ms", "1000")
        .setBody(buffer));
  }

  MockApi enqueueError(int status, String contentType, String body) {
    return enqueue(new MockResponse()
        .setResponseCode(status)
        .setHeader("Content-Type", contentType)
        .setBody(body));
  }

  MockApi enqueue(MockResponse response) {
    server.enqueue(response);
    return this;
  }

  @Override
  public void close() throws IOException {
    server.shutdown();
  }
}
