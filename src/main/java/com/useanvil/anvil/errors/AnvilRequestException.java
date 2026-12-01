package com.useanvil.anvil.errors;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The API responded, but with an error.
 *
 * <p>That is any status outside 2xx, a GraphQL response carrying {@code errors} (which usually
 * comes with a 200), or a response body that claimed to be JSON and was not.
 *
 * <p>A 2xx body carrying only {@code message} or {@code name} is <em>not</em> an error: the API
 * sends those as successful results. node-anvil treats them as errors; that divergence is
 * documented, and this client follows python-anvil and dotnet-anvil.
 */
public class AnvilRequestException extends AnvilException {

  private static final long serialVersionUID = 1L;

  private final transient List<ResponseError> errors;
  private final int statusCode;
  private final transient Map<String, List<String>> headers;
  private final transient Object data;
  private final transient String body;

  /**
   * Creates the exception.
   *
   * @param errors the normalized errors
   * @param statusCode the HTTP status code; GraphQL errors usually come with a 200
   * @param headers the response headers, e.g. for the rate limit headers
   * @param data any data the API returned alongside the errors. A GraphQL response can be
   *     partially successful.
   * @param body the response body as text, when it was not JSON the client could read
   */
  public AnvilRequestException(
      List<ResponseError> errors,
      int statusCode,
      Map<String, List<String>> headers,
      Object data,
      String body) {
    super(describe(errors, statusCode));
    this.errors = errors == null ? Collections.emptyList() : Collections.unmodifiableList(errors);
    this.statusCode = statusCode;
    this.headers = headers == null ? Collections.emptyMap() : Collections.unmodifiableMap(headers);
    this.data = data;
    this.body = body;
  }

  private static String describe(List<ResponseError> errors, int statusCode) {
    StringBuilder description = new StringBuilder();
    if (errors != null) {
      for (ResponseError error : errors) {
        if (description.length() > 0) {
          description.append("; ");
        }
        description.append(error.describe());
      }
    }
    if (description.length() == 0) {
      description.append("Unknown Error");
    }
    return statusCode > 0 ? statusCode + ": " + description : description.toString();
  }

  /**
   * The normalized errors. Each has a {@link ResponseError#message()}, a
   * {@link ResponseError#name()}, or both.
   *
   * @return the errors, never empty
   */
  public List<ResponseError> errors() {
    return errors;
  }

  /**
   * The first error, which is the one most callers want.
   *
   * @return the first error, or null if there somehow is none
   */
  public ResponseError error() {
    return errors.isEmpty() ? null : errors.get(0);
  }

  /**
   * The HTTP status code. GraphQL errors usually come with a 200.
   *
   * @return the status code, or 0 if there was no response
   */
  public int statusCode() {
    return statusCode;
  }

  /**
   * The response headers, lowercased, e.g. for {@code x-ratelimit-limit}.
   *
   * @return the headers
   */
  public Map<String, List<String>> headers() {
    return headers;
  }

  /**
   * Any data the API returned alongside the errors: a GraphQL query can succeed in part and fail
   * in part, and the fields it did resolve are here.
   *
   * @return the data, or null
   */
  public Object data() {
    return data;
  }

  /**
   * The response body as text, when it was not JSON this client could read. An error from a proxy
   * or a load balancer, rather than from the API, is all there is to go on.
   *
   * @return the body, or null
   */
  public String body() {
    return body;
  }
}
