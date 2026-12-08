package com.useanvil.anvil;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

/**
 * The HTTP stack underneath the client.
 *
 * <p>Implemented twice. The copy in {@code src/main/java} uses {@code HttpURLConnection} and is
 * what a Java 8 runtime gets; the copy in {@code src/main/java11} uses {@code java.net.http} and
 * is what everything else gets, through {@code META-INF/versions/11} in the jar. Nothing in this
 * interface names a type from either stack, which is what lets the two swap.
 *
 * <p>Retry and rate limiting are not its business: it sends one request and reports what
 * happened. {@link Anvil} owns the policy.
 */
interface Transport extends AutoCloseable {

  /**
   * Sends one request and returns once the response headers are in, with the body unread.
   *
   * @param method the HTTP method
   * @param uri the absolute URL
   * @param headers headers to send, in order
   * @param body the body, or null for none
   * @param timeout how long to wait, or null for no limit
   * @return the response
   * @throws TransportException if no response arrived
   * @throws InterruptedException if the thread was interrupted while waiting
   */
  TransportResponse send(
      String method,
      URI uri,
      Map<String, String> headers,
      BodySource body,
      Duration timeout) throws TransportException, InterruptedException;

  @Override
  void close();
}
