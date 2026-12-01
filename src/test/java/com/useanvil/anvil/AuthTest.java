package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuthTest {

  // header {"alg":"HS256","typ":"JWT"}, payload {"aud":"anvil","sub":"u1"}, empty signature
  private static final String JWT = jwt("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", "{\"aud\":\"anvil\",\"sub\":\"u1\"}");

  @Test
  void sendsAnApiKeyAsBasicWithATrailingColon() {
    // The colon is the empty password, and the API rejects the header without it
    assertEquals("Basic " + base64("abc123:"), Auth.header("abc123", null));
  }

  @Test
  void sendsAJwtAccessTokenUnencoded() {
    // Anvil's OAuth tokens are JWTs; base64-ing one sends a token the API cannot read
    assertEquals("Bearer " + JWT, Auth.header(null, JWT));
  }

  @Test
  void sendsAnyOtherAccessTokenBase64Encoded() {
    assertEquals("Bearer " + base64("opaque-token"), Auth.header(null, "opaque-token"));
  }

  @Test
  void prefersAnAccessTokenOverAnApiKey() {
    assertEquals("Bearer " + JWT, Auth.header("abc123", JWT));
  }

  @Test
  void refusesToBuildAHeaderWithNoCredentials() {
    assertThrows(IllegalArgumentException.class, () -> Auth.header(null, null));
    assertThrows(IllegalArgumentException.class, () -> Auth.header("", ""));
  }

  @Test
  void recognizesAJwt() {
    assertTrue(Auth.isJwt(JWT));
  }

  @Test
  void acceptsAJwtWithAnEmptySignature() {
    assertTrue(Auth.isJwt(jwt("{\"alg\":\"none\"}", "{\"sub\":\"u1\"}")));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "abc123",
      "a.b",
      "a.b.c.d",
      "not base64!.not base64!.x",
  })
  void rejectsWhatIsNotShapedLikeAJwt(String token) {
    assertFalse(Auth.isJwt(token));
  }

  @Test
  void rejectsThreeSegmentsThatAreNotJson() {
    // Three base64url segments, but they do not decode to JSON objects
    assertFalse(Auth.isJwt("aGVsbG8.d29ybGQ.c2ln"));
  }

  @Test
  void rejectsAJwtWhoseHeaderHasNoAlgorithm() {
    assertFalse(Auth.isJwt(jwt("{\"typ\":\"JWT\"}", "{\"sub\":\"u1\"}")));
  }

  @Test
  void rejectsNull() {
    assertFalse(Auth.isJwt(null));
  }

  private static String jwt(String header, String payload) {
    Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
    return encoder.encodeToString(header.getBytes(StandardCharsets.UTF_8))
        + "." + encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8))
        + ".";
  }

  private static String base64(String value) {
    return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.US_ASCII));
  }
}
