# java-anvil

Java client for the [Anvil API](https://www.useanvil.com/docs/api): fill PDF templates, generate
PDFs from HTML or Markdown, send documents for signature, and run Workflows.

Anvil also publishes clients for [Node](https://github.com/anvilco/node-anvil),
[Python](https://github.com/anvilco/python-anvil) and
[.NET](https://github.com/anvilco/dotnet-anvil). They are kept to the same behaviour, so the same
call returns the same fields whichever one you use.

- [Installation](#installation)
- [Usage](#usage)
- [Authentication](#authentication)
- [API](#api)
- [File uploads](#file-uploads)
- [Rate limiting, retries and timeouts](#rate-limiting-retries-and-timeouts)
- [Errors](#errors)
- [Types](#types)
- [Examples](#examples)
- [Integration test client](#integration-test-client)
- [Known limits](#known-limits)
- [Contributing](#contributing)

## Installation

Requires Java 8 or later. No runtime dependencies.

Gradle:

```groovy
implementation 'com.useanvil:java-anvil:0.1.0'
```

Gradle (Kotlin DSL):

```kotlin
implementation("com.useanvil:java-anvil:0.1.0")
```

Maven:

```xml
<dependency>
  <groupId>com.useanvil</groupId>
  <artifactId>java-anvil</artifactId>
  <version>0.1.0</version>
</dependency>
```

## Usage

```java
import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.FillPdfRequest;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

Anvil anvil = Anvil.builder()
    .apiKey(System.getenv("ANVIL_API_KEY"))
    .build();

Map<String, Object> data = new LinkedHashMap<>();
data.put("name", "Sally Jones");
data.put("email", "sally@example.com");

byte[] pdf = anvil.fillPdf("05xXsZko33JIO6aq5Pnr", new FillPdfRequest()
    .title("Order 1234")
    .data(data));

Files.write(Paths.get("filled.pdf"), pdf);
```

One client holds one environment and one set of credentials. It is safe to use from several
threads, and every client in the process with the same base URL and credentials shares a rate
limiter, since the API's limit is per account. Build one and keep it.

### Configuration

Everything but the credentials has a default.

```java
Anvil anvil = Anvil.builder()
    .apiKey(System.getenv("ANVIL_API_KEY"))     // or .accessToken(...)
    .baseUrl("https://app.useanvil.com")        // the default
    .timeout(Duration.ofSeconds(300))           // the default; null waits forever
    .maxRetries(5)                              // 5xx and connection failures; 0 never retries
    .maxRateLimitRetries(-1)                    // -1 retries a 429 for as long as the API asks
    .requestLimit(1)                            // until the API says what the real limit is
    .requestLimitMs(1000)
    .shareRateLimiter(true)                     // the default
    .userAgent("my-app/1.0")                    // defaults to java-anvil/<version>
    .build();
```

### Base URL

Every endpoint is derived from the base URL, REST and GraphQL alike, so pointing the client at
another environment is one setting:

```java
Anvil staging = Anvil.builder()
    .apiKey(System.getenv("ANVIL_API_KEY"))
    .baseUrl("https://staging.useanvil.com")
    .build();
```

- REST: `{baseUrl}/api/v1/...`
- GraphQL: `{baseUrl}/graphql`
- Document downloads: `{baseUrl}/api/document-group/{eid}.zip`

A path on another host is refused rather than sent, because it would carry your credentials.

## Authentication

Either an API key or an OAuth access token. With neither, the client reads the `ANVIL_API_KEY`
environment variable; with both, the access token wins.

```java
Anvil withKey = Anvil.withApiKey("your-api-key");
Anvil fromEnvironment = Anvil.builder().build();                 // reads ANVIL_API_KEY
Anvil withToken = Anvil.builder().accessToken(accessToken).build();
```

An API key is sent as HTTP Basic, as `base64(apiKey + ":")`. An access token is sent as
`Bearer <token>`: Anvil's OAuth tokens are JWTs, which the API wants verbatim, so only a token
that is not a JWT is base64 encoded.

## API

| What | Method |
| --- | --- |
| Fill a PDF | `fillPdf(templateId, payload)`, `fillPdfResponse`, `fillPdfToFile` |
| Generate a PDF | `generatePdf(payload)`, `generatePdfResponse`, `generatePdfToFile` |
| Download documents | `downloadDocuments(eid)`, `downloadDocumentsResponse`, `downloadDocumentsToFile` |
| Create an Etch packet | `createEtchPacket(variables[, responseQuery, mutation])` |
| Fetch an Etch packet | `getEtchPacket(eid[, responseQuery])` |
| Etch signing URL | `generateEtchSignUrl(signerEid, clientUserId)` |
| Submit to a webform | `forgeSubmit(variables[, responseQuery, mutation])` |
| Remove a submission | `removeWeldData(eid[, mutation])` |
| Current user | `getCurrentUser([responseQuery])` |
| Any GraphQL operation | `requestGraphQL(query, variables[, options])` |
| Any REST request | `requestRest(method, path[, payload, options])` |
| A file for an upload | `Anvil.prepareGraphQLFile(...)`, `Base64Upload`, `UrlUpload` |

Each GraphQL helper takes a `responseQuery` to select different fields, and a `mutation` to
replace the operation entirely. The braces are optional:

```java
EtchPacket packet = anvil.createEtchPacket(variables, "{ eid name status }", null);
EtchPacket same = anvil.createEtchPacket(variables, "eid name status", null);
```

### Response types

The three methods for each binary endpoint are the same request with a different destination:

```java
byte[] pdf = anvil.fillPdf(templateId, payload);                        // in memory
Path saved = anvil.fillPdfToFile(templateId, payload, Paths.get("a.pdf")); // straight to disk

try (RestResponse response = anvil.fillPdfResponse(templateId, payload, null)) {
  InputStream stream = response.stream();                                // streamed
}
```

### Version constants

`fillPdf` fills the latest published version of a template unless you ask for another.

```java
anvil.fillPdf(templateId, payload, new RequestOptions().versionNumber(Anvil.VERSION_LATEST));
anvil.fillPdf(templateId, payload, new RequestOptions().versionNumber(Anvil.VERSION_LATEST_PUBLISHED));
anvil.fillPdf(templateId, payload, new RequestOptions().versionNumber(3));
```

`VERSION_LATEST` is `-1`, the newest version whether published or not, so it fills drafts.
`VERSION_LATEST_PUBLISHED` is `-2`, the latest published version. That is not the same as leaving
the version out: asking for it explicitly returns an error if the template has never been
published, where leaving it out falls back to the latest version.

## File uploads

A GraphQL operation can carry files three ways. All three go in as an Etch file's `file`.

**A file on disk, or bytes**, sent as a multipart request per the
[GraphQL multipart request spec](https://github.com/jaydenseric/graphql-multipart-request-spec).
A file is streamed rather than read into memory:

```java
new EtchFile().id("contract").file(Anvil.prepareGraphQLFile(Paths.get("contract.pdf")));
new EtchFile().id("contract").file(Anvil.prepareGraphQLFile(bytes, "contract.pdf", "application/pdf"));
new EtchFile().id("contract").file(Anvil.prepareGraphQLFile(inputStream, "contract.pdf", "application/pdf"));
```

**Base64**, inside the operation rather than as a part. About a third more bytes on the wire, and
the simplest thing to build when the bytes are already in memory:

```java
new EtchFile().id("contract").file(Base64Upload.fromBytes(bytes, "contract.pdf", "application/pdf"));
new EtchFile().id("contract").file(Base64Upload.fromPath(path, "application/pdf"));
new EtchFile().id("page").file(Base64Upload.fromText("<h1>Hi</h1>", "page.html", "text/html"));
```

**A URL** Anvil fetches for itself:

```java
new EtchFile().id("contract").file(new UrlUpload("https://example.com/contract.pdf"));
```

A file given as a path or as bytes can be sent again if the request is retried. A file given as a
stream can only be read once, so a retry of that request refuses to send rather than send an
empty file. The client reads a stream you hand it and leaves closing it to you.

The same upload put in two places is sent once, as one part the request points at from both, so a
packet that reuses a PDF does not upload it twice.

Anything else under a `file` key is refused before the request goes out, with a message naming
what to use instead: a bare path string, or a base64 object missing its `filename` or `mimetype`,
are the two easy mistakes.

### Placing fields on an uploaded PDF

A PDF template set up in the dashboard already has its fields placed. A PDF you upload with the
packet does not, so say where the signer signs:

```java
new EtchFile()
    .id("uploadedPdf")
    .file(Anvil.prepareGraphQLFile(Paths.get("contract.pdf")))
    .addField(new SignatureField()
        .id("signature1")
        .type(SignatureField.TYPE_SIGNATURE)
        .pageNum(0)
        .rect(new Rect(400, 100, 150, 30)))
```

Then point the signer at it with `new EtchSignerField().fileId("uploadedPdf").fieldId("signature1")`.
`SignatureField.TYPE_VALUES` lists what a field can collect. `examples/SignUpload.java` is the
whole flow.

## Rate limiting, retries and timeouts

The API counts requests over a sliding window. The client counts the same way, so it only holds a
request back when the limit has been reached and never delays one within it.

Every response carries `X-RateLimit-Limit` and `X-RateLimit-Interval-Ms`, so the first request
goes out alone and the limits in its response become the limits for every request after it.
Requests made in the meantime wait for that first response. Because the API's limit is per
account, every client in the process with the same base URL and credentials shares one limiter.

```java
anvil.limitTokens();                  // requests allowed per interval
anvil.limitIntervalMs();
anvil.hasSetLimiterFromResponse();    // whether the API has said yet
```

The client paces requests so the API should never have to answer 429. If one arrives anyway,
something else is using the same credentials at the same time; `onRateLimited` is how to notice:

```java
Anvil anvil = Anvil.builder()
    .apiKey(apiKey)
    .onRateLimited(event -> System.err.println("Rate limited: " + event.url() + ", waited " + event.waitMs() + "ms"))
    .build();
```

- **429**: retried after the response's `Retry-After`, capped at 60 seconds, plus 50ms; one second
  when the response does not say. Retried for as long as the API asks, unless you set
  `maxRateLimitRetries`.
- **500, 502, 503, 504 and connection failures**: retried up to `maxRetries` times, backing off
  100ms and doubling.
- **A timeout is never retried.** The API may already have filled the PDF or sent the packet, and
  doing it twice is worse than failing once.

## Errors

The API's errors are thrown, not returned.

```java
try {
  anvil.fillPdf(templateId, payload);
} catch (AnvilRequestException e) {
  e.statusCode();          // 400; a GraphQL error usually comes with a 200
  e.error().name();        // "ValidationError"
  e.error().message();
  e.error().fields();      // [data: Required]
  e.errors();              // every error the API reported
  e.headers();
  e.data();                // what a partially successful GraphQL query did resolve
  e.body();                // the body, when it was not JSON this client could read
}
```

| Thrown | When |
| --- | --- |
| `AnvilRequestException` | The API responded with an error: any status outside 2xx, or a GraphQL response carrying `errors` |
| `AnvilRateLimitException` | A 429, and `maxRateLimitRetries` was reached. Never thrown by default |
| `AnvilTimeoutException` | No response arrived in time. Not retried |
| `AnvilConnectionException` | The request never got a response, and the retries were used up |
| `AnvilException` | The base of all of the above |
| `IllegalArgumentException` | The call could not be made: no credentials, a bad base URL, a missing id |

A 2xx body carrying only `message` or `name` is **not** an error. The API sends those as results.

## Types

Every request payload and response type is generated from
[`@anvilco/types`](https://www.npmjs.com/package/@anvilco/types), the same package node-anvil
uses, so the shapes match the API's own schema.

A payload is built field by field, and only the fields you set are sent:

```java
new FillPdfRequest()
    .title("Order 1234")
    .fontSize(10)
    .data(Collections.singletonMap("name", "Sally Jones"))
    .set("somethingNew", true);     // anything the API takes that this client does not declare yet
```

A response type has a typed getter for every field in the schema, and keeps everything the API
sent besides:

```java
EtchPacket packet = anvil.getEtchPacket(eid);
packet.eid();
packet.createdAt();                                   // an OffsetDateTime
packet.signers();                                     // the document group's signers, or empty
packet.get("somethingNew");                           // a field this client does not declare
packet.dig("documentGroup", "signers", 0, "eid");     // down a path
packet.raw();                                         // the object as the API sent it
```

A field the response query did not select reads as null, the same as a field the API returned as
null: a client cannot tell them apart.

## Examples

`examples/` holds a runnable file per product. They are not shipped inside the published artifact,
so clone the repository to run them:

```sh
git clone https://github.com/anvilco/java-anvil
cd java-anvil
ANVIL_API_KEY=yourKey ./gradlew example -Pname=Fill
ANVIL_API_KEY=yourKey ./gradlew example -Pname=GenerateHtml
ANVIL_API_KEY=yourKey ./gradlew example -Pname=GenerateMarkdown
ANVIL_API_KEY=yourKey ./gradlew example -Pname=Sign --args your.real.email@example.com
ANVIL_API_KEY=yourKey ./gradlew example -Pname=SignEmbedded --args signer@example.com
ANVIL_API_KEY=yourKey ./gradlew example -Pname=SignUpload --args "you@example.com contract.pdf"
```

| | |
| --- | --- |
| `Fill` | fill a PDF template with data |
| `GenerateHtml` | generate a PDF from HTML and CSS |
| `GenerateMarkdown` | generate a PDF from Markdown blocks |
| `Sign` | send a template out for signature by email |
| `SignEmbedded` | a signer who signs in your own app, then download the documents |
| `SignUpload` | upload your own PDF and place the signature fields on it |

`Sign` and `SignUpload` email a signature request to the address you pass, so use a real one.
`SignEmbedded` emails nobody.

## Integration test client

`test-client/TestClient.java` runs every method against a real environment and prints `PASS`,
`FAIL` or `SKIP` per check, exiting non-zero if anything failed. It deletes everything it creates.

```sh
ANVIL_API_KEY=yourKey ./gradlew testClient
```

| Variable | |
| --- | --- |
| `ANVIL_API_KEY` | required |
| `ANVIL_BASE_URL` | defaults to `https://staging.useanvil.com` |
| `ANVIL_PDF_TEMPLATE_ID` | a PDF template to fill. Defaults to the first in your organization that has example data |
| `ANVIL_FORGE_EID` | a webform to submit to. Defaults to the first in your organization; its checks SKIP when there is none |
| `ANVIL_ACCESS_TOKEN` | an OAuth token; the Bearer check SKIPs without one |

Use a key from your own organization.

## Known limits

- **The timeout covers the response headers, not the body.** Java's `HttpClient` has no
  per-chunk body timeout, so a response that starts and then stalls is not cut off the way
  node-anvil cuts it off. A request that never gets its headers in time still throws
  `AnvilTimeoutException`.
- **A download that redirects does not carry your API key to the other host.** `downloadDocuments`
  follows the API's redirect to signed storage, and the JDK drops `Authorization`, `Cookie`,
  `Origin`, `Referer` and `Host` when the redirect crosses to another scheme or authority. That is
  the JDK's behaviour rather than something this client implements, and it holds on both HTTP
  stacks this library ships: `java.net.http` on Java 11 and up, `HttpURLConnection` on Java 8.
  A header you add yourself through `RequestOptions` is **not** on that list and does follow the
  redirect, so put a secret of your own there only if the redirect target may see it.
- **On Java 8 the client uses a different HTTP stack, with two limits worth knowing.** The jar is
  multi-release: Java 11 and up load a transport built on `java.net.http`, Java 8 falls back to
  `HttpURLConnection`. Everything this README documents behaves the same on both, and Java 8 gets
  HTTP/1.1 rather than HTTP/2 with simpler connection reuse. The two limits are that `requestRest`
  cannot send `PATCH`, because `HttpURLConnection` has no way to, so it throws naming the fix
  rather than failing obscurely (no Anvil REST endpoint uses `PATCH`); and that a redirect on a
  request carrying a body is reported rather than followed, because the body has already been
  streamed and cannot be replayed. Downloads still follow their redirect, having no body. Anvil
  does not redirect the rest, and the client will not resend one on the chance that it might.
- **Casts and welds have no wrapper methods.** python-anvil has `get_cast` and friends; here they
  go through `requestGraphQL`, which takes any operation the API defines (see
  `com.useanvil.anvil.graphql.Operations` for the full list).

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for how to develop, test, regenerate the types, and how
versioning and publishing work.

## License

[MIT](LICENSE)
