package com.useanvil.anvil;

import com.useanvil.anvil.errors.AnvilConnectionException;
import com.useanvil.anvil.errors.AnvilException;
import com.useanvil.anvil.errors.AnvilRateLimitException;
import com.useanvil.anvil.errors.AnvilRequestException;
import com.useanvil.anvil.errors.AnvilTimeoutException;
import com.useanvil.anvil.errors.ResponseError;
import com.useanvil.anvil.graphql.Mutations;
import com.useanvil.anvil.graphql.Queries;
import com.useanvil.anvil.types.EtchPacket;
import com.useanvil.anvil.types.Submission;
import com.useanvil.anvil.types.User;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A client for the Anvil API: fill PDFs, generate PDFs from HTML or Markdown, send documents for
 * signature, and run any query or mutation the API takes.
 *
 * <pre>{@code
 * Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();
 *
 * byte[] pdf = anvil.fillPdf("abc123", new FillPdfRequest()
 *     .title("Order 1234")
 *     .data(Map.of("name", "Sally Jones")));
 * }</pre>
 *
 * <p>One client holds one environment and one set of credentials. It is safe to use from several
 * threads, and every client in the process with the same base URL and credentials shares a rate
 * limiter, since the API's limit is per account.
 *
 * <p>The API's errors are thrown, not returned: see
 * {@link com.useanvil.anvil.errors.AnvilRequestException}. Requests that fail with a 500, 502, 503
 * or 504, or that could not connect, are retried with backoff; a request that timed out is not,
 * because the API may already have acted on it.
 */
public final class Anvil implements AutoCloseable {

  /** Anvil's production environment, which a client uses unless told otherwise. */
  public static final String DEFAULT_BASE_URL = "https://app.useanvil.com";

  /** The version number that means the newest version of a PDF template, published or not. */
  public static final int VERSION_LATEST = -1;

  /**
   * The version number that means the newest published version of a PDF template, which is what
   * the API fills when no version is asked for.
   */
  public static final int VERSION_LATEST_PUBLISHED = -2;

  /** How long a request waits for its response before giving up. */
  public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(300);

  /** How many times a request that failed with a 5xx or could not connect is sent again. */
  public static final int DEFAULT_MAX_RETRIES = 5;

  /** The statuses that are retried. A timeout is not among them, deliberately. */
  public static final List<Integer> RETRY_STATUSES =
      Collections.unmodifiableList(Arrays.asList(500, 502, 503, 504));

  /** The backoff before the first retry, doubled for each one after: 100ms, 200ms, 400ms, … */
  public static final long RETRY_BACKOFF_MS = 100;

  /** The environment variable an API key is read from when the builder is given none. */
  public static final String API_KEY_ENV = "ANVIL_API_KEY";

  // Package-private so a test can assert against it rather than against a literal
  static final int ERROR_BODY_LIMIT = 2000;

  private final String baseUrl;
  private final URI base;
  private final String authHeader;
  private final String userAgent;
  private final Duration timeout;
  private final int maxRetries;
  private final int maxRateLimitRetries;
  private final RateLimiter rateLimiter;
  private final HttpClient httpClient;
  private final boolean ownsClient;
  private final List<Consumer<RateLimited>> rateLimitedListeners;

  private Anvil(Builder builder) {
    String apiKey = builder.apiKey;
    if (isBlank(apiKey) && isBlank(builder.accessToken)) {
      // The same fallback every other Anvil client has
      apiKey = System.getenv(API_KEY_ENV);
    }
    if (isBlank(apiKey) && isBlank(builder.accessToken)) {
      throw new IllegalArgumentException(
          "apiKey or accessToken is required. Pass one to the builder, or set " + API_KEY_ENV + ".");
    }

    this.baseUrl = normalizeBaseUrl(builder.baseUrl);
    this.base = URI.create(this.baseUrl);
    this.authHeader = Auth.header(apiKey, builder.accessToken);
    this.userAgent = builder.userAgent != null ? builder.userAgent : "java-anvil/" + Version.VERSION;
    this.timeout = builder.timeout;
    this.maxRetries = Math.max(builder.maxRetries, 0);
    this.maxRateLimitRetries = builder.maxRateLimitRetries;
    this.rateLimiter = builder.rateLimiter != null
        ? builder.rateLimiter
        : builder.shareRateLimiter
            ? RateLimiter.shared(baseUrl, authHeader, builder.requestLimit, builder.requestLimitMs)
            : new RateLimiter(builder.requestLimit, builder.requestLimitMs);

    this.rateLimitedListeners = Collections.unmodifiableList(new ArrayList<>(builder.rateLimitedListeners));

    if (builder.httpClient != null) {
      this.httpClient = builder.httpClient;
      this.ownsClient = false;
    } else {
      HttpClient.Builder clientBuilder = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL);
      if (timeout != null) {
        clientBuilder.connectTimeout(timeout);
      }
      this.httpClient = clientBuilder.build();
      this.ownsClient = true;
    }
  }

  /**
   * A builder for a client.
   *
   * @return the builder
   */
  public static Builder builder() {
    return new Builder();
  }

  /**
   * A client for production, with an API key.
   *
   * @param apiKey an Anvil API key
   * @return the client
   */
  public static Anvil withApiKey(String apiKey) {
    return builder().apiKey(apiKey).build();
  }

  // ---------------------------------------------------------------------
  // Uploads

  /**
   * A file to upload in a GraphQL operation, read from disk when the request is sent.
   *
   * <p>Put the result anywhere in an operation's variables, as a {@code file}, and the client
   * sends the operation as a multipart request. The content type is guessed from the file's name.
   *
   * @param path the file
   * @return the file, ready to put in an operation
   */
  public static UploadWithOptions prepareGraphQLFile(Path path) {
    return prepareGraphQLFile(path, null, null);
  }

  /**
   * A file to upload in a GraphQL operation, under a name and content type of your choosing.
   *
   * @param path the file
   * @param filename the name the API records, or null to use the file's own
   * @param mimetype the content type, or null to guess it from the name
   * @return the file, ready to put in an operation
   */
  public static UploadWithOptions prepareGraphQLFile(Path path, String filename, String mimetype) {
    if (path == null) {
      throw new IllegalArgumentException("path is required");
    }
    String name = filename != null ? filename : path.getFileName().toString();
    return new UploadWithOptions(UploadWithOptions.fromPath(path), name, mimetype != null ? mimetype : guessType(name));
  }

  /**
   * A file to upload in a GraphQL operation, from bytes already in memory.
   *
   * @param bytes the file's contents
   * @param filename the name the API records, which is required: there is nothing to take one from
   * @param mimetype the content type, or null to guess it from the name
   * @return the file, ready to put in an operation
   */
  public static UploadWithOptions prepareGraphQLFile(byte[] bytes, String filename, String mimetype) {
    if (bytes == null) {
      throw new IllegalArgumentException("bytes is required");
    }
    if (isBlank(filename)) {
      throw new IllegalArgumentException(
          "filename is required when uploading bytes: there is no name to take from them.");
    }
    return new UploadWithOptions(
        UploadWithOptions.fromBytes(bytes), filename, mimetype != null ? mimetype : guessType(filename));
  }

  /**
   * A file to upload in a GraphQL operation, from a stream.
   *
   * <p>A stream can only be read once, so a request carrying one is not retried: it refuses to be
   * sent again rather than send an empty file. Pass a {@link Path} or a byte array for a file that
   * should survive a retry.
   *
   * @param stream the file's contents
   * @param filename the name the API records, which is required
   * @param mimetype the content type, or null to guess it from the name
   * @return the file, ready to put in an operation
   */
  public static UploadWithOptions prepareGraphQLFile(InputStream stream, String filename, String mimetype) {
    if (stream == null) {
      throw new IllegalArgumentException("stream is required");
    }
    if (isBlank(filename)) {
      throw new IllegalArgumentException(
          "filename is required when uploading a stream: there is no name to take from it.");
    }
    return new UploadWithOptions(
        UploadWithOptions.fromStream(stream), filename, mimetype != null ? mimetype : guessType(filename));
  }

  // ---------------------------------------------------------------------
  // REST

  /**
   * Fills a PDF template with data and returns the filled PDF.
   *
   * @param pdfTemplateId the template's eid, from its URL in the dashboard
   * @param payload a {@link com.useanvil.anvil.payloads.FillPdfRequest}, or any map the API accepts
   * @return the PDF
   */
  public byte[] fillPdf(String pdfTemplateId, Object payload) {
    return fillPdf(pdfTemplateId, payload, null);
  }

  /**
   * Fills a PDF template with data and returns the filled PDF.
   *
   * @param pdfTemplateId the template's eid
   * @param payload the fill payload
   * @param options which version to fill, and anything else about this request
   * @return the PDF
   */
  public byte[] fillPdf(String pdfTemplateId, Object payload, RequestOptions options) {
    try (RestResponse response = fillPdfResponse(pdfTemplateId, payload, options)) {
      return response.bytes();
    }
  }

  /**
   * Fills a PDF template and hands back the response, so the PDF can be streamed rather than held
   * in memory.
   *
   * @param pdfTemplateId the template's eid
   * @param payload the fill payload
   * @param options which version to fill, and anything else about this request
   * @return the response, which you close
   */
  public RestResponse fillPdfResponse(String pdfTemplateId, Object payload, RequestOptions options) {
    requireId(pdfTemplateId, "pdfTemplateId");
    Integer version = options == null ? null : options.versionNumberOrNull();
    String path = "/api/v1/fill/" + encodeSegment(pdfTemplateId) + ".pdf"
        + (version == null ? "" : "?versionNumber=" + version);
    return requestRest("POST", path, payload, options);
  }

  /**
   * Fills a PDF template and writes the result to a file.
   *
   * @param pdfTemplateId the template's eid
   * @param payload the fill payload
   * @param destination where to write the PDF
   * @return the file written
   */
  public Path fillPdfToFile(String pdfTemplateId, Object payload, Path destination) {
    return fillPdfToFile(pdfTemplateId, payload, destination, null);
  }

  /**
   * Fills a PDF template and writes the result to a file.
   *
   * @param pdfTemplateId the template's eid
   * @param payload the fill payload
   * @param destination where to write the PDF
   * @param options which version to fill, and anything else about this request
   * @return the file written
   */
  public Path fillPdfToFile(String pdfTemplateId, Object payload, Path destination, RequestOptions options) {
    try (RestResponse response = fillPdfResponse(pdfTemplateId, payload, options)) {
      return writeTo(response, destination);
    }
  }

  /**
   * Generates a PDF from HTML or Markdown.
   *
   * @param payload a {@link com.useanvil.anvil.payloads.GenerateHtmlPdfRequest}, a
   *     {@link com.useanvil.anvil.payloads.GenerateMarkdownPdfRequest}, or any map the API accepts
   * @return the PDF
   */
  public byte[] generatePdf(Object payload) {
    return generatePdf(payload, null);
  }

  /**
   * Generates a PDF from HTML or Markdown.
   *
   * @param payload the generate payload
   * @param options anything to change about this request
   * @return the PDF
   */
  public byte[] generatePdf(Object payload, RequestOptions options) {
    try (RestResponse response = generatePdfResponse(payload, options)) {
      return response.bytes();
    }
  }

  /**
   * Generates a PDF and hands back the response, so it can be streamed rather than held in memory.
   *
   * @param payload the generate payload
   * @param options anything to change about this request
   * @return the response, which you close
   */
  public RestResponse generatePdfResponse(Object payload, RequestOptions options) {
    return requestRest("POST", "/api/v1/generate-pdf", payload, options);
  }

  /**
   * Generates a PDF and writes it to a file.
   *
   * @param payload the generate payload
   * @param destination where to write the PDF
   * @return the file written
   */
  public Path generatePdfToFile(Object payload, Path destination) {
    return generatePdfToFile(payload, destination, null);
  }

  /**
   * Generates a PDF and writes it to a file.
   *
   * @param payload the generate payload
   * @param destination where to write the PDF
   * @param options anything to change about this request
   * @return the file written
   */
  public Path generatePdfToFile(Object payload, Path destination, RequestOptions options) {
    try (RestResponse response = generatePdfResponse(payload, options)) {
      return writeTo(response, destination);
    }
  }

  /**
   * Downloads a document group's files as a zip.
   *
   * @param documentGroupEid the document group's eid, which a completed Etch packet carries
   * @return the zip
   */
  public byte[] downloadDocuments(String documentGroupEid) {
    return downloadDocuments(documentGroupEid, null);
  }

  /**
   * Downloads a document group's files as a zip.
   *
   * @param documentGroupEid the document group's eid
   * @param options anything to change about this request
   * @return the zip
   */
  public byte[] downloadDocuments(String documentGroupEid, RequestOptions options) {
    try (RestResponse response = downloadDocumentsResponse(documentGroupEid, options)) {
      return response.bytes();
    }
  }

  /**
   * Downloads a document group and hands back the response, so the zip can be streamed straight to
   * disk rather than held in memory.
   *
   * @param documentGroupEid the document group's eid
   * @param options anything to change about this request
   * @return the response, which you close
   */
  public RestResponse downloadDocumentsResponse(String documentGroupEid, RequestOptions options) {
    requireId(documentGroupEid, "documentGroupEid");
    return requestRest("GET", "/api/document-group/" + encodeSegment(documentGroupEid) + ".zip", null, options);
  }

  /**
   * Downloads a document group's files and writes the zip to a file.
   *
   * @param documentGroupEid the document group's eid
   * @param destination where to write the zip
   * @return the file written
   */
  public Path downloadDocumentsToFile(String documentGroupEid, Path destination) {
    try (RestResponse response = downloadDocumentsResponse(documentGroupEid, null)) {
      return writeTo(response, destination);
    }
  }

  /**
   * Sends any request to the REST API, for an endpoint this client does not wrap.
   *
   * @param method the HTTP method
   * @param path a path like {@code /api/v1/fill/abc123.pdf}, or a full URL on this client's base
   *     URL
   * @return the response, which you close
   */
  public RestResponse requestRest(String method, String path) {
    return requestRest(method, path, null, null);
  }

  /**
   * Sends any request to the REST API, for an endpoint this client does not wrap.
   *
   * <p>A payload is sent as JSON. An empty payload is still sent, as {@code {}}, with the JSON
   * content type: a request with no body at all gets refused for the content type rather than for
   * the field that is actually missing, which is a worse error to read.
   *
   * @param method the HTTP method
   * @param path a path, or a full URL on this client's base URL
   * @param payload a payload, a map, or null for no body
   * @param options anything to change about this request
   * @return the response, which you close
   */
  public RestResponse requestRest(String method, String path, Object payload, RequestOptions options) {
    // A payload given as a JSON string is sent as it stands rather than encoded again as a
    // string literal, which is what someone pasting a body from the API docs means.
    String json = payload == null ? null
        : payload instanceof CharSequence ? payload.toString() : Json.write(payload);
    Supplier<HttpRequest.BodyPublisher> body = json == null
        ? () -> HttpRequest.BodyPublishers.noBody()
        : () -> HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8);
    String contentType = json == null ? null : "application/json";
    return send(method, path, body, contentType, options);
  }

  // ---------------------------------------------------------------------
  // GraphQL

  /**
   * Creates an Etch signature packet.
   *
   * @param variables a {@link com.useanvil.anvil.payloads.CreateEtchPacketArgs}, or any map the
   *     mutation accepts. Files go in as {@link #prepareGraphQLFile}, {@link Base64Upload} or
   *     {@link UrlUpload}.
   * @return the packet
   */
  public EtchPacket createEtchPacket(Object variables) {
    return createEtchPacket(variables, null, null);
  }

  /**
   * Creates an Etch signature packet.
   *
   * @param variables the mutation's arguments
   * @param responseQuery the fields to select, or null for
   *     {@link Mutations#CREATE_ETCH_PACKET_RESPONSE_QUERY}
   * @param mutation your own mutation, or null for the client's
   * @return the packet
   */
  public EtchPacket createEtchPacket(Object variables, String responseQuery, String mutation) {
    String query = mutation != null ? mutation : Mutations.createEtchPacket(responseQuery);
    return requestGraphQL(query, variables).fieldAs("createEtchPacket", EtchPacket::new);
  }

  /**
   * Fetches an Etch packet.
   *
   * @param eid the packet's eid
   * @return the packet
   */
  public EtchPacket getEtchPacket(String eid) {
    return getEtchPacket(eid, null);
  }

  /**
   * Fetches an Etch packet.
   *
   * @param eid the packet's eid
   * @param responseQuery the fields to select, or null for
   *     {@link Queries#ETCH_PACKET_RESPONSE_QUERY}
   * @return the packet
   */
  public EtchPacket getEtchPacket(String eid, String responseQuery) {
    requireId(eid, "eid");
    return requestGraphQL(Queries.etchPacket(responseQuery), singletonVariables("eid", eid))
        .fieldAs("etchPacket", EtchPacket::new);
  }

  /**
   * Generates a signing URL for an embedded signer.
   *
   * @param signerEid the signer's eid, from the packet's document group
   * @param clientUserId your own id for the person signing
   * @return the URL to send them to
   */
  public String generateEtchSignUrl(String signerEid, String clientUserId) {
    requireId(signerEid, "signerEid");
    requireId(clientUserId, "clientUserId");
    Map<String, Object> variables = new LinkedHashMap<>();
    variables.put("signerEid", signerEid);
    variables.put("clientUserId", clientUserId);
    Object url = requestGraphQL(Mutations.generateEtchSignUrl(), variables).field("generateEtchSignURL");
    return url == null ? null : String.valueOf(url);
  }

  /**
   * Submits data to a Workflow's webform.
   *
   * @param variables a {@link com.useanvil.anvil.payloads.ForgeSubmitArgs}, or any map the mutation
   *     accepts
   * @return the submission
   */
  public Submission forgeSubmit(Object variables) {
    return forgeSubmit(variables, null, null);
  }

  /**
   * Submits data to a Workflow's webform.
   *
   * @param variables the mutation's arguments
   * @param responseQuery the fields to select, or null for
   *     {@link Mutations#FORGE_SUBMIT_RESPONSE_QUERY}
   * @param mutation your own mutation, or null for the client's
   * @return the submission
   */
  public Submission forgeSubmit(Object variables, String responseQuery, String mutation) {
    String query = mutation != null ? mutation : Mutations.forgeSubmit(responseQuery);
    return requestGraphQL(query, variables).fieldAs("forgeSubmit", Submission::new);
  }

  /**
   * Deletes a Workflow submission and everything generated from it.
   *
   * @param eid the weld data's eid
   * @return whether the API removed it
   */
  public boolean removeWeldData(String eid) {
    return removeWeldData(eid, null);
  }

  /**
   * Deletes a Workflow submission and everything generated from it.
   *
   * @param eid the weld data's eid
   * @param mutation your own mutation, or null for the client's
   * @return whether the API removed it
   */
  public boolean removeWeldData(String eid, String mutation) {
    requireId(eid, "eid");
    String query = mutation != null ? mutation : Mutations.removeWeldData();
    Object removed = requestGraphQL(query, singletonVariables("eid", eid)).field("removeWeldData");
    return Boolean.TRUE.equals(removed) || "true".equals(String.valueOf(removed));
  }

  /**
   * The user the API key or access token belongs to, and their organizations.
   *
   * @return the user
   */
  public User getCurrentUser() {
    return getCurrentUser(null);
  }

  /**
   * The user the API key or access token belongs to.
   *
   * @param responseQuery the fields to select, or null for
   *     {@link Queries#CURRENT_USER_RESPONSE_QUERY}
   * @return the user
   */
  public User getCurrentUser(String responseQuery) {
    return requestGraphQL(Queries.currentUser(responseQuery), null).fieldAs("currentUser", User::new);
  }

  /**
   * Sends any query or mutation to the GraphQL API.
   *
   * @param query the operation
   * @param variables its variables: a payload, a map, or null. Files anywhere in here are sent as
   *     a multipart request.
   * @return the response
   */
  public GraphQLResponse requestGraphQL(String query, Object variables) {
    return requestGraphQL(query, variables, null);
  }

  /**
   * Sends any query or mutation to the GraphQL API.
   *
   * @param query the operation
   * @param variables its variables, or null
   * @param options anything to change about this request
   * @return the response
   */
  public GraphQLResponse requestGraphQL(String query, Object variables, RequestOptions options) {
    if (isBlank(query)) {
      throw new IllegalArgumentException("query is required");
    }

    Map<String, Object> operation = new LinkedHashMap<>();
    operation.put("query", query);
    // Always sent, even when empty: the API reads `variables` off the body, and leaving it out
    // makes a missing variable look like a malformed request
    operation.put("variables", variables == null ? new LinkedHashMap<String, Object>() : variables);

    Multipart.Extracted extracted = Multipart.extract(operation);
    String operationsJson = Json.write(extracted.operation);

    RestResponse response;
    if (extracted.hasFiles()) {
      Multipart.Body body = Multipart.body(operationsJson, extracted);
      response = send("POST", "/graphql", () -> body.publisher, body.contentType(), options);
    } else {
      response = send(
          "POST",
          "/graphql",
          () -> HttpRequest.BodyPublishers.ofString(operationsJson, StandardCharsets.UTF_8),
          "application/json",
          options);
    }

    try (RestResponse open = response) {
      return new GraphQLResponse(open.statusCode(), open.headers(), Json.parseObject(open.text()));
    }
  }

  // ---------------------------------------------------------------------
  // The client's own state

  /**
   * The environment this client talks to.
   *
   * @return the base URL, with no trailing slash
   */
  public String baseUrl() {
    return baseUrl;
  }

  /**
   * What this client calls itself in the {@code User-Agent} header.
   *
   * @return the user agent
   */
  public String userAgent() {
    return userAgent;
  }

  /**
   * The rate limiter this client waits on, shared with every other client in the process on the
   * same environment and credentials unless it was told not to share.
   *
   * @return the limiter
   */
  public RateLimiter rateLimiter() {
    return rateLimiter;
  }

  /**
   * Requests this client will allow per {@link #limitIntervalMs()}, which the API tells it on the
   * first response.
   *
   * @return the limit
   */
  public int limitTokens() {
    return rateLimiter.limit();
  }

  /**
   * The interval the rate limit is counted over.
   *
   * @return the interval in milliseconds
   */
  public long limitIntervalMs() {
    return rateLimiter.intervalMs();
  }

  /**
   * Whether the API has told this client its real rate limit yet.
   *
   * @return true once a response carried the limit headers
   */
  public boolean hasSetLimiterFromResponse() {
    return rateLimiter.hasSetFromResponse();
  }

  /** Releases the HTTP client's connections, if this client made it. */
  @Override
  public void close() {
    if (ownsClient) {
      // Java 11's HttpClient has no close(); its connection pool is released when it is collected,
      // and its selector thread is a daemon. Nothing to do, and the method exists so a
      // try-with-resources reads the same here as it does in dotnet-anvil.
      return;
    }
  }

  /**
   * The environment and user agent, with no credentials in it, so a client can go in a log line.
   *
   * @return the description
   */
  @Override
  public String toString() {
    return "Anvil{baseUrl=" + baseUrl + ", userAgent=" + userAgent + "}";
  }

  // ---------------------------------------------------------------------
  // Sending

  private RestResponse send(
      String method,
      String path,
      Supplier<HttpRequest.BodyPublisher> body,
      String contentType,
      RequestOptions options) {
    URI uri = resolve(path);
    Duration requestTimeout = options != null && options.timeoutOrNull() != null ? options.timeoutOrNull() : timeout;

    int attempt = 0;
    int rateLimitRetries = 0;
    while (true) {
      HttpResponse<InputStream> response = sendOnce(method, uri, body, contentType, requestTimeout, options);

      if (!rateLimiter.hasSetFromResponse()) {
        rateLimiter.updateFromHeaders(Headers.of(response.headers().map()));
      }

      int status = response.statusCode();
      Headers headers = Headers.of(response.headers().map());

      if (status == 429) {
        if (maxRateLimitRetries >= 0 && rateLimitRetries >= maxRateLimitRetries) {
          throw rateLimited(status, headers, response);
        }
        rateLimitRetries++;
        long wait = RateLimiter.retryDelayMs(headers.first(RateLimiter.RETRY_AFTER_HEADER));
        discard(response);
        notifyRateLimited(new RateLimited(method, uri.toString(), wait, rateLimitRetries));
        sleep(wait);
        continue;
      }

      if (RETRY_STATUSES.contains(status) && attempt < maxRetries) {
        long delay = backoffMs(attempt++, headers.first(RateLimiter.RETRY_AFTER_HEADER));
        discard(response);
        sleep(delay);
        continue;
      }

      return processed(status, headers, response.body());
    }
  }

  private HttpResponse<InputStream> sendOnce(
      String method,
      URI uri,
      Supplier<HttpRequest.BodyPublisher> body,
      String contentType,
      Duration requestTimeout,
      RequestOptions options) {
    int attempt = 0;
    while (true) {
      HttpRequest.Builder request = HttpRequest.newBuilder(uri)
          .header("User-Agent", userAgent)
          .header("Authorization", authHeader)
          .method(method.toUpperCase(java.util.Locale.ROOT), body.get());
      if (contentType != null) {
        request.setHeader("Content-Type", contentType);
      }
      if (options != null) {
        for (Map.Entry<String, String> header : options.headerMap().entrySet()) {
          // setHeader, not header: header appends, so naming one the client already set
          // would send both and leave the server to pick. Authorization is the one that
          // matters, since the client always sets it.
          request.setHeader(header.getKey(), header.getValue());
        }
      }
      if (requestTimeout != null) {
        request.timeout(requestTimeout);
      }

      try {
        rateLimiter.acquire();
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new AnvilException("Interrupted while waiting for the rate limit", e);
      }

      try {
        HttpResponse<InputStream> response =
            httpClient.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
        // The request counted from when it was sent; it counts for another interval from now
        rateLimiter.finish();
        return response;
      } catch (java.net.http.HttpConnectTimeoutException e) {
        // The connection never established, so the API cannot have acted on it. That makes
        // this a connection failure and retryable, unlike a request that was sent and then
        // timed out waiting for its response.
        failed();
        if (attempt >= maxRetries) {
          throw new AnvilConnectionException(
              method + " " + uri + " could not connect within " + requestTimeout.toMillis() + "ms", e);
        }
        sleep(backoffMs(attempt++, null));
      } catch (HttpTimeoutException e) {
        failed();
        // Never retried: the API may already have filled the PDF or sent the packet
        throw new AnvilTimeoutException(
            method + " " + uri + " timed out after " + requestTimeout.toMillis() + "ms. The request "
                + "may still have been acted on, so it is not retried.",
            e);
      } catch (IOException e) {
        failed();
        if (attempt >= maxRetries) {
          throw new AnvilConnectionException(method + " " + uri + " failed: " + e.getMessage(), e);
        }
        sleep(backoffMs(attempt++, null));
      } catch (InterruptedException e) {
        failed();
        Thread.currentThread().interrupt();
        throw new AnvilException("Interrupted while sending " + method + " " + uri, e);
      }
    }
  }

  private void notifyRateLimited(RateLimited event) {
    for (Consumer<RateLimited> listener : rateLimitedListeners) {
      try {
        listener.accept(event);
      } catch (RuntimeException e) {
        // A listener's own failure is not the request's problem
      }
    }
  }

  // A request that got no response still counted against the limit, and there is nothing to learn
  // the limits from, so the next request waiting for the first response goes ahead instead.
  private void failed() {
    rateLimiter.finish();
    rateLimiter.releaseSetupGate();
  }

  // An error is any status outside 2xx, a GraphQL response carrying `errors`, or a body that
  // claimed to be JSON and was not. A 2xx body carrying only `message` or `name` is not an error:
  // the API sends those as results. node-anvil counts them as errors; that divergence is
  // documented, and this client follows python-anvil and dotnet-anvil.
  private RestResponse processed(int status, Headers headers, InputStream body) {
    RestResponse response = new RestResponse(status, headers, body);
    String contentType = headers.first("content-type");
    boolean isJson = contentType != null && contentType.toLowerCase(java.util.Locale.ROOT).contains("application/json");

    if (!isJson) {
      if (status >= 300) {
        String text = snippet(response);
        throw new AnvilRequestException(
            Collections.singletonList(new ResponseError(statusText(status), statusText(status))),
            status,
            headers.asMap(),
            null,
            text);
      }
      return response;
    }

    Map<String, Object> json;
    try {
      json = Json.parseObject(response.text());
    } catch (Json.JsonException e) {
      response.close();
      throw new AnvilRequestException(
          Collections.singletonList(
              new ResponseError(e.getClass().getSimpleName(), e.getMessage())),
          status,
          headers.asMap(),
          null,
          null);
    }

    Object errors = json.get("errors");
    boolean hasGraphQlErrors = errors instanceof List && !((List<?>) errors).isEmpty();
    if (hasGraphQlErrors || status >= 300) {
      response.close();
      throw new AnvilRequestException(
          normalizeErrors(json, status),
          status,
          headers.asMap(),
          json.get("data"),
          null);
    }
    return response;
  }

  @SuppressWarnings("unchecked")
  private static List<ResponseError> normalizeErrors(Map<String, Object> json, int status) {
    List<ResponseError> normalized = new ArrayList<>();
    Object errors = json.get("errors");
    if (errors instanceof List) {
      for (Object error : (List<Object>) errors) {
        if (error instanceof Map) {
          normalized.add(new ResponseError((Map<String, Object>) error));
        } else {
          normalized.add(new ResponseError(null, String.valueOf(error)));
        }
      }
    }
    if (normalized.isEmpty() && (json.get("message") != null || json.get("name") != null)) {
      // Some REST endpoints answer with the error itself rather than an `errors` array
      normalized.add(new ResponseError(json));
    }
    if (normalized.isEmpty()) {
      normalized.add(new ResponseError(statusText(status), statusText(status)));
    }
    return normalized;
  }

  private AnvilRateLimitException rateLimited(int status, Headers headers, HttpResponse<InputStream> response) {
    RestResponse wrapped = new RestResponse(status, headers, response.body());
    String text = snippet(wrapped);
    return new AnvilRateLimitException(
        Collections.singletonList(
                new ResponseError("RateLimited", "The API rate limited this request")),
        status,
        headers.asMap(),
        null,
        text);
  }

  static String snippet(RestResponse response) {
    // Read only as far as the snippet goes. Reading the whole body first and then cutting it
    // down would hold all of it in memory to show 2000 characters of it, and the bodies this
    // runs on are the ones the client did not ask for: a 5xx from a proxy, or an error page.
    try (InputStream body = response.stream()) {
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      byte[] buffer = new byte[8192];
      int count;
      // Four bytes per character is UTF-8's worst case, so this always has enough bytes to
      // decode ERROR_BODY_LIMIT characters, and never reads more than it could possibly need
      while (out.size() <= ERROR_BODY_LIMIT * 4 && (count = body.read(buffer)) > 0) {
        out.write(buffer, 0, count);
      }
      String text = new String(out.toByteArray(), StandardCharsets.UTF_8);
      return text.length() > ERROR_BODY_LIMIT ? text.substring(0, ERROR_BODY_LIMIT) : text;
    } catch (IOException | RuntimeException e) {
      return null;
    } finally {
      response.close();
    }
  }

  private static void discard(HttpResponse<InputStream> response) {
    // Until it has been read, the body holds on to its pooled connection
    try (InputStream body = response.body()) {
      byte[] buffer = new byte[8192];
      while (body.read(buffer) > 0) {
        continue;
      }
    } catch (IOException e) {
      // A body that cannot be read is not holding a connection either
    }
  }

  private static long backoffMs(int attempt, String retryAfter) {
    Long fromHeader = RateLimiter.parseRetryAfterMs(retryAfter);
    return fromHeader != null ? fromHeader : RETRY_BACKOFF_MS * (1L << attempt);
  }

  private static void sleep(long ms) {
    try {
      Thread.sleep(ms);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AnvilException("Interrupted while waiting to retry", e);
    }
  }

  private Path writeTo(RestResponse response, Path destination) {
    if (destination == null) {
      throw new IllegalArgumentException("destination is required");
    }
    try {
      Path parent = destination.getParent();
      if (parent != null) {
        Files.createDirectories(parent);
      }
      try (InputStream in = response.stream()) {
        Files.copy(in, destination, StandardCopyOption.REPLACE_EXISTING);
      }
      return destination;
    } catch (IOException e) {
      throw new AnvilException("Could not write to " + destination + ": " + e.getMessage(), e);
    }
  }

  private URI resolve(String path) {
    String url = path.startsWith("http://") || path.startsWith("https://")
        ? path
        : baseUrl + (path.startsWith("/") ? path : "/" + path);
    URI uri;
    try {
      uri = new URI(url);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException(path + " is not a valid path or URL", e);
    }

    // A full URL somewhere else would be sent this client's credentials, so compare the
    // parsed scheme, host and port rather than the text. Comparing strings lets a
    // lookalike through: `https://app.useanvil.com.evil.test/x` starts with the base URL,
    // and so does `http://app.useanvil.com@evil.test/x`, where everything before the @ is
    // userinfo and the real host is evil.test.
    if (uri.getUserInfo() != null) {
      throw new IllegalArgumentException(
          path + " carries userinfo before the @, so the host is " + uri.getHost()
              + ", not what it appears to be. Pass a path like /api/v1/... instead.");
    }
    if (!sameOrigin(uri, base)) {
      throw new IllegalArgumentException(
          path + " is not on this client's base URL, " + baseUrl + ". Pass a path like /api/v1/..., or build a "
              + "client with that base URL.");
    }
    return uri;
  }

  // Scheme and host compared without case, as both are case insensitive; the port with its
  // scheme's default filled in, so https://host and https://host:443 are one origin.
  private static boolean sameOrigin(URI candidate, URI base) {
    if (candidate.getHost() == null || base.getHost() == null) {
      return false;
    }
    return candidate.getScheme().equalsIgnoreCase(base.getScheme())
        && candidate.getHost().equalsIgnoreCase(base.getHost())
        && portOf(candidate) == portOf(base);
  }

  private static int portOf(URI uri) {
    if (uri.getPort() != -1) {
      return uri.getPort();
    }
    return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
  }

  private static Map<String, Object> singletonVariables(String name, Object value) {
    Map<String, Object> variables = new LinkedHashMap<>();
    variables.put(name, value);
    return variables;
  }

  // An eid is alphanumeric, so this is defensive: a caller who passes something with a slash or
  // a space in it gets a request to the path they meant, not a different endpoint.
  private static String encodeSegment(String value) {
    StringBuilder encoded = new StringBuilder(value.length());
    for (byte b : value.getBytes(StandardCharsets.UTF_8)) {
      char c = (char) (b & 0xff);
      boolean unreserved = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
          || c == '-' || c == '.' || c == '_' || c == '~';
      if (unreserved) {
        encoded.append(c);
      } else {
        encoded.append('%').append(String.format("%02X", b & 0xff));
      }
    }
    return encoded.toString();
  }

  private static void requireId(String value, String name) {
    if (isBlank(value)) {
      throw new IllegalArgumentException(name + " is required");
    }
  }

  private static boolean isBlank(String value) {
    return value == null || value.trim().isEmpty();
  }

  private static String guessType(String filename) {
    String lower = filename.toLowerCase(java.util.Locale.ROOT);
    if (lower.endsWith(".pdf")) {
      return "application/pdf";
    }
    if (lower.endsWith(".png")) {
      return "image/png";
    }
    if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
      return "image/jpeg";
    }
    if (lower.endsWith(".gif")) {
      return "image/gif";
    }
    if (lower.endsWith(".html") || lower.endsWith(".htm")) {
      return "text/html";
    }
    if (lower.endsWith(".md")) {
      return "text/markdown";
    }
    if (lower.endsWith(".txt")) {
      return "text/plain";
    }
    if (lower.endsWith(".json")) {
      return "application/json";
    }
    return "application/octet-stream";
  }

  // HTTP/2 dropped the reason phrase, so the client names the status itself
  private static String statusText(int status) {
    switch (status) {
      case 400:
        return "Bad Request";
      case 401:
        return "Unauthorized";
      case 403:
        return "Forbidden";
      case 404:
        return "Not Found";
      case 409:
        return "Conflict";
      case 413:
        return "Payload Too Large";
      case 422:
        return "Unprocessable Entity";
      case 429:
        return "Too Many Requests";
      case 500:
        return "Internal Server Error";
      case 502:
        return "Bad Gateway";
      case 503:
        return "Service Unavailable";
      case 504:
        return "Gateway Timeout";
      default:
        return "HTTP " + status;
    }
  }

  private static String normalizeBaseUrl(String baseUrl) {
    if (isBlank(baseUrl)) {
      throw new IllegalArgumentException("baseUrl must be a URL like " + DEFAULT_BASE_URL);
    }
    String trimmed = baseUrl.trim();
    while (trimmed.endsWith("/")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1);
    }
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
      throw new IllegalArgumentException(
          "baseUrl must be a URL like " + DEFAULT_BASE_URL + ", not " + baseUrl);
    }
    try {
      URI parsed = new URI(trimmed);
      // Refused rather than carried: toString() is documented as safe to log, and a password
      // sitting before the @ would be in it. The message says so without quoting the URL back,
      // which would put the password in an exception instead.
      if (parsed.getUserInfo() != null) {
        throw new IllegalArgumentException(
            "baseUrl must not carry credentials before the @. Pass the key to apiKey instead.");
      }
      if (parsed.getHost() == null) {
        throw new IllegalArgumentException("baseUrl must be a URL like " + DEFAULT_BASE_URL + ", not " + baseUrl);
      }
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("baseUrl must be a URL like " + DEFAULT_BASE_URL + ", not " + baseUrl, e);
    }
    return trimmed;
  }

  /**
   * A request the API rate limited, which the client waited out and sent again.
   *
   * <p>The client paces requests so the API should never have to answer 429. One arriving means
   * something else is using the same credentials at the same time, or the account's limit changed.
   * {@link Builder#onRateLimited(Consumer)} is how to notice.
   */
  public static final class RateLimited {

    private final String method;
    private final String url;
    private final long waitMs;
    private final int retry;

    RateLimited(String method, String url, long waitMs, int retry) {
      this.method = method;
      this.url = url;
      this.waitMs = waitMs;
      this.retry = retry;
    }

    /**
     * The HTTP method of the request that was rate limited.
     *
     * @return the method
     */
    public String method() {
      return method;
    }

    /**
     * Where the request was going.
     *
     * @return the URL
     */
    public String url() {
      return url;
    }

    /**
     * How long the client waited before sending it again.
     *
     * @return the wait in milliseconds
     */
    public long waitMs() {
      return waitMs;
    }

    /**
     * Which retry of this request this was, counting from 1.
     *
     * @return the retry number
     */
    public int retry() {
      return retry;
    }

    @Override
    public String toString() {
      return "RateLimited{" + method + " " + url + ", waited " + waitMs + "ms, retry " + retry + "}";
    }
  }

  /** Builds a {@link Anvil}. Every setting has a default; credentials do not. */
  public static final class Builder {

    private String apiKey;
    private String accessToken;
    private String baseUrl = DEFAULT_BASE_URL;
    private String userAgent;
    private Duration timeout = DEFAULT_TIMEOUT;
    private int maxRetries = DEFAULT_MAX_RETRIES;
    private int maxRateLimitRetries = -1;
    private int requestLimit = RateLimiter.DEFAULT_REQUEST_LIMIT;
    private long requestLimitMs = RateLimiter.DEFAULT_REQUEST_LIMIT_MS;
    private boolean shareRateLimiter = true;
    private RateLimiter rateLimiter;
    private HttpClient httpClient;
    private final List<Consumer<RateLimited>> rateLimitedListeners = new ArrayList<>();

    private Builder() {
    }

    /**
     * The API key to authenticate with. Falls back to the {@code ANVIL_API_KEY} environment
     * variable when neither this nor an access token is given.
     *
     * @param apiKey the key
     * @return this builder
     */
    public Builder apiKey(String apiKey) {
      this.apiKey = apiKey;
      return this;
    }

    /**
     * An OAuth access token to authenticate with, which wins over an API key.
     *
     * @param accessToken the token
     * @return this builder
     */
    public Builder accessToken(String accessToken) {
      this.accessToken = accessToken;
      return this;
    }

    /**
     * The environment to talk to. Every endpoint is derived from it, REST and GraphQL alike.
     *
     * @param baseUrl the base URL, e.g. {@code https://staging.useanvil.com}
     * @return this builder
     */
    public Builder baseUrl(String baseUrl) {
      this.baseUrl = baseUrl;
      return this;
    }

    /**
     * What the client calls itself in the {@code User-Agent} header.
     *
     * @param userAgent the user agent, defaulting to {@code java-anvil/<version>}
     * @return this builder
     */
    public Builder userAgent(String userAgent) {
      this.userAgent = userAgent;
      return this;
    }

    /**
     * How long a request waits for its response.
     *
     * @param timeout the timeout, or null to wait forever
     * @return this builder
     */
    public Builder timeout(Duration timeout) {
      this.timeout = timeout;
      return this;
    }

    /**
     * How many times a request that failed with a 500, 502, 503 or 504, or could not connect, is
     * sent again. Zero never retries. A request that timed out is never retried whatever this
     * says.
     *
     * @param maxRetries the retry count
     * @return this builder
     */
    public Builder maxRetries(int maxRetries) {
      this.maxRetries = maxRetries;
      return this;
    }

    /**
     * How many times a rate limited request is retried. The default, -1, retries for as long as
     * the API asks, which is what every other Anvil client does; set a number to give up instead,
     * with an {@link AnvilRateLimitException}.
     *
     * @param maxRateLimitRetries the retry count, or -1 for no limit
     * @return this builder
     */
    public Builder maxRateLimitRetries(int maxRateLimitRetries) {
      this.maxRateLimitRetries = maxRateLimitRetries;
      return this;
    }

    /**
     * How many requests to allow per interval until the API says what the account's real limit is.
     *
     * @param requestLimit the request limit
     * @return this builder
     */
    public Builder requestLimit(int requestLimit) {
      this.requestLimit = requestLimit;
      return this;
    }

    /**
     * The interval the starting request limit is counted over.
     *
     * @param requestLimitMs the interval in milliseconds
     * @return this builder
     */
    public Builder requestLimitMs(long requestLimitMs) {
      this.requestLimitMs = requestLimitMs;
      return this;
    }

    /**
     * Whether to share a rate limiter with every other client in this process on the same
     * environment and credentials. On by default, because the API's limit is per account.
     *
     * @param shareRateLimiter whether to share
     * @return this builder
     */
    public Builder shareRateLimiter(boolean shareRateLimiter) {
      this.shareRateLimiter = shareRateLimiter;
      return this;
    }

    /**
     * A rate limiter to use instead of the shared one.
     *
     * @param rateLimiter the limiter
     * @return this builder
     */
    public Builder rateLimiter(RateLimiter rateLimiter) {
      this.rateLimiter = rateLimiter;
      return this;
    }

    /**
     * An HTTP client to send requests with, e.g. one configured with a proxy. The client keeps its
     * own timeouts; this builder's {@link #timeout(Duration)} still applies per request.
     *
     * @param httpClient the HTTP client
     * @return this builder
     */
    public Builder httpClient(HttpClient httpClient) {
      this.httpClient = httpClient;
      return this;
    }

    /**
     * Called whenever the API rate limits a request and the client waits and sends it again.
     *
     * <p>The client paces requests so this should not happen; it is worth logging when it does.
     * The listener runs on the thread making the request, before it waits, so keep it quick. A
     * listener that throws is ignored.
     *
     * @param listener what to do about it
     * @return this builder
     */
    public Builder onRateLimited(Consumer<RateLimited> listener) {
      if (listener != null) {
        rateLimitedListeners.add(listener);
      }
      return this;
    }

    /**
     * Builds the client.
     *
     * @return the client
     * @throws IllegalArgumentException if no credentials were given and {@code ANVIL_API_KEY} is
     *     not set, or the base URL is not a URL
     */
    public Anvil build() {
      return new Anvil(this);
    }
  }
}
