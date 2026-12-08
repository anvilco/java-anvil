package com.useanvil.anvil;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * The transport a Java 8 runtime gets, on {@code HttpURLConnection}.
 *
 * <p>The {@code java.net.http} transport beside it is better in every way and is what Java 11 and
 * newer actually load, out of {@code META-INF/versions/11}. This one exists so the library still
 * works below that.
 *
 * <p>Two differences from the Java 11 transport are worth knowing. {@code HttpURLConnection}
 * cannot send {@code PATCH} at all, so {@link Anvil#requestRest} refuses it here rather than
 * failing obscurely; no Anvil REST endpoint uses it. And it reports a connect timeout and a read
 * timeout with the same exception, so the connection is opened in its own step to tell them
 * apart, which the retry policy depends on.
 */
final class UrlConnectionTransport implements Transport {

  private final Duration connectTimeout;

  UrlConnectionTransport(Duration connectTimeout) {
    this.connectTimeout = connectTimeout;
  }

  @Override
  public TransportResponse send(
      String method,
      URI uri,
      Map<String, String> headers,
      BodySource body,
      Duration timeout) throws TransportException {

    HttpURLConnection connection;
    try {
      connection = (HttpURLConnection) uri.toURL().openConnection();
    } catch (IOException e) {
      throw new TransportException(TransportException.Kind.IO, e.getMessage(), e);
    }

    try {
      connection.setRequestMethod(method.toUpperCase(Locale.ROOT));
    } catch (ProtocolException e) {
      throw new IllegalArgumentException(
          method.toUpperCase(Locale.ROOT) + " is not available on Java 8, which cannot send it over "
              + "HttpURLConnection. Run on Java 11 or newer to use it.", e);
    }

    connection.setInstanceFollowRedirects(true);
    connection.setConnectTimeout(millis(connectTimeout));
    connection.setReadTimeout(millis(timeout));
    for (Map.Entry<String, String> header : headers.entrySet()) {
      // setRequestProperty replaces rather than appends, matching the Java 11 transport.
      connection.setRequestProperty(header.getKey(), header.getValue());
    }

    if (body != null) {
      connection.setDoOutput(true);
      long length = body.length();
      if (length < 0) {
        connection.setChunkedStreamingMode(0);
      } else {
        // Content-Length rather than chunked, which is what the other Anvil clients send.
        connection.setFixedLengthStreamingMode(length);
      }
    }

    // Connecting in its own step is the only way to tell a connect timeout from a read timeout:
    // both arrive as SocketTimeoutException, and only the first is safe to retry.
    try {
      connection.connect();
    } catch (SocketTimeoutException e) {
      throw new TransportException(TransportException.Kind.CONNECT_TIMEOUT, e.getMessage(), e);
    } catch (IOException e) {
      throw new TransportException(TransportException.Kind.IO, e.getMessage(), e);
    }

    try {
      if (body != null) {
        writeBody(connection, body);
      }
      int status = connection.getResponseCode();
      InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream();
      return new TransportResponse(
          status,
          connection.getHeaderFields(),
          stream == null ? new java.io.ByteArrayInputStream(new byte[0]) : stream);
    } catch (SocketTimeoutException e) {
      // The request went out, so the API may already have acted on it.
      throw new TransportException(TransportException.Kind.READ_TIMEOUT, e.getMessage(), e);
    } catch (IOException e) {
      throw new TransportException(TransportException.Kind.IO, e.getMessage(), e);
    }
  }

  private static void writeBody(HttpURLConnection connection, BodySource body) throws IOException {
    try (InputStream in = body.open(); OutputStream out = connection.getOutputStream()) {
      byte[] buffer = new byte[8192];
      int read;
      while ((read = in.read(buffer)) != -1) {
        out.write(buffer, 0, read);
      }
    }
  }

  // setConnectTimeout and setReadTimeout take an int, and 0 means no limit.
  private static int millis(Duration duration) {
    if (duration == null) {
      return 0;
    }
    long ms = duration.toMillis();
    return ms > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) Math.max(ms, 0);
  }

  @Override
  public void close() {
    // Nothing pooled to release: HttpURLConnection manages keep-alive itself.
  }
}
