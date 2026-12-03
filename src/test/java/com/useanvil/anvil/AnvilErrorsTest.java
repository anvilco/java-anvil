package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.errors.AnvilRequestException;
import com.useanvil.anvil.errors.ErrorField;
import com.useanvil.anvil.errors.ResponseError;
import com.useanvil.anvil.payloads.FillPdfRequest;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class AnvilErrorsTest {

  @Test
  void keepsOnlyASnippetOfAHugeErrorBody() throws Exception {
    // The snippet is read off the stream up to its own limit rather than read whole and then
    // cut down. An error body is one the caller never asked for, and its size is the server's
    // choice, so holding all of it to show 2000 characters of it is the server's decision to
    // make about this client's memory.
    try (MockApi api = new MockApi()) {
      StringBuilder huge = new StringBuilder();
      for (int i = 0; i < 400_000; i++) {
        huge.append("0123456789");
      }
      api.enqueueError(400, "text/plain", huge.toString());

      AnvilRequestException thrown = assertThrows(AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl", new FillPdfRequest().title("t")));

      assertEquals(2000, thrown.body().length(), "a 4MB body is kept as a 2000 character snippet");
    }
  }

  @Test
  void throwsAGraphQlErrorEvenOnA200() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"errors\":[{\"message\":\"Packet not found\",\"path\":[\"etchPacket\"]}]}");

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.client().getEtchPacket("nope"));

      assertEquals(200, thrown.statusCode());
      assertEquals("Packet not found", thrown.error().message());
      assertEquals(Collections.singletonList("etchPacket"), thrown.error().raw().get("path"));
    }
  }

  @Test
  void keepsTheDataAGraphQlResponseResolvedAlongsideItsErrors() throws Exception {
    // A GraphQL query can succeed in part and fail in part
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"data\":{\"etchPacket\":{\"eid\":\"packet1\"}},"
          + "\"errors\":[{\"message\":\"documentGroup is not available\"}]}");

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.client().getEtchPacket("packet1"));

      assertEquals(
          Collections.singletonMap("eid", "packet1"),
          ((java.util.Map<?, ?>) thrown.data()).get("etchPacket"));
    }
  }

  @Test
  void readsAValidationErrorSFields() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueError(400, MockApi.JSON_CONTENT_TYPE,
          "{\"name\":\"ValidationError\",\"fields\":[{\"property\":\"data\",\"message\":\"Required\"}]}");

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(400, thrown.statusCode());
      ResponseError error = thrown.error();
      assertEquals("ValidationError", error.name());
      ErrorField field = error.fields().get(0);
      assertEquals("data", field.property());
      assertEquals("Required", field.message());
      assertEquals("400: ValidationError (data: Required)", thrown.getMessage());
    }
  }

  @Test
  void doesNotTreatA2xxCarryingOnlyAMessageAsAnError() throws Exception {
    // node-anvil counts these as errors; python-anvil and dotnet-anvil do not, and the convention
    // follows them. The API sends them as results.
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"name\":\"AssertionError\",\"message\":\"this is a successful result\"}");

      try (RestResponse response = api.client().requestRest("GET", "/api/v1/anything")) {
        assertEquals("AssertionError", response.jsonObject().get("name"));
      }
    }
  }

  @Test
  void namesTheStatusWhenAnErrorBodyIsNotJson() throws Exception {
    // An error from a proxy or a load balancer, rather than from the API
    try (MockApi api = new MockApi()) {
      api.enqueueError(502, "text/html", "<html><body>Bad gateway</body></html>");

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.clientBuilder().maxRetries(0).build().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(502, thrown.statusCode());
      assertEquals("Bad Gateway", thrown.error().name());
      assertTrue(thrown.body().contains("Bad gateway"), thrown.body());
    }
  }

  @Test
  void keepsTheHeadersSoARateLimitCanBeRead() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new okhttp3.mockwebserver.MockResponse()
          .setResponseCode(403)
          .setHeader("Content-Type", MockApi.JSON_CONTENT_TYPE)
          .setHeader("X-RateLimit-Limit", "10")
          .setBody("{\"message\":\"Forbidden\"}"));

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals(Collections.singletonList("10"), thrown.headers().get("x-ratelimit-limit"));
    }
  }

  @Test
  void reportsABodyThatClaimedToBeJsonAndWasNot() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("not json at all");

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals("JsonException", thrown.error().name());
    }
  }

  @Test
  void fallsBackToTheStatusWhenAJsonErrorNamesNothing() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueError(404, MockApi.JSON_CONTENT_TYPE, "{}");

      AnvilRequestException thrown = assertThrows(
          AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl123", new FillPdfRequest()));

      assertEquals("Not Found", thrown.error().name());
      assertEquals("404: Not Found: Not Found", thrown.getMessage());
    }
  }

  @Test
  void describesAnErrorWithNeitherNameNorMessage() {
    ResponseError error = new ResponseError(Collections.emptyMap());

    assertEquals("Unknown Error", error.describe());
    assertNull(error.name());
    assertEquals(Collections.emptyList(), error.fields());
  }

  @Test
  void describesEveryErrorInOneMessage() {
    AnvilRequestException thrown = new AnvilRequestException(
        java.util.Arrays.asList(new ResponseError("First", "one"), new ResponseError("Second", "two")),
        400,
        Collections.emptyMap(),
        null,
        null);

    assertEquals("400: First: one; Second: two", thrown.getMessage());
  }

  @Test
  void describesAFieldWithNoProperty() {
    ResponseError error = new ResponseError(Json.parseObject(
        "{\"name\":\"ValidationError\",\"fields\":[{\"message\":\"Something is wrong\"}]}"));

    assertEquals("ValidationError (Something is wrong)", error.describe());
  }
}
