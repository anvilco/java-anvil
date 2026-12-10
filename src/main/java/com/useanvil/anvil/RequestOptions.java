package com.useanvil.anvil;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What to change about one request.
 *
 * <p>Everything here is optional; a method called without options uses the client's settings.
 *
 * <pre>{@code
 * anvil.fillPdf(templateId, payload, new RequestOptions()
 *     .versionNumber(Anvil.VERSION_LATEST)
 *     .timeout(Duration.ofSeconds(30)));
 * }</pre>
 */
public final class RequestOptions {

  private Integer versionNumber;
  private Duration timeout;
  private final Map<String, String> headers = new LinkedHashMap<>();

  /** Creates options that change nothing. */
  public RequestOptions() {
  }

  /**
   * Which version of a PDF template to fill.
   *
   * @param versionNumber a version number, or {@link Anvil#VERSION_LATEST} for the newest draft,
   *     or {@link Anvil#VERSION_LATEST_PUBLISHED} for the newest published version, which is what
   *     the API uses when nothing is asked for
   * @return these options
   */
  public RequestOptions versionNumber(int versionNumber) {
    this.versionNumber = versionNumber;
    return this;
  }

  /**
   * How long to wait for this request's response.
   *
   * @param timeout the timeout, or null to wait as long as the client would
   * @return these options
   */
  public RequestOptions timeout(Duration timeout) {
    this.timeout = timeout;
    return this;
  }

  /**
   * Adds a header to this request.
   *
   * @param name the header name
   * @param value the header value
   * @return these options
   */
  public RequestOptions header(String name, String value) {
    headers.put(name, value);
    return this;
  }

  Integer versionNumberOrNull() {
    return versionNumber;
  }

  Duration timeoutOrNull() {
    return timeout;
  }

  Map<String, String> headerMap() {
    return headers;
  }
}
