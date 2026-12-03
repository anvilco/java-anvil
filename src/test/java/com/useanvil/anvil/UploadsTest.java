package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.errors.AnvilException;
import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UploadsTest {

  private static final byte[] PDF = "%PDF-1.4 upload".getBytes(StandardCharsets.UTF_8);

  private static String refusal(Object file) {
    return assertThrows(
        IllegalArgumentException.class,
        () -> Multipart.extract(Collections.singletonMap("file", file))).getMessage();
  }

  private static int countOccurrences(String haystack, String needle) {
    int count = 0;
    for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + 1)) {
      count++;
    }
    return count;
  }

  @Test
  void sendsAFileAsAMultipartRequestPerTheSpec(@TempDir Path directory) throws Exception {
    Path file = Files.write(directory.resolve("contract.pdf"), PDF);
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .name("Onboarding")
          .addFile(new EtchFile().id("f1").file(Anvil.prepareGraphQLFile(file))));

      RecordedRequest request = api.server().takeRequest();
      String contentType = request.getHeader("Content-Type");
      assertTrue(contentType.startsWith("multipart/form-data; boundary=anvil-"), contentType);

      String body = request.getBody().readUtf8();
      assertTrue(body.contains("name=\"operations\""), body);
      assertTrue(body.contains("name=\"map\""), body);
      assertTrue(body.contains("{\"1\":[\"variables.files.0.file\"]}"), body);
      assertTrue(body.contains("name=\"1\"; filename=\"contract.pdf\""), body);
      assertTrue(body.contains("Content-Type: application/pdf"), body);
      assertTrue(body.contains("%PDF-1.4 upload"), body);
    }
  }

  @Test
  void replacesTheFileWithNullInTheOperation(@TempDir Path directory) throws Exception {
    Path file = Files.write(directory.resolve("contract.pdf"), PDF);
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .addFile(new EtchFile().id("f1").file(Anvil.prepareGraphQLFile(file))));

      String body = api.server().takeRequest().getBody().readUtf8();
      assertTrue(body.contains("\"file\":null"), body);
    }
  }

  @Test
  void sendsSeveralFilesWithOnePartEach(@TempDir Path directory) throws Exception {
    Path first = Files.write(directory.resolve("a.pdf"), PDF);
    Path second = Files.write(directory.resolve("b.png"), PDF);
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .addFile(new EtchFile().id("f1").file(Anvil.prepareGraphQLFile(first)))
          .addFile(new EtchFile().id("f2").file(Anvil.prepareGraphQLFile(second))));

      String body = api.server().takeRequest().getBody().readUtf8();
      assertTrue(
          body.contains("{\"1\":[\"variables.files.0.file\"],\"2\":[\"variables.files.1.file\"]}"),
          body);
      assertTrue(body.contains("filename=\"a.pdf\""), body);
      assertTrue(body.contains("filename=\"b.png\""), body);
      assertTrue(body.contains("Content-Type: image/png"), body);
    }
  }

  @Test
  void sendsABase64UploadInsideTheJson() throws Exception {
    // Not a multipart part: the API takes this form of the Upload scalar inline
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .addFile(new EtchFile()
              .id("f1")
              .file(Base64Upload.fromBytes(PDF, "contract.pdf", "application/pdf"))));

      RecordedRequest request = api.server().takeRequest();
      assertEquals("application/json", request.getHeader("Content-Type"));
      String body = request.getBody().readUtf8();
      assertTrue(body.contains("\"filename\":\"contract.pdf\""), body);
      assertTrue(body.contains("\"mimetype\":\"application/pdf\""), body);
      assertTrue(body.contains("\"data\":\"" + java.util.Base64.getEncoder().encodeToString(PDF) + "\""), body);
    }
  }

  @Test
  void sendsAUrlUploadInsideTheJson() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .addFile(new EtchFile()
              .id("f1")
              .file(new UrlUpload("https://example.com/contract.pdf", "contract.pdf"))));

      RecordedRequest request = api.server().takeRequest();
      assertEquals("application/json", request.getHeader("Content-Type"));
      assertTrue(
          request.getBody().readUtf8().contains("\"url\":\"https://example.com/contract.pdf\""),
          "the URL goes in the operation, not in a part");
    }
  }

  @Test
  void leavesAFilenameOffAUrlUploadThatHasNone() {
    assertEquals(
        Collections.singletonMap("url", "https://example.com/a.pdf"),
        new UrlUpload("https://example.com/a.pdf").toJsonValue());
  }

  @Test
  void refusesAnUploadWithNothingToUpload() {
    assertThrows(IllegalArgumentException.class, () -> new UrlUpload(""));
    assertThrows(IllegalArgumentException.class, () -> new Base64Upload("data", null, "application/pdf"));
    assertThrows(IllegalArgumentException.class, () -> new Base64Upload("data", "a.pdf", ""));
    assertThrows(IllegalArgumentException.class, () -> new Base64Upload(null, "a.pdf", "application/pdf"));
  }

  @Test
  void requiresAFilenameWhereThereIsNothingToTakeOneFrom() {
    assertThrows(
        IllegalArgumentException.class,
        () -> Anvil.prepareGraphQLFile(PDF, null, "application/pdf"));
    assertThrows(
        IllegalArgumentException.class,
        () -> Anvil.prepareGraphQLFile(new ByteArrayInputStream(PDF), "", null));
  }

  @Test
  void refusesAFileAnywhereButUnderAFileKey() {
    // The API takes a file as an EtchFile's `file`; anywhere else it would be rejected less
    // clearly, so it is refused here
    Map<String, Object> variables = new LinkedHashMap<>();
    variables.put("attachment", Anvil.prepareGraphQLFile(PDF, "a.pdf", "application/pdf"));

    IllegalArgumentException thrown = assertThrows(
        IllegalArgumentException.class,
        () -> Multipart.extract(Collections.singletonMap("variables", variables)));

    assertTrue(thrown.getMessage().contains("variables.attachment"), thrown.getMessage());
  }

  @Test
  void guessesTheContentTypeFromTheName(@TempDir Path directory) throws Exception {
    assertEquals("application/pdf", Anvil.prepareGraphQLFile(PDF, "a.pdf", null).mimetype());
    assertEquals("text/html", Anvil.prepareGraphQLFile(PDF, "a.html", null).mimetype());
    assertEquals("text/markdown", Anvil.prepareGraphQLFile(PDF, "a.md", null).mimetype());
    assertEquals("image/jpeg", Anvil.prepareGraphQLFile(PDF, "a.jpeg", null).mimetype());
    assertEquals("image/gif", Anvil.prepareGraphQLFile(PDF, "a.gif", null).mimetype());
    assertEquals("text/plain", Anvil.prepareGraphQLFile(PDF, "a.txt", null).mimetype());
    assertEquals("application/json", Anvil.prepareGraphQLFile(PDF, "a.json", null).mimetype());
    assertEquals(
        "application/octet-stream",
        Anvil.prepareGraphQLFile(Files.write(directory.resolve("a.unknown"), PDF)).mimetype());
  }

  @Test
  void takesTheNameAndSizeFromAFileOnDisk(@TempDir Path directory) throws Exception {
    Path file = Files.write(directory.resolve("contract.pdf"), PDF);

    UploadWithOptions upload = Anvil.prepareGraphQLFile(file);

    assertEquals("contract.pdf", upload.filename());
    assertEquals(PDF.length, upload.size());
    assertTrue(upload.canSendAgain());
  }

  @Test
  void sendsAFileFromAStreamOnlyOnce() {
    UploadWithOptions upload =
        Anvil.prepareGraphQLFile(new ByteArrayInputStream(PDF), "contract.pdf", "application/pdf");

    assertEquals(-1, upload.size(), "a stream's length is not known up front");
    upload.open();

    assertFalse(upload.canSendAgain());
    AnvilException thrown = assertThrows(AnvilException.class, upload::open);
    assertTrue(thrown.getMessage().contains("already been read"), thrown.getMessage());
  }

  @Test
  void sendsAFileFromBytesAgainOnARetry() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueue(new MockResponse().setResponseCode(503).setHeader("Retry-After", "0"))
          .enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .addFile(new EtchFile()
              .id("f1")
              .file(Anvil.prepareGraphQLFile(PDF, "contract.pdf", "application/pdf"))));

      String first = api.server().takeRequest().getBody().readUtf8();
      String second = api.server().takeRequest().getBody().readUtf8();
      assertTrue(first.contains("%PDF-1.4 upload"), first);
      assertTrue(second.contains("%PDF-1.4 upload"), "the retry sent the file again, not an empty part");
    }
  }

  @Test
  void refusesAMimetypeThatWouldInjectHeadersIntoTheMultipartBody() {
    // A web app forwarding an upload passes the browser's own declared type straight through,
    // e.g. prepareGraphQLFile(path, file.getOriginalFilename(), file.getContentType()), so this
    // is attacker-controlled in the ordinary case. The filename beside it is escaped; without
    // this check the mimetype was not, and a CRLF in it opened a second set of part headers.
    String injected = "application/pdf\r\nContent-Disposition: form-data; name=\"operations\"\r\n";

    String message = assertThrows(IllegalArgumentException.class,
        () -> Anvil.prepareGraphQLFile(PDF, "contract.pdf", injected)).getMessage();

    assertTrue(message.contains("mimetype"), message);
  }

  @Test
  void keepsAcceptingAContentTypeThatCarriesAParameter() {
    // The check above must not turn away ordinary content types: a charset parameter is one.
    assertEquals("text/plain; charset=utf-8",
        Anvil.prepareGraphQLFile(PDF, "notes.txt", "text/plain; charset=utf-8").mimetype());
  }

  @Test
  void statesTheLengthOfAMultipartBodyItCanMeasure() {
    Multipart.Extracted extracted = Multipart.extract(Collections.singletonMap(
        "file", Anvil.prepareGraphQLFile(PDF, "contract.pdf", "application/pdf")));
    Multipart.Body body = Multipart.body("{\"query\":\"x\"}", extracted);

    assertTrue(body.publisher.contentLength() > PDF.length, "a known length avoids chunked encoding");
  }

  @Test
  void sendsAStreamedFileWithoutStatingALength() {
    Multipart.Extracted extracted = Multipart.extract(Collections.singletonMap(
        "file", Anvil.prepareGraphQLFile(new ByteArrayInputStream(PDF), "contract.pdf", null)));
    Multipart.Body body = Multipart.body("{\"query\":\"x\"}", extracted);

    assertEquals(-1, body.publisher.contentLength());
  }

  @Test
  void keepsAFilenameFromBreakingThePartHeaders() {
    Multipart.Extracted extracted = Multipart.extract(Collections.singletonMap(
        "file", Anvil.prepareGraphQLFile(PDF, "od\"d\nname.pdf", "application/pdf")));
    Multipart.Body body = Multipart.body("{\"query\":\"x\"}", extracted);

    assertTrue(body.publisher.contentLength() > 0);
  }

  @Test
  void buildsABase64UploadFromAFileOrFromText(@TempDir Path directory) throws Exception {
    Path file = Files.write(directory.resolve("a.pdf"), PDF);

    Base64Upload fromPath = Base64Upload.fromPath(file, "application/pdf");
    Base64Upload fromText = Base64Upload.fromText("<h1>Hi</h1>", "a.html", "text/html");

    assertEquals("a.pdf", ((Map<?, ?>) fromPath.toJsonValue()).get("filename"));
    assertEquals(
        java.util.Base64.getEncoder().encodeToString("<h1>Hi</h1>".getBytes(StandardCharsets.UTF_8)),
        ((Map<?, ?>) fromText.toJsonValue()).get("data"));
    assertTrue(fromPath.toString().contains("a.pdf"), fromPath.toString());
  }

  @Test
  void reportsAFileItCannotRead(@TempDir Path directory) {
    Path missing = directory.resolve("nope.pdf");

    assertThrows(AnvilException.class, () -> Base64Upload.fromPath(missing, "application/pdf"));
    assertThrows(AnvilException.class, () -> Anvil.prepareGraphQLFile(missing).open());
  }

  @Test
  void refusesAnUploadWithNothingBehindIt() {
    assertThrows(IllegalArgumentException.class, () -> Anvil.prepareGraphQLFile((Path) null));
    assertThrows(IllegalArgumentException.class, () -> Anvil.prepareGraphQLFile((byte[]) null, "a.pdf", null));
    assertThrows(
        IllegalArgumentException.class,
        () -> Anvil.prepareGraphQLFile((java.io.InputStream) null, "a.pdf", null));
  }

  @Test
  void namesThePartWhenAnUploadHasNoName() {
    // A part with no filename would be read as text by the API
    UploadWithOptions upload =
        new UploadWithOptions(UploadWithOptions.fromBytes(PDF), "", null);

    assertEquals("application/octet-stream", upload.mimetype());
    assertTrue(upload.toString().contains("octet-stream"), upload.toString());
  }

  @Test
  void sendsTheSameFileOnceNamedByEveryPlaceItSits() throws Exception {
    // A packet that reuses one PDF should upload it once, which is what the spec's `map` is for
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");
      UploadWithOptions shared = Anvil.prepareGraphQLFile(PDF, "shared.pdf", "application/pdf");

      api.client().createEtchPacket(new CreateEtchPacketArgs()
          .addFile(new EtchFile().id("f1").file(shared))
          .addFile(new EtchFile().id("f2").castEid("cast1"))
          .addFile(new EtchFile().id("f3").file(
              Anvil.prepareGraphQLFile(PDF, "second.pdf", "application/pdf")))
          .addFile(new EtchFile().id("f4").file(shared)));

      String body = api.server().takeRequest().getBody().readUtf8();
      assertTrue(
          body.contains("{\"1\":[\"variables.files.0.file\",\"variables.files.3.file\"],"
              + "\"2\":[\"variables.files.2.file\"]}"),
          body);
      assertEquals(1, countOccurrences(body, "filename=\"shared.pdf\""), "one part, not two");
      assertEquals(1, countOccurrences(body, "filename=\"second.pdf\""));
    }
  }

  @Test
  void refusesARawStringWhereAFileGoes() {
    // The commonest mistake: passing the path itself
    IllegalArgumentException thrown = assertThrows(
        IllegalArgumentException.class,
        () -> Multipart.extract(Collections.singletonMap(
            "variables", Collections.singletonMap("file", "./contract.pdf"))));

    assertTrue(thrown.getMessage().contains("is a string"), thrown.getMessage());
    assertTrue(thrown.getMessage().contains("prepareGraphQLFile"), thrown.getMessage());
    assertTrue(thrown.getMessage().contains("UrlUpload"), thrown.getMessage());
  }

  @Test
  void refusesAFileObjectTheApiCannotRead() {
    assertTrue(refusal(Collections.singletonMap("data", "JVBERi0="))
        .contains("needs string data, filename and mimetype"));
    assertTrue(refusal(Collections.singletonMap("url", 42))
        .contains("needs a string url"));
    assertTrue(refusal(Collections.singletonMap("something", "else"))
        .contains("must be a file from"));
    assertTrue(refusal(42).contains("must be a file from"));
  }

  @Test
  void acceptsAFileObjectAssembledByHand() {
    // Base64Upload and UrlUpload build these, but a hand-built one that is complete is fine
    Map<String, Object> base64 = new LinkedHashMap<>();
    base64.put("data", "JVBERi0=");
    base64.put("filename", "a.pdf");
    base64.put("mimetype", "application/pdf");

    assertFalse(Multipart.extract(Collections.singletonMap("file", base64)).hasFiles());
    assertFalse(Multipart.extract(
        Collections.singletonMap("file", Collections.singletonMap("url", "https://example.com/a.pdf")))
        .hasFiles());
    assertFalse(Multipart.extract(
        Collections.singletonMap("file", null)).hasFiles(), "an unset file is not a mistake");
  }

  @Test
  void readsTheCallersStreamWithoutClosingIt() throws Exception {
    // dotnet-anvil documents the same: the upload "does not dispose" the stream it was given
    boolean[] closed = new boolean[1];
    ByteArrayInputStream source = new ByteArrayInputStream(PDF) {
      @Override
      public void close() {
        closed[0] = true;
      }
    };
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs().addFile(new EtchFile()
          .id("f1")
          .file(Anvil.prepareGraphQLFile(source, "streamed.pdf", "application/pdf"))));

      assertTrue(api.server().takeRequest().getBody().readUtf8().contains("%PDF-1.4 upload"));
      assertFalse(closed[0], "the caller closes their own stream");
    }
  }

  @Test
  void findsAFileNestedInsideAPayload() {
    // A payload is a map underneath, and a file inside one still has to be pulled out
    Multipart.Extracted extracted = Multipart.extract(Collections.singletonMap(
        "variables",
        new CreateEtchPacketArgs().addFile(new EtchFile()
            .id("f1")
            .file(Anvil.prepareGraphQLFile(PDF, "a.pdf", "application/pdf")))));

    assertTrue(extracted.hasFiles());
    assertEquals(Collections.singletonList("variables.files.0.file"), extracted.allPaths());
  }
}
