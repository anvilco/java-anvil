package com.useanvil.anvil;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Builds the {@code Authorization} header, the same way node-anvil and python-anvil do.
 *
 * <p>An API key is sent with HTTP Basic auth, as {@code base64(apiKey + ":")} (the trailing colon
 * is an empty password). Anvil's OAuth access tokens are JWTs, which the API wants as they are:
 * {@code Bearer <token>}. Any other kind of token is base64 encoded, which the API still accepts
 * for backwards compatibility.
 */
// Package-private: how a credential becomes a header is this client's business, not
// something a consumer should be able to depend on across a release.
final class Auth {

  // Three dot-separated base64url segments. The signature can be empty.
  private static final Pattern JWT = Pattern.compile("^[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]*$");

  private Auth() {
  }

  /**
   * The {@code Authorization} header for an API key or an OAuth access token. If both are given,
   * the access token wins, as in every other Anvil client.
   *
   * @param apiKey an Anvil API key, or null
   * @param accessToken an OAuth access token, or null
   * @return the header value
   * @throws IllegalArgumentException if neither is given
   */
  public static String header(String apiKey, String accessToken) {
    if (accessToken != null && !accessToken.isEmpty()) {
      return isJwt(accessToken) ? "Bearer " + accessToken : "Bearer " + base64(accessToken);
    }
    if (apiKey != null && !apiKey.isEmpty()) {
      return "Basic " + base64(apiKey + ":");
    }
    throw new IllegalArgumentException("apiKey or accessToken is required");
  }

  /**
   * Whether a token is a JWT: three base64url segments where the header and the payload decode to
   * JSON objects and the header has a string {@code alg}.
   *
   * <p>This is a little stricter than the API's own check, so anything it says yes to, the API
   * treats as a JWT too.
   *
   * @param token the token to check
   * @return true if the token is a JWT
   */
  public static boolean isJwt(String token) {
    if (token == null || !JWT.matcher(token).matches()) {
      return false;
    }
    String[] segments = token.split("\\.");
    Map<String, Object> header = decodeJsonSegment(segments[0]);
    Map<String, Object> payload = decodeJsonSegment(segments.length > 1 ? segments[1] : null);
    return header != null && payload != null && header.get("alg") instanceof String;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> decodeJsonSegment(String segment) {
    if (segment == null || segment.isEmpty()) {
      return null;
    }
    try {
      byte[] decoded = Base64.getUrlDecoder().decode(pad(segment));
      Object value = Json.parse(new String(decoded, StandardCharsets.UTF_8));
      return value instanceof Map ? (Map<String, Object>) value : null;
    } catch (IllegalArgumentException | Json.JsonException e) {
      return null;
    }
  }

  // base64url in a JWT carries no padding; the JDK's decoder wants it
  private static String pad(String segment) {
    int remainder = segment.length() % 4;
    if (remainder == 0) {
      return segment;
    }
    StringBuilder padded = new StringBuilder(segment);
    for (int i = remainder; i < 4; i++) {
      padded.append('=');
    }
    return padded.toString();
  }

  private static String base64(String value) {
    return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.US_ASCII));
  }
}
