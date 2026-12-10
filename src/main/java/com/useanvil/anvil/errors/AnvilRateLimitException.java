package com.useanvil.anvil.errors;

import java.util.List;
import java.util.Map;

/**
 * The API rate limited a request and the client gave up retrying it.
 *
 * <p>By default it never does: a 429 is retried for as long as the API asks, however many times
 * it asks, which is what every other Anvil client does and why this exception is not normally
 * seen. It surfaces only when a caller sets
 * {@link com.useanvil.anvil.Anvil.Builder#maxRateLimitRetries(int)} and that many retries were not
 * enough.
 */
public class AnvilRateLimitException extends AnvilRequestException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param errors the normalized errors
   * @param statusCode the HTTP status code, 429
   * @param headers the response headers, which carry the rate limit the API applied
   * @param data any data the API returned alongside the errors
   * @param body the response body as text, when it was not JSON the client could read
   */
  public AnvilRateLimitException(
      List<ResponseError> errors,
      int statusCode,
      Map<String, List<String>> headers,
      Object data,
      String body) {
    super(errors, statusCode, headers, data, body);
  }

  /**
   * How long the API asked the client to wait, from the {@code Retry-After} header.
   *
   * @return the wait in milliseconds, or -1 if the response did not say
   */
  public long retryAfterMs() {
    List<String> values = headers().get("retry-after");
    if (values == null || values.isEmpty()) {
      return -1;
    }
    try {
      return Math.round(Math.abs(Double.parseDouble(values.get(0))) * 1000);
    } catch (NumberFormatException e) {
      return -1;
    }
  }
}
