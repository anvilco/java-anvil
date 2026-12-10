// Runs every method of java-anvil against a real Anvil environment and prints
// PASS, FAIL or SKIP for each check. Exits non-zero if anything failed.
//
//   ANVIL_API_KEY=yourKey ./gradlew testClient
//
// Environment:
//   ANVIL_API_KEY          required
//   ANVIL_BASE_URL         defaults to https://staging.useanvil.com
//   ANVIL_PDF_TEMPLATE_ID  a PDF template to fill. Defaults to the first one in your
//                          organization that has example data
//   ANVIL_FORGE_EID        a webform to submit to. Defaults to the first one in your
//                          organization; its checks SKIP when there is none
//   ANVIL_ACCESS_TOKEN     an OAuth token; the Bearer check SKIPs without one
//
// Everything it creates, it deletes. Templates and webforms it was given are
// left alone: the environment is shared with the other Anvil SDKs.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.Base64Upload;
import com.useanvil.anvil.GraphQLResponse;
import com.useanvil.anvil.RestResponse;
import com.useanvil.anvil.UrlUpload;
import com.useanvil.anvil.errors.AnvilConnectionException;
import com.useanvil.anvil.errors.AnvilTimeoutException;
import com.useanvil.anvil.graphql.Mutations;
import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import com.useanvil.anvil.payloads.EtchSigner;
import com.useanvil.anvil.payloads.FillPdfRequest;
import com.useanvil.anvil.payloads.ForgeSubmitArgs;
import com.useanvil.anvil.payloads.GenerateHtmlPdfRequest;
import com.useanvil.anvil.payloads.GenerateHtmlPdfRequestData;
import com.useanvil.anvil.payloads.GenerateMarkdownPdfRequest;
import com.useanvil.anvil.payloads.GenerateMarkdownPdfRequestData;
import com.useanvil.anvil.types.EtchPacket;
import com.useanvil.anvil.types.Submission;
import com.useanvil.anvil.types.User;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** The live integration run. See the header comment for the environment it reads. */
public class TestClient {

  private static final String DEFAULT_BASE_URL = "https://staging.useanvil.com";

  // Found in the organization when ANVIL_PDF_TEMPLATE_ID and ANVIL_FORGE_EID are not set,
  // so the run works against any account, and so the fill uses data the template accepts
  private static Anvil anvilUnderTest;
  private static String baseUrl;
  private static String castEid;
  private static Map<String, Object> castData;
  private static String forgeEid;

  private static int passed;
  private static int failed;
  private static int skipped;

  // Everything created during the run, undone at the end whatever happened
  // Anvil fetches a URL upload itself, so it has to be reachable from its servers
  private static final String PUBLIC_PDF_URL =
      "https://www.w3.org/WAI/ER/tests/xhtml/testfiles/resources/pdf/dummy.pdf";

  // Our own id for the file inside a packet; the signer's fields and the fill data refer to it
  private static final String FILE_ID = "templatePdf";

  private static final List<String> ETCH_PACKET_EIDS = new ArrayList<>();
  private static final List<String> WELD_DATA_EIDS = new ArrayList<>();

  /**
   * Runs every check.
   *
   * @param args ignored; configuration comes from the environment
   */
  public static void main(String[] args) {
    String apiKey = System.getenv("ANVIL_API_KEY");
    if (apiKey == null || apiKey.isEmpty()) {
      System.err.println("ANVIL_API_KEY is required");
      System.exit(1);
    }
    baseUrl = env("ANVIL_BASE_URL", DEFAULT_BASE_URL);
    castEid = System.getenv("ANVIL_PDF_TEMPLATE_ID");
    forgeEid = System.getenv("ANVIL_FORGE_EID");
    String accessToken = System.getenv("ANVIL_ACCESS_TOKEN");

    System.out.println("java-anvil " + com.useanvil.anvil.Version.VERSION + " against " + baseUrl);
    System.out.println();

    Anvil anvil = Anvil.builder().apiKey(apiKey).baseUrl(baseUrl).build();
    anvilUnderTest = anvil;

    try {
      discover(anvil);
      currentUser(anvil);
      rawRest(anvil);
      fillPdf(anvil);
      generateHtmlPdf(anvil);
      generateMarkdownPdf(anvil);
      etchPacketWithMultipartUpload(anvil);
      etchPacketWithBase64Upload(anvil);
      etchPacketWithUrlUpload(anvil);
      etchPacketWithAnInPersonSigner(anvil);
      rawGraphQlWithAMultipartUpload(anvil);
      rawGraphQlWithAUrlUpload(anvil);
      String sentPacketEid = etchPacketFromATemplate(anvil);
      downloadDocuments(anvil, sentPacketEid);
      forgeSubmit(anvil);
      rateLimiting(anvil, apiKey, baseUrl);
      bearerAuth(baseUrl, accessToken);
    } finally {
      cleanUp(anvil);
    }

    System.out.println();
    System.out.println(passed + " passed, " + failed + " failed, " + skipped + " skipped");
    System.exit(failed > 0 ? 1 : 0);
  }

  // ---------------------------------------------------------------------
  // The checks

  // Finds a PDF template with example data, and a webform, so the run works against any
  // organization and the fill uses data the template actually accepts. Nothing is created:
  // the environment is shared with the other Anvil SDKs.
  private static void discover(Anvil anvil) {
    check("requestGraphQL (discovery)", () -> {
      GraphQLResponse response = anvil.requestGraphQL(
          "query TestClient {\n"
              + "  currentUser { eid }\n"
              + "  organization {\n"
              + "    eid\n"
              + "    casts(limit: 50) { items { eid exampleData } }\n"
              + "    forges(isArchived: false) { eid }\n"
              + "  }\n"
              + "}",
          null);
      require(response.dig("data", "currentUser", "eid") != null, "no currentUser came back");
      Object organizationEid = response.dig("data", "organization", "eid");
      require(organizationEid != null, "no organization came back");

      if (forgeEid == null || forgeEid.isEmpty()) {
        forgeEid = asString(response.dig("data", "organization", "forges", 0, "eid"));
      }

      if (castEid != null && !castEid.isEmpty()) {
        // The API will not fill a PDF with empty data, so use the template's own example data
        GraphQLResponse cast = anvil.requestGraphQL(
            "query TestClientCast ($eid: String!) { cast(eid: $eid) { exampleData } }",
            Collections.singletonMap("eid", castEid));
        castData = asMap(cast.dig("data", "cast", "exampleData"));
      } else {
        for (int i = 0; ; i++) {
          Object eid = response.dig("data", "organization", "casts", "items", i, "eid");
          if (eid == null) {
            break;
          }
          Map<String, Object> example =
              asMap(response.dig("data", "organization", "casts", "items", i, "exampleData"));
          if (example != null && !example.isEmpty()) {
            castEid = asString(eid);
            castData = example;
            break;
          }
        }
      }
      require(castEid != null, "no PDF template with example data in this organization");
      return "organization " + organizationEid + ", template " + castEid
          + (forgeEid == null ? ", no webform" : ", webform " + forgeEid);
    });
  }

  private static void currentUser(Anvil anvil) {
    check("getCurrentUser", () -> {
      User user = anvil.getCurrentUser();
      require(user != null && user.eid() != null, "no user came back");
      return user.name() + " <" + user.email() + ">";
    });
  }

  private static void rawRest(Anvil anvil) {
    check("requestRest", () -> {
      Map<String, Object> payload = new LinkedHashMap<>();
      payload.put("title", "java-anvil test client");
      payload.put("data", castData);
      try (RestResponse response =
          anvil.requestRest("POST", "/api/v1/fill/" + castEid + ".pdf", payload, null)) {
        byte[] pdf = response.bytes();
        require(isPdf(pdf), "the response was not a PDF");
        return pdf.length + " bytes";
      }
    });
  }

  private static void fillPdf(Anvil anvil) {
    check("fillPdf", () -> {
      byte[] pdf = anvil.fillPdf(castEid, new FillPdfRequest()
          .title("java-anvil test client")
          .fontSize(10)
          .data(castData));
      require(isPdf(pdf), "the response was not a PDF");
      return pdf.length + " bytes";
    });

    check("fillPdf at VERSION_LATEST", () -> {
      byte[] pdf = anvil.fillPdf(
          castEid,
          new FillPdfRequest().data(castData),
          new com.useanvil.anvil.RequestOptions().versionNumber(Anvil.VERSION_LATEST));
      require(isPdf(pdf), "the response was not a PDF");
      return pdf.length + " bytes";
    });

    check("fillPdfToFile", () -> {
      Path output = Files.createTempFile("java-anvil-fill", ".pdf");
      try {
        anvil.fillPdfToFile(castEid, new FillPdfRequest().data(castData), output);
        require(isPdf(Files.readAllBytes(output)), "the file was not a PDF");
        return Files.size(output) + " bytes";
      } finally {
        Files.deleteIfExists(output);
      }
    });

    check("fillPdfResponse streams", () -> {
      try (RestResponse response = anvil.fillPdfResponse(castEid, new FillPdfRequest().data(castData), null)) {
        byte[] pdf = readAll(response.stream());
        require(isPdf(pdf), "the stream was not a PDF");
        return pdf.length + " bytes";
      }
    });
  }

  private static void generateHtmlPdf(Anvil anvil) {
    check("generatePdf from HTML", () -> {
      byte[] pdf = anvil.generatePdf(new GenerateHtmlPdfRequest()
          .title("java-anvil test client")
          .type("html")
          .data(new GenerateHtmlPdfRequestData()
              .html("<h1>Hello</h1><p>From the java-anvil test client.</p>")
              .css("body { font-family: Helvetica, sans-serif; }")));
      require(isPdf(pdf), "the response was not a PDF");
      return pdf.length + " bytes";
    });
  }

  private static void generateMarkdownPdf(Anvil anvil) {
    check("generatePdf from Markdown", () -> {
      byte[] pdf = anvil.generatePdf(new GenerateMarkdownPdfRequest()
          .title("java-anvil test client")
          .addData(new GenerateMarkdownPdfRequestData().label("Name").content("Sally Jones"))
          .addData(new GenerateMarkdownPdfRequestData().content("Lorem **ipsum** dolor sit _amet_")));
      require(isPdf(pdf), "the response was not a PDF");
      return pdf.length + " bytes";
    });
  }

  private static void etchPacketWithMultipartUpload(Anvil anvil) {
    check("createEtchPacket with a multipart upload", () -> {
      Path pdf = samplePdf(anvil);
      try {
        return createPacket(anvil, new EtchFile()
            .id("uploaded")
            .filename("multipart.pdf")
            .file(Anvil.prepareGraphQLFile(pdf))).eid();
      } finally {
        Files.deleteIfExists(pdf);
      }
    });
  }

  private static void etchPacketWithBase64Upload(Anvil anvil) {
    check("createEtchPacket with a base64 upload", () -> createPacket(anvil, new EtchFile()
        .id("uploaded")
        .filename("base64.pdf")
        .file(Base64Upload.fromBytes(minimalPdf(), "base64.pdf", "application/pdf"))).eid());
  }

  private static void etchPacketWithUrlUpload(Anvil anvil) {
    check("createEtchPacket with a URL upload", () -> createPacket(anvil, new EtchFile()
        .id("uploaded")
        .filename("url.pdf")
        .file(new UrlUpload(PUBLIC_PDF_URL))).eid());
  }

  private static void etchPacketWithAnInPersonSigner(Anvil anvil) {
    check("createEtchPacket with an in-person signer", () -> {
      EtchPacket packet = anvil.createEtchPacket(new CreateEtchPacketArgs()
          .name("java-anvil test client")
          .isDraft(true)
          .isTest(true)
          .addFile(new EtchFile().id(FILE_ID).castEid(castEid))
          // The third signer type, alongside email and embedded: signs on the sender's device
          .addSigner(signer("in-person"))
          .data(fillData()));
      require(packet != null && packet.eid() != null, "no packet came back");
      ETCH_PACKET_EIDS.add(packet.eid());
      return packet.eid();
    });
  }

  private static void rawGraphQlWithAMultipartUpload(Anvil anvil) {
    check("requestGraphQL with a multipart upload", () -> {
      Map<String, Object> variables = new LinkedHashMap<>();
      variables.put("name", "java-anvil test client");
      variables.put("isTest", true);
      variables.put("isDraft", true);
      variables.put("files", Collections.singletonList(new EtchFile()
          .id("uploaded")
          .filename("raw-multipart.pdf")
          .file(Anvil.prepareGraphQLFile(minimalPdf(), "raw-multipart.pdf", "application/pdf"))));

      GraphQLResponse response = anvil.requestGraphQL(
          Mutations.createEtchPacket("{ eid }"), variables);
      String eid = asString(response.dig("data", "createEtchPacket", "eid"));
      require(eid != null, "no packet came back");
      ETCH_PACKET_EIDS.add(eid);
      return eid;
    });
  }

  private static void rawGraphQlWithAUrlUpload(Anvil anvil) {
    check("requestGraphQL with a URL upload", () -> {
      Map<String, Object> variables = new LinkedHashMap<>();
      variables.put("name", "java-anvil test client");
      variables.put("isTest", true);
      variables.put("isDraft", true);
      variables.put("files", Collections.singletonList(new EtchFile()
          .id("uploaded")
          .filename("raw-url.pdf")
          .file(new UrlUpload(PUBLIC_PDF_URL))));

      GraphQLResponse response = anvil.requestGraphQL(
          Mutations.createEtchPacket("{ eid }"), variables);
      String eid = asString(response.dig("data", "createEtchPacket", "eid"));
      require(eid != null, "no packet came back");
      ETCH_PACKET_EIDS.add(eid);
      return eid;
    });
  }

  private static String etchPacketFromATemplate(Anvil anvil) {
    String[] packetEid = new String[1];

    check("createEtchPacket from a template, sent", () -> {
      // Sent rather than a draft, so the checks below have a document group and a signer to
      // work on. The signer is embedded, so the API emails nobody.
      EtchPacket packet = anvil.createEtchPacket(new CreateEtchPacketArgs()
          .name("java-anvil test client")
          .isDraft(false)
          .isTest(true)
          .addFile(new EtchFile().id(FILE_ID).castEid(castEid))
          .addSigner(signer("embedded"))
          .data(fillData()));
      require(packet != null && packet.eid() != null, "no packet came back");
      ETCH_PACKET_EIDS.add(packet.eid());
      packetEid[0] = packet.eid();
      require("sent".equals(packet.status()), "the packet is " + packet.status() + ", not sent");
      return packet.eid() + " (" + packet.status() + ")";
    });

    check("getEtchPacket", () -> {
      require(packetEid[0] != null, "no packet was created to fetch");
      EtchPacket packet = anvil.getEtchPacket(packetEid[0]);
      require(packetEid[0].equals(packet.eid()), "a different packet came back");
      require(!packet.signers().isEmpty(), "a sent packet should have signers");
      return packet.signers().size() + " signer(s), document group "
          + packet.documentGroup().eid();
    });

    check("getEtchPacket with a response query", () -> {
      require(packetEid[0] != null, "no packet was created to fetch");
      // Without braces, to check the client adds them
      EtchPacket packet = anvil.getEtchPacket(packetEid[0], "eid name");
      require(packet.name() != null, "the response query selected nothing");
      require(packet.status() == null, "a field the query did not select came back anyway");
      return packet.name();
    });

    check("generateEtchSignUrl", () -> {
      require(packetEid[0] != null, "no packet was created to sign");
      EtchPacket packet = anvil.getEtchPacket(packetEid[0]);
      require(!packet.signers().isEmpty(), "the packet has no signers");
      String signerEid = packet.signers().get(0).eid();
      String url = anvil.generateEtchSignUrl(signerEid, "java-anvil-test-client");
      require(url != null && url.startsWith("http"), "no URL came back");
      return "a signing URL for " + signerEid;
    });

    return packetEid[0];
  }

  private static void downloadDocuments(Anvil anvil, String packetEid) {
    check("downloadDocuments", () -> {
      require(packetEid != null, "no packet was sent to download");
      EtchPacket packet = anvil.getEtchPacket(packetEid);
      // A packet only has a document group once it has been sent for signature
      require(packet.documentGroup() != null, "the sent packet has no document group");
      byte[] zip = anvil.downloadDocuments(packet.documentGroup().eid());
      require(zip.length > 1 && zip[0] == 'P' && zip[1] == 'K', "the response was not a zip");
      return zip.length + " bytes";
    });
  }

  private static void forgeSubmit(Anvil anvil) {
    if (forgeEid == null || forgeEid.isEmpty()) {
      skipCheck("forgeSubmit", "no webform in this organization; set ANVIL_FORGE_EID");
      skipCheck("removeWeldData", "no webform in this organization; set ANVIL_FORGE_EID");
      return;
    }

    String[] weldDataEid = new String[1];

    check("forgeSubmit", () -> {
      Submission submission = anvil.forgeSubmit(new ForgeSubmitArgs()
          .forgeEid(forgeEid)
          .isTest(true)
          .payload(Collections.singletonMap("name", "Sally Jones")));
      require(submission != null && submission.eid() != null, "no submission came back");
      if (submission.weldData() != null) {
        weldDataEid[0] = submission.weldData().eid();
        WELD_DATA_EIDS.add(weldDataEid[0]);
      }
      return submission.eid() + " (" + submission.status() + ")";
    });

    check("removeWeldData", () -> {
      require(weldDataEid[0] != null, "the submission carried no weld data");
      boolean removed = anvil.removeWeldData(weldDataEid[0]);
      require(removed, "the API did not remove it");
      WELD_DATA_EIDS.remove(weldDataEid[0]);
      return "removed " + weldDataEid[0];
    });
  }

  private static void rateLimiting(Anvil anvil, String apiKey, String baseUrl) {
    check("rate limiting", () -> {
      // The first response taught the client the account's limit. Send more requests than it
      // allows at once: the client must hold the extra ones back for a full interval, and the
      // API should never have to answer 429.
      require(anvil.hasSetLimiterFromResponse(),
          "the first response carried no X-RateLimit-Limit and X-RateLimit-Interval-Ms headers");
      int limit = anvil.limitTokens();
      long intervalMs = anvil.limitIntervalMs();
      int count = limit + 2;
      if (count > 50) {
        return skip("the limit is " + limit + " per " + intervalMs + "ms: too many for one burst");
      }

      List<Anvil.RateLimited> rateLimited = Collections.synchronizedList(new ArrayList<>());
      // A client of its own, sharing the limiter, so the listener sees only this burst
      Anvil watched = Anvil.builder()
          .apiKey(apiKey)
          .baseUrl(baseUrl)
          .onRateLimited(rateLimited::add)
          .build();

      long started = System.currentTimeMillis();
      ExecutorService pool = Executors.newFixedThreadPool(count);
      try {
        List<Future<?>> sent = new ArrayList<>();
        for (int i = 0; i < count; i++) {
          sent.add(pool.submit(() -> watched.requestGraphQL("{ currentUser { eid } }", null)));
        }
        for (Future<?> future : sent) {
          future.get();
        }
      } finally {
        pool.shutdownNow();
      }
      long elapsed = System.currentTimeMillis() - started;

      require(elapsed >= intervalMs,
          count + " requests went out in " + elapsed + "ms, faster than " + limit + " per "
              + intervalMs + "ms allows");
      require(rateLimited.isEmpty(),
          rateLimited.size() + " of " + count + " requests got a 429 and were retried. The client "
              + "paces requests so the API never has to answer 429; another process using this API "
              + "key at the same time can cause it.");
      return limit + " per " + intervalMs + "ms learned from the API; " + count + " requests took "
          + elapsed + "ms, no 429s";
    });
  }

  private static void bearerAuth(String baseUrl, String accessToken) {
    if (accessToken == null || accessToken.isEmpty()) {
      skipCheck("Bearer auth", "set ANVIL_ACCESS_TOKEN to an OAuth access token");
      return;
    }
    check("Bearer auth", () -> {
      Anvil withToken = Anvil.builder().accessToken(accessToken).baseUrl(baseUrl).build();
      User user = withToken.getCurrentUser();
      require(user != null && user.eid() != null, "no user came back");
      return user.eid();
    });
  }

  // ---------------------------------------------------------------------
  // Helpers

  private static EtchPacket createPacket(Anvil anvil, EtchFile file) {
    EtchPacket packet = anvil.createEtchPacket(new CreateEtchPacketArgs()
        .name("java-anvil test client")
        // A draft is not emailed to anyone, which is what a test run wants
        .isDraft(true)
        .isTest(true)
        .addFile(file)
        .addSigner(signer("email"))
        .data(fillData()));

    require(packet != null && packet.eid() != null, "no packet came back");
    ETCH_PACKET_EIDS.add(packet.eid());
    return packet;
  }

  private static EtchSigner signer(String signerType) {
    return new EtchSigner()
        .id("signer1")
        .name("Sally Jones")
        .email("sally@example.com")
        .signerType(signerType)
        .fields(Collections.emptyList());
  }

  // The API nests fill data by file id: { payloads: { <fileId>: { data: { <fieldId>: value } } } }
  private static Map<String, Object> fillData() {
    Map<String, Object> file = new LinkedHashMap<>();
    file.put("data", castData == null ? Collections.emptyMap() : castData);
    Map<String, Object> payloads = new LinkedHashMap<>();
    payloads.put(FILE_ID, file);
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("payloads", payloads);
    return data;
  }

  private static Path samplePdf(Anvil anvil) throws Exception {
    Path output = Files.createTempFile("java-anvil-sample", ".pdf");
    anvil.fillPdfToFile(castEid, new FillPdfRequest().data(castData), output);
    return output;
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> asMap(Object value) {
    return value instanceof Map ? (Map<String, Object>) value : null;
  }

  private static String asString(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  // A one page PDF, so the base64 check does not depend on another endpoint
  private static byte[] minimalPdf() {
    String pdf = "%PDF-1.1\n"
        + "1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj\n"
        + "2 0 obj<</Type/Pages/Kids[3 0 R]/Count 1>>endobj\n"
        + "3 0 obj<</Type/Page/Parent 2 0 R/MediaBox[0 0 612 792]>>endobj\n"
        + "trailer<</Root 1 0 R>>\n";
    return pdf.getBytes(StandardCharsets.UTF_8);
  }

  private static void cleanUp(Anvil anvil) {
    if (ETCH_PACKET_EIDS.isEmpty() && WELD_DATA_EIDS.isEmpty()) {
      return;
    }
    System.out.println();
    System.out.println("Cleaning up " + ETCH_PACKET_EIDS.size() + " packets and "
        + WELD_DATA_EIDS.size() + " submissions");

    for (String eid : new ArrayList<>(ETCH_PACKET_EIDS)) {
      try {
        anvil.requestGraphQL(
            "mutation RemoveEtchPacket($eid: String!) { removeEtchPacket(eid: $eid) }",
            Collections.singletonMap("eid", eid));
        ETCH_PACKET_EIDS.remove(eid);
      } catch (RuntimeException e) {
        System.out.println("  Could not remove packet " + eid + ": " + e.getMessage());
      }
    }
    for (String eid : new ArrayList<>(WELD_DATA_EIDS)) {
      try {
        anvil.removeWeldData(eid);
        WELD_DATA_EIDS.remove(eid);
      } catch (RuntimeException e) {
        System.out.println("  Could not remove submission " + eid + ": " + e.getMessage());
      }
    }
    if (!ETCH_PACKET_EIDS.isEmpty() || !WELD_DATA_EIDS.isEmpty()) {
      System.out.println("  Left behind: " + ETCH_PACKET_EIDS + " " + WELD_DATA_EIDS);
      failed++;
    }
  }

  // Escaped rather than typed: a literal NUL in the source makes the file binary to git,
  // grep and GitHub, and GitHub then refuses to render a diff for it.
  private static final String SKIPPED = "\0skipped\0";

  private static String skip(String why) {
    return SKIPPED + why;
  }

  private static void check(String name, Callable<String> body) {
    try {
      String detail = body.call();
      if (detail != null && detail.startsWith(SKIPPED)) {
        skipped++;
        System.out.println("SKIP  " + name + ": " + detail.substring(SKIPPED.length()));
        return;
      }
      passed++;
      System.out.println("PASS  " + name + (detail == null ? "" : ": " + detail));
    } catch (AnvilTimeoutException e) {
      // A slow check is not an unreachable environment, and AnvilTimeoutException extends
      // AnvilConnectionException, so it has to be caught before the abort below.
      failed++;
      System.out.println("FAIL  " + name + ": " + describe(e));
    } catch (AnvilConnectionException e) {
      // The environment is unreachable or too slow. Every later check would fail the
      // same way, each waiting out the full timeout, so stop here instead.
      failed++;
      System.out.println("FAIL  " + name + ": " + describe(e));
      System.out.println();
      System.out.println("Could not reach " + baseUrl + ". Staging needs the VPN; a local Anvil "
          + "needs `yarn dc:up`. Stopping rather than running the rest against an environment "
          + "that is not answering.");
      cleanUp(anvilUnderTest);
      System.exit(1);
    } catch (Exception e) {
      failed++;
      System.out.println("FAIL  " + name + ": " + describe(e));
    }
  }

  private static void skipCheck(String name, String why) {
    skipped++;
    System.out.println("SKIP  " + name + ": " + why);
  }

  private static String describe(Exception e) {
    String message = e.getMessage();
    return (message == null || message.isEmpty() ? e.getClass().getSimpleName() : message)
        + (e.getCause() == null ? "" : " (" + e.getCause().getMessage() + ")");
  }

  private static void require(boolean condition, String message) {
    if (!condition) {
      throw new IllegalStateException(message);
    }
  }

  private static boolean isPdf(byte[] bytes) {
    return bytes.length > 4 && new String(Arrays.copyOf(bytes, 5), StandardCharsets.US_ASCII).startsWith("%PDF");
  }

  private static byte[] readAll(java.io.InputStream stream) throws Exception {
    try (java.io.InputStream in = stream) {
      java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      int count;
      while ((count = in.read(buffer)) > 0) {
        out.write(buffer, 0, count);
      }
      return out.toByteArray();
    }
  }

  private static String env(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isEmpty() ? fallback : value;
  }
}
