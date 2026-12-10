package com.useanvil.anvil;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;

/**
 * The transport every Java 11 and newer runtime gets, on {@code java.net.http}.
 *
 * <p>Packaged under {@code META-INF/versions/11}. It keeps HTTP/2, a pooled and thread-safe
 * client, and the connect-versus-read timeout distinction the retry policy needs, none of which
 * the Java 8 transport beside it can offer.
 */
final class HttpClientTransport implements Transport {

  private final HttpClient httpClient;

  HttpClientTransport(Duration connectTimeout) {
    HttpClient.Builder builder = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL);
    if (connectTimeout != null) {
      builder.connectTimeout(connectTimeout);
    }
    this.httpClient = builder.build();
  }

  @Override
  public TransportResponse send(
      String method,
      URI uri,
      Map<String, String> headers,
      BodySource body,
      Duration timeout) throws TransportException, InterruptedException {

    HttpRequest.Builder request = HttpRequest.newBuilder(uri)
        .method(method.toUpperCase(Locale.ROOT), publisher(body));
    for (Map.Entry<String, String> header : headers.entrySet()) {
      // setHeader, not header: header appends, so a caller naming one the client already set
      // would send both and leave the server to pick.
      request.setHeader(header.getKey(), header.getValue());
    }
    if (timeout != null) {
      request.timeout(timeout);
    }

    try {
      HttpResponse<InputStream> response =
          httpClient.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
      return new TransportResponse(response.statusCode(), response.headers().map(), response.body());
    } catch (HttpConnectTimeoutException e) {
      throw new TransportException(TransportException.Kind.CONNECT_TIMEOUT, e.getMessage(), e);
    } catch (HttpTimeoutException e) {
      throw new TransportException(TransportException.Kind.READ_TIMEOUT, e.getMessage(), e);
    } catch (IOException e) {
      throw new TransportException(TransportException.Kind.IO, e.getMessage(), e);
    }
  }

  private static HttpRequest.BodyPublisher publisher(BodySource body) {
    if (body == null) {
      return HttpRequest.BodyPublishers.noBody();
    }
    HttpRequest.BodyPublisher streaming = HttpRequest.BodyPublishers.ofInputStream(() -> {
      try {
        return body.open();
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    });
    // A known length sends Content-Length rather than chunked, which is what the other Anvil
    // clients do. A body from a stream has no length to state.
    long length = body.length();
    return length < 0 ? streaming : HttpRequest.BodyPublishers.fromPublisher(streaming, length);
  }

  @Override
  public void close() {
    // Java 11's HttpClient has no close(). Its pool goes when it is collected and its selector
    // thread is a daemon, so there is nothing to release here.
  }
}
