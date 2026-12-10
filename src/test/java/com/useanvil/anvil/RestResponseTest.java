package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RestResponseTest {

  @Test
  void readsABodyEveryWayOnceItHasBeenReadIn() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"ok\":true}");

      RestResponse response = api.client().requestRest("GET", "/api/v1/anything");
      assertEquals("{\"ok\":true}", response.text());
      assertEquals(Collections.singletonMap("ok", true), response.jsonObject());
      assertArrayEquals("{\"ok\":true}".getBytes(StandardCharsets.UTF_8), readAll(response.stream()));

      // Closing twice is not an error, and what was read in stays readable
      response.close();
      response.close();
      assertEquals(Collections.singletonMap("ok", true), response.jsonObject());
    }
  }

  @Test
  void parsesABodyThatIsNotAnObject() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("[1,2]");

      try (RestResponse response = api.client().requestRest("GET", "/api/v1/anything")) {
        assertEquals(Arrays.asList(1L, 2L), response.json());
        assertEquals(MockApi.JSON_CONTENT_TYPE, response.contentType());
        assertEquals(200, response.statusCode());
        assertTrue(response.toString().contains("status=200"), response.toString());
      }
    }
  }

  @Test
  void saysWhatTheBodyWasWhenItIsAskedForJsonAndIsNot() throws Exception {
    // Found by calling json() on a fill response: "Expected a value at offset 0" told the caller
    // nothing. python-anvil names the content type and points at the right method.
    try (MockApi api = new MockApi()) {
      api.enqueueBinary("application/pdf", "%PDF-1.4".getBytes(StandardCharsets.UTF_8));

      try (RestResponse response = api.client().requestRest("GET", "/api/v1/anything")) {
        Json.JsonException thrown = assertThrows(Json.JsonException.class, response::json);

        assertTrue(thrown.getMessage().contains("application/pdf"), thrown.getMessage());
        assertTrue(thrown.getMessage().contains("bytes()"), thrown.getMessage());
      }
    }
  }

  @Test
  void stillReportsTheParseErrorWhenTheApiSaidItWasJson() {
    // Built directly: a JSON content type with an unparseable body never reaches a caller through
    // requestRest, which turns it into an AnvilRequestException first
    Map<String, List<String>> headers =
        Collections.singletonMap("Content-Type", Collections.singletonList("application/json"));
    RestResponse response = new RestResponse(
        200,
        Headers.of(headers),
        new ByteArrayInputStream("not json at all".getBytes(StandardCharsets.UTF_8)));

    Json.JsonException thrown = assertThrows(Json.JsonException.class, response::json);

    assertTrue(thrown.getMessage().contains("offset"), thrown.getMessage());
  }

  private static byte[] readAll(InputStream stream) throws Exception {
    try (InputStream in = stream) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[1024];
      int count;
      while ((count = in.read(buffer)) > 0) {
        out.write(buffer, 0, count);
      }
      return out.toByteArray();
    }
  }
}
