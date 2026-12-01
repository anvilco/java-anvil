package com.useanvil.anvil;

import com.useanvil.anvil.errors.AnvilException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * A response from the REST API.
 *
 * <p>The body arrives as a stream, so a 40MB PDF never has to be in memory at once. Read it
 * whichever way suits: {@link #stream()} hands the stream over as it is, {@link #bytes()} reads it
 * all in and remembers it, {@link #json()} parses it.
 *
 * <p>Close it when you are done, which {@link #bytes()}, {@link #json()} and {@link #text()} do
 * for you. An unread body holds on to its connection, so the next request has to open another.
 */
public final class RestResponse implements AutoCloseable {

  private final int statusCode;
  private final Headers headers;
  private final InputStream body;
  private byte[] read;
  private boolean closed;

  RestResponse(int statusCode, Headers headers, InputStream body) {
    this.statusCode = statusCode;
    this.headers = headers;
    this.body = body;
  }

  /**
   * The HTTP status code.
   *
   * @return the status code
   */
  public int statusCode() {
    return statusCode;
  }

  /**
   * The response headers, read without caring about case.
   *
   * @return the headers
   */
  public Headers headers() {
    return headers;
  }

  /**
   * The {@code Content-Type} the API sent.
   *
   * @return the content type, or null if there was none
   */
  public String contentType() {
    return headers.first("content-type");
  }

  /**
   * The body as a stream, for writing straight to a file or passing on.
   *
   * @return the stream, which you close
   */
  public InputStream stream() {
    if (read != null) {
      return new java.io.ByteArrayInputStream(read);
    }
    return body;
  }

  /**
   * The whole body, read in and remembered, so it can be read again.
   *
   * @return the bytes
   */
  public byte[] bytes() {
    if (read == null) {
      try (InputStream in = body) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) > 0) {
          out.write(buffer, 0, count);
        }
        read = out.toByteArray();
        closed = true;
      } catch (IOException e) {
        throw new AnvilException("Could not read the response body: " + e.getMessage(), e);
      }
    }
    return read;
  }

  /**
   * The body as text, decoded as UTF-8.
   *
   * @return the text
   */
  public String text() {
    return new String(bytes(), StandardCharsets.UTF_8);
  }

  /**
   * The body parsed as JSON.
   *
   * @return a {@link java.util.Map}, {@link java.util.List}, string, number, boolean or null
   * @throws Json.JsonException if the body is not JSON, with the content type it actually was
   */
  public Object json() {
    String text = text();
    try {
      return Json.parse(text);
    } catch (Json.JsonException e) {
      String contentType = contentType();
      if (contentType != null && !contentType.toLowerCase(java.util.Locale.ROOT).contains("json")) {
        throw new Json.JsonException(
            "Expected a JSON response, but the API sent " + contentType + ". Use bytes(), stream() "
                + "or one of the toFile methods for a binary endpoint.");
      }
      throw e;
    }
  }

  /**
   * The body parsed as a JSON object.
   *
   * @return the object, or an empty map if the body was not one
   */
  public java.util.Map<String, Object> jsonObject() {
    return Json.parseObject(text());
  }

  @Override
  public void close() {
    if (closed) {
      return;
    }
    closed = true;
    try {
      body.close();
    } catch (IOException e) {
      // A body that cannot be closed is not holding a connection open either
    }
  }

  @Override
  public String toString() {
    return "RestResponse{status=" + statusCode + ", contentType=" + contentType() + "}";
  }
}
