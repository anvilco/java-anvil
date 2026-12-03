package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.errors.AnvilConnectionException;
import com.useanvil.anvil.errors.AnvilException;
import com.useanvil.anvil.errors.AnvilTimeoutException;
import com.useanvil.anvil.payloads.FillPdfRequest;
import com.useanvil.anvil.payloads.GenerateHtmlPdfRequest;
import com.useanvil.anvil.payloads.GenerateHtmlPdfRequestData;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnvilRestTest {

  private static final byte[] PDF = "%PDF-1.4 fake".getBytes(StandardCharsets.UTF_8);

  @Test
  void letsARequestHeaderReplaceOneTheClientSetsRatherThanSendingBoth() throws Exception {
    // HttpRequest.Builder.header appends, so setting Authorization here used to put the
    // client's real credential and the caller's on the wire together, leaving which one wins
    // up to the server. A caller naming a header means that header, not one more of them.
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      api.client().fillPdf("tmpl123", new FillPdfRequest().title("t"),
          new RequestOptions().header("Authorization", "Bearer caller-override"));

      RecordedRequest request = api.server().takeRequest();
      assertEquals(Collections.singletonList("Bearer caller-override"),
          request.getHeaders().values("Authorization"));
    }
  }

  @Test
  void fillsAPdfTemplateAtTheVersionAsked() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      byte[] filled = api.client().fillPdf(
          "tmpl123",
          new FillPdfRequest().title("Order 1234").data(Collections.singletonMap("name", "Sally")),
          new RequestOptions().versionNumber(Anvil.VERSION_LATEST));

      assertArrayEquals(PDF, filled);
      RecordedRequest request = api.server().takeRequest();
      assertEquals("POST", request.getMethod());
      assertEquals("/api/v1/fill/tmpl123.pdf?versionNumber=-1", request.getPath());
      assertEquals("application/json", request.getHeader("Content-Type"));
      assertEquals("{\"title\":\"Order 1234\",\"data\":{\"name\":\"Sally\"}}", request.getBody().readUtf8());
    }
  }

  @Test
  void asksForNoVersionWhenNoneIsGiven() throws Exception {
    // The API fills the latest published version when the query string says nothing
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      api.client().fillPdf("tmpl123", new FillPdfRequest());

      assertEquals("/api/v1/fill/tmpl123.pdf", api.server().takeRequest().getPath());
    }
  }

  @Test
  void sendsAnEmptyPayloadAsAnEmptyJsonObject() throws Exception {
    // Skipping the body entirely gets the request refused for its content type rather than for
    // the field that is actually missing, which is a worse error to read
    try (MockApi api = new MockApi()) {
      api.enqueueError(400, MockApi.JSON_CONTENT_TYPE,
          "{\"name\":\"ValidationError\",\"fields\":[{\"property\":\"data\",\"message\":\"Required\"}]}");

      assertThrows(
          com.useanvil.anvil.errors.AnvilRequestException.class,
          () -> api.client().fillPdf("tmpl123", new FillPdfRequest()));

      RecordedRequest request = api.server().takeRequest();
      assertEquals("{}", request.getBody().readUtf8());
      assertEquals("application/json", request.getHeader("Content-Type"));
    }
  }

  @Test
  void generatesAPdfFromHtml() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      byte[] pdf = api.client().generatePdf(new GenerateHtmlPdfRequest()
          .title("Letter")
          .type("html")
          .data(new GenerateHtmlPdfRequestData().html("<h1>Hi</h1>")));

      assertArrayEquals(PDF, pdf);
      RecordedRequest request = api.server().takeRequest();
      assertEquals("POST", request.getMethod());
      assertEquals("/api/v1/generate-pdf", request.getPath());
    }
  }

  @Test
  void downloadsADocumentGroupAsAZip() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary("application/zip", PDF);

      api.client().downloadDocuments("dg123");

      RecordedRequest request = api.server().takeRequest();
      assertEquals("GET", request.getMethod());
      assertEquals("/api/document-group/dg123.zip", request.getPath());
      assertNull(request.getHeader("Content-Type"), "a GET sends no body, so it names no content type");
    }
  }

  @Test
  void streamsAResponseRatherThanHoldingItInMemory() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      try (RestResponse response = api.client().fillPdfResponse("tmpl123", new FillPdfRequest(), null)) {
        try (InputStream stream = response.stream()) {
          assertArrayEquals(PDF, readAll(stream));
        }
        assertEquals(MockApi.PDF_CONTENT_TYPE, response.contentType());
        assertEquals(200, response.statusCode());
      }
    }
  }

  @Test
  void writesAFilledPdfStraightToAFile(@TempDir Path directory) throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);
      Path destination = directory.resolve("nested").resolve("filled.pdf");

      Path written = api.client().fillPdfToFile("tmpl123", new FillPdfRequest(), destination);

      assertEquals(destination, written);
      assertArrayEquals(PDF, Files.readAllBytes(written));
    }
  }

  @Test
  void writesAGeneratedPdfAndADownloadToFiles(@TempDir Path directory) throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF).enqueueBinary("application/zip", PDF);
      Anvil anvil = api.client();

      Path pdf = anvil.generatePdfToFile(new GenerateHtmlPdfRequest(), directory.resolve("out.pdf"));
      Path zip = anvil.downloadDocumentsToFile("dg123", directory.resolve("out.zip"));

      assertArrayEquals(PDF, Files.readAllBytes(pdf));
      assertArrayEquals(PDF, Files.readAllBytes(zip));
    }
  }

  @Test
  void sendsAnyRequestTheApiTakes() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"ok\":true}");
      Map<String, Object> payload = Collections.singletonMap("anything", 1);

      try (RestResponse response = api.client().requestRest("PATCH", "api/v1/anything", payload, null)) {
        assertEquals(200, response.statusCode());
      }

      RecordedRequest request = api.server().takeRequest();
      assertEquals("PATCH", request.getMethod());
      assertEquals("/api/v1/anything", request.getPath(), "a path without a leading slash still resolves");
      assertEquals("{\"anything\":1}", request.getBody().readUtf8());
    }
  }

  @Test
  void refusesAUrlOnAnotherHost() throws Exception {
    // It would be sent this client's credentials
    try (MockApi api = new MockApi()) {
      IllegalArgumentException thrown = assertThrows(
          IllegalArgumentException.class,
          () -> api.client().requestRest("GET", "https://example.com/steal"));

      assertTrue(thrown.getMessage().contains("not on this client's base URL"), thrown.getMessage());
    }
  }

  @Test
  void refusesAHostThatOnlyLooksLikeTheBaseUrl() throws Exception {
    // Comparing the text would let these through and hand an attacker the API key:
    // everything before the @ is userinfo, and a suffix domain is a different host.
    try (MockApi api = new MockApi()) {
      Anvil anvil = api.clientBuilder().baseUrl("https://app.useanvil.com").build();

      for (String attack : new String[] {
          "https://app.useanvil.com@evil.test/steal",
          "https://app.useanvil.com.evil.test/steal",
          "https://app.useanvil.com:8443/steal",
          "http://app.useanvil.com/steal",
      }) {
        assertThrows(IllegalArgumentException.class, () -> anvil.requestRest("GET", attack), attack);
      }
    }
  }

  @Test
  void treatsADefaultPortAsTheSameOrigin() throws Exception {
    // Same origin spelled with the scheme's default port. The guard must not refuse it, so
    // the request has to get as far as the network: a 1ms timeout makes that fail fast,
    // and the point is which exception comes back.
    try (MockApi api = new MockApi()) {
      Anvil anvil = api.clientBuilder()
          .baseUrl("http://app.useanvil.test")
          .timeout(java.time.Duration.ofMillis(1))
          .maxRetries(0)
          .build();

      RuntimeException thrown = assertThrows(
          RuntimeException.class,
          () -> anvil.requestRest("GET", "http://app.useanvil.test:80/api/v1/anything").close());

      assertTrue(
          thrown instanceof AnvilConnectionException,
          "80 is http's default port, so this is the same origin and should reach the network, "
              + "not be refused by the guard. Got: " + thrown);
    }
  }

  @Test
  void acceptsAFullUrlOnItsOwnBaseUrl() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{\"ok\":true}");

      try (RestResponse response = api.client().requestRest("GET", api.baseUrl() + "/api/v1/anything")) {
        assertEquals(200, response.statusCode());
      }
    }
  }

  @Test
  void followsADownloadRedirectWithoutHandingOverTheCredentials() throws Exception {
    // downloadDocuments really does redirect to signed storage, so this has to work, and the
    // Authorization header must not go to the other host. The JDK's HttpClient drops it on any
    // cross-host redirect whatever this client asks for, so this pins the JDK's behaviour rather
    // than the client's: it is here to catch a JDK or a caller-supplied HttpClient that stops
    // doing it, which is why no change to this client can make it fail.
    try (MockApi api = new MockApi(); MockApi storage = new MockApi()) {
      storage.enqueueBinary("application/zip", PDF);
      api.enqueue(new okhttp3.mockwebserver.MockResponse()
          .setResponseCode(302)
          .setHeader("Location", storage.baseUrl() + "/signed/docs.zip"));

      byte[] zip = api.client().downloadDocuments("dg123");

      assertArrayEquals(PDF, zip);
      assertTrue(api.server().takeRequest().getHeader("Authorization").startsWith("Basic "));
      RecordedRequest signed = storage.server().takeRequest();
      assertEquals("/signed/docs.zip", signed.getPath());
      assertNull(signed.getHeader("Authorization"), "the credentials stop at Anvil");
    }
  }

  @Test
  void encodesAnIdBeforePuttingItInThePath() throws Exception {
    // An eid is alphanumeric, so this is defensive: an id with a slash in it must not reach a
    // different endpoint
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF).enqueueBinary("application/zip", PDF);
      Anvil anvil = api.client();

      anvil.fillPdf("a b/c", new FillPdfRequest());
      assertEquals("/api/v1/fill/a%20b%2Fc.pdf", api.server().takeRequest().getPath());

      anvil.downloadDocuments("d/e");
      assertEquals("/api/document-group/d%2Fe.zip", api.server().takeRequest().getPath());
    }
  }

  @Test
  void sendsAPayloadGivenAsJsonTextAsItStands() throws Exception {
    // Someone pasting a body out of the API docs means the JSON, not a JSON string literal
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      api.client().fillPdf("tmpl123", "{\"title\":\"Order 1234\",\"data\":{\"name\":\"Sally\"}}");

      RecordedRequest request = api.server().takeRequest();
      assertEquals("{\"title\":\"Order 1234\",\"data\":{\"name\":\"Sally\"}}", request.getBody().readUtf8());
      assertEquals("application/json", request.getHeader("Content-Type"));
    }
  }

  @Test
  void saysHowLongItWaitedBeforeTheTimeout() throws Exception {
    // "timed out after PT0.001S" is not a sentence anyone wants in a log
    try (MockApi api = new MockApi()) {
      api.enqueue(new okhttp3.mockwebserver.MockResponse()
          .setHeader("Content-Type", MockApi.PDF_CONTENT_TYPE)
          .setHeadersDelay(5, java.util.concurrent.TimeUnit.SECONDS)
          .setBody("late"));

      AnvilTimeoutException thrown = assertThrows(
          AnvilTimeoutException.class,
          () -> api.clientBuilder()
              .timeout(java.time.Duration.ofMillis(200))
              .build()
              .fillPdf("tmpl123", new FillPdfRequest()));

      assertTrue(thrown.getMessage().contains("timed out after 200ms"), thrown.getMessage());
    }
  }

  @Test
  void printsItselfWithoutItsCredentials() throws Exception {
    try (MockApi api = new MockApi()) {
      String described = api.client().toString();

      assertEquals("Anvil{baseUrl=" + api.baseUrl() + ", userAgent=java-anvil/" + Version.VERSION + "}", described);
      assertTrue(!described.contains("test-key"), described);
    }
  }

  @Test
  void refusesAPathThatIsNotAPath() throws Exception {
    try (MockApi api = new MockApi()) {
      assertThrows(
          IllegalArgumentException.class,
          () -> api.client().requestRest("GET", "/api/v1/a b c"));
    }
  }

  @Test
  void refusesToWriteWithNowhereToWriteTo() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      assertThrows(
          IllegalArgumentException.class,
          () -> api.client().fillPdfToFile("tmpl123", new FillPdfRequest(), null));
    }
  }

  @Test
  void reportsAFileItCannotWrite(@TempDir Path directory) throws Exception {
    Path blocked = Files.createFile(directory.resolve("blocker"));
    try (MockApi api = new MockApi()) {
      api.enqueueBinary(MockApi.PDF_CONTENT_TYPE, PDF);

      // A file cannot be a directory's parent
      AnvilException thrown = assertThrows(
          AnvilException.class,
          () -> api.client().fillPdfToFile(
              "tmpl123", new FillPdfRequest(), blocked.resolve("nested").resolve("out.pdf")));

      assertTrue(thrown.getMessage().startsWith("Could not write to"), thrown.getMessage());
    }
  }

  @Test
  void refusesAMissingIdRatherThanAskingTheApiAboutIt() throws Exception {
    try (MockApi api = new MockApi()) {
      Anvil anvil = api.client();

      assertThrows(IllegalArgumentException.class, () -> anvil.fillPdf("", new FillPdfRequest()));
      assertThrows(IllegalArgumentException.class, () -> anvil.downloadDocuments(null));
    }
  }

  private static byte[] readAll(InputStream stream) throws Exception {
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    byte[] buffer = new byte[1024];
    int count;
    while ((count = stream.read(buffer)) > 0) {
      out.write(buffer, 0, count);
    }
    return out.toByteArray();
  }
}
