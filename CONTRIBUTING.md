# Contributing

## Develop

Two JDKs, because two different things need one, and conflating them is the mistake this
section exists to prevent:

- **JDK 21 to run the build**, the version in `.java-version`. Gradle 9 refuses to start on
  anything below 17, and Checkstyle 14 needs 21. This is the JDK `./gradlew` itself runs on and
  the one that compiles, javadocs and lints.
- **JDK 8 installed as well**, because that is the floor the library promises and `./gradlew
  build` runs the tests on it. Gradle finds it by itself from jabba, SDKMAN or a system install;
  `./gradlew javaToolchains` lists what it found. Without it the test task fails saying no
  matching toolchain, rather than quietly testing on the wrong JDK.

  **On Apple Silicon there is no Temurin 8**: Java 8 predates the platform, so Temurin never
  shipped a macOS aarch64 build. Use Corretto instead, `jabba install corretto@1.8.0-0`. Linux
  x64, which is what CI runs, has Temurin 8 as usual.

`-PtestJava=11`, `17`, `21` or `25` runs the suite on one of the others instead. CI runs all
five, and always with Gradle on the JDK in `.java-version`.

Running on the floor by default is deliberate: Java 8 is the only leg that reaches the
`HttpURLConnection` transport through the client, since every newer runtime loads the
`java.net.http` one out of `META-INF/versions/11`.

The library itself is still compiled for Java 8 whichever JDK builds it: `javaRelease` in
`build.gradle` is the single place that says so, `options.release` enforces it, and
`npm run check:docs` fails if the README or `.anvil/metadata.yml` claims a different number.

The Gradle wrapper fetches Gradle itself, so nothing else needs installing.

```sh
./gradlew build          # checkstyle, tests, coverage, javadoc; what CI runs
./gradlew test           # just the tests
./gradlew checkstyleMain checkstyleTest   # just the linter
./gradlew test --tests '*AuthTest*'       # one test class
./gradlew publishToMavenLocal             # install into ~/.m2 to try from another project
```

The library has **no runtime dependencies**: the standard library only, through `java.net.http`
on Java 11 and up and `HttpURLConnection` on Java 8. Keep it that way. A client library that
drags in a JSON parser or an HTTP stack forces its version on every consumer, which is why
`com.useanvil.anvil.Json` exists rather than Jackson.

The tests mock HTTP with [MockWebServer](https://github.com/square/okhttp/tree/master/mockwebserver)
and talk to nothing. Four things to know about them:

- `MockApi.clientBuilder()` passes `shareRateLimiter(false)` and a high starting limit. The
  limiter is shared per process in production, so without that one test's adopted limit would
  slow every test after it.
- A test that exercises a retry sends `Retry-After: 0`, so it does not spend the real backoff.
- `src/test/resources/junit-platform.properties` sets a 60 second per-test timeout, so a limiter
  deadlock fails fast instead of hanging CI.
- `AnvilRestTest.followsADownloadRedirectWithoutHandingOverTheCredentials` pins the JDK's
  behaviour rather than this client's, so no change here can make it fail. It is there to catch a
  JDK that stops dropping the `Authorization` header on a cross-host redirect. Both transports
  were checked against a pair of local servers and behave the same way.

JaCoCo enforces 90% line coverage over the hand-written code. The generated types are excluded:
they are the generator's output, exercised through the client rather than tested field by field,
and the overall figure in the HTML report counts them, so it reads much lower than the enforced
one.

### Layout

| Where | What |
| --- | --- |
| `src/main/java/com/useanvil/anvil/` | the client: `Anvil`, `Auth`, `RateLimiter`, `Json`, `Multipart`, the uploads and the response wrappers |
| `src/main/java/com/useanvil/anvil/errors/` | the exception hierarchy and the normalized `ResponseError` |
| `src/main/java/com/useanvil/anvil/graphql/` | the operation strings, and `Operations` |
| `src/main/java/com/useanvil/anvil/types/` | response types. Generated, except `AnvilObject` and `EtchPacket` |
| `src/main/java/com/useanvil/anvil/payloads/` | request payloads. Generated, except `Payload`, `SignatureField` and `Rect` |
| `src/main/java/com/useanvil/anvil/types/generated/` | the fields of a response type that is hand-written one tier up, today only `EtchPacket` |
| `examples/` | one runnable file per product; four of the six are rendered on the marketing site |
| `test-client/` | the live integration run |
| `dev/` | the types generator, the operation dump and the checks |

## The published package

`dev/pack-smoke.sh` publishes the library to a scratch Maven repository and builds the same small
app against it **three times: with Gradle, with Maven, and on the module path**, which CI runs on
every PR. It checks the POM carries everything Maven Central requires, that the jar holds the
classes and not the examples, that an app depending on the package can build a client with either
build tool, and that the module descriptor exports everything such an app needs. The source tree
passing its own tests does not prove any of that.

```sh
dev/pack-smoke.sh
```

Both tools are checked because the README tells people to use either one, and they read different
metadata: Gradle prefers the Gradle Module Metadata (`.module`), Maven reads the `.pom`. Which is
stricter is not what you would guess, and the script's header records what was actually measured:
truncating the `.pom` fails the Gradle consumer and only warns the Maven one, because the library
has no dependencies for Maven to lose. The Maven consumer is there because the README promises
Maven works, and because the two files can diverge the day this library gains a dependency.

Maven resolves into a scratch local repository rather than `~/.m2`, because republishing the same
version with different contents otherwise resolves the stale cached copy and the check passes
against an artifact that was not just built. Gradle re-resolves from a `file:` repo; Maven does
not. Without `mvn` on PATH the Maven half skips, and CI sets `PACK_SMOKE_REQUIRE_MAVEN=1` so a
runner without Maven fails instead of quietly losing the coverage.

## test-client

`test-client/TestClient.java` runs every method against a real Anvil environment and prints
`PASS`, `FAIL` or `SKIP` per check. It defaults to staging.

```sh
ANVIL_API_KEY=<your staging API key> ./gradlew testClient
```

It runs against the built jar, so it loads whichever transport the JDK running it would really
get. `-PtestJava=8` puts a live run through `HttpURLConnection`, which is the only way to send a
real API call over the Java 8 transport; without it you are testing `java.net.http`. `example`
works the same way.

| Variable | Required | What it does |
| --- | --- | --- |
| `ANVIL_API_KEY` | yes | an API key for the environment being tested |
| `ANVIL_BASE_URL` | no | defaults to `https://staging.useanvil.com` |
| `ANVIL_PDF_TEMPLATE_ID` | no | the PDF template to fill. Defaults to the first in your organization with example data |
| `ANVIL_FORGE_EID` | no | the webform to submit to. Defaults to the first in your organization; its checks SKIP when there is none |
| `ANVIL_ACCESS_TOKEN` | no | an OAuth token, to check Bearer auth |

It exits non-zero if anything failed, so it can run in a pipeline. Run it against a release before
and after a change and diff the output.

If the environment cannot be reached at all it stops at the first check rather than running the
rest. Every later check would fail the same way and each waits out the full 300s timeout, so a
run against a down environment used to take hours to say one thing.

It discovers a PDF template with example data and fills with that example data, because the API
will not fill a PDF with empty data, and finds a webform the same way, so a run works against any
organization. The template and the webform are found rather than created, so they survive the
run: the environment is shared with the other Anvil SDKs.

Everything it does create is removed at the end. The packets are drafts, so no mail reaches
anyone.

Its rate limiting check bursts past the account's limit and fails if any request came back 429,
not just if the burst was slow: the client is supposed to pace requests so the API never has to
answer 429. It sees them through `onRateLimited`.

### Checking Bearer auth

The `Bearer auth` check SKIPs unless `ANVIL_ACCESS_TOKEN` holds an OAuth access token for the
same environment. It is the one check an API key cannot cover, and the one place this client
differs from node-anvil: Anvil's access tokens are JWTs, which go over as `Bearer <token>`
unencoded, where node-anvil base64s them.

Against **staging or production**, make an OAuth app under Org Settings > OAuth, run the
authorization code flow, and export the access token it returns:

```sh
ANVIL_API_KEY=<key> ANVIL_ACCESS_TOKEN=<access token> ./gradlew testClient
```

Against a **local Anvil**, in the anvil repo:

```sh
volta run yarn dc:run yarn knex seed:run --specific=6-oauth-client-app.js   # once
volta run yarn oauth:create                                                 # prints authCode and client_id
```

Then exchange the auth code, because the `accessToken` that `oauth:create` prints does **not**
work. `scripts/oauth/create.js` mints it without the `audience` option, so the API answers
`401: Token audience mismatch`. The token from the exchange carries the right `aud`:

```sh
curl -sX POST http://localhost:3000/oauth/token -H 'content-type: application/json' \
  -d '{"grant_type":"authorization_code","code":"<authCode>","client_id":"<client_id>",
       "client_secret":"<from client_app.client_secret>","redirect_uri":"http://localhost:3000/"}'
```

```sh
ANVIL_API_KEY=<local key> ANVIL_ACCESS_TOKEN=<access token> \
  ANVIL_BASE_URL=http://localhost:3000 ./gradlew testClient
```

A run with a token reports `24 passed, 0 failed, 0 skipped`.

## Types

The response types in `src/main/java/com/useanvil/anvil/types/` and the request payloads in
`payloads/` are generated from the API's own specs, which ship in the
[`@anvilco/types`](https://www.npmjs.com/package/@anvilco/types) npm package and are regenerated
from production after every deploy:

| From | Becomes |
| --- | --- |
| `schema.graphql` | every object type as a `com.useanvil.anvil.types` class, every enum as a class of string constants |
| `schema.graphql` | every input type, and the arguments of every query and mutation as `<Name>Args`, as `com.useanvil.anvil.payloads` classes |
| `openapi.json` | the REST request bodies as `com.useanvil.anvil.payloads` classes |
| `schema.graphql` | `com.useanvil.anvil.graphql.Operations`, the name of every operation |

`dev/package.json` pins the exact `@anvilco/types` version; every generated file names it in its
header. To move to a newer one:

```sh
dev/fetch-schema.sh            # or dev/fetch-schema.sh 1.2.0
cd dev && npm ci
npm run generate               # regenerate the types from the specs
npm run check:generated        # fail if the types are out of date with the specs
npm run check:graphql          # validate the operations against the schema
npm run check:docs             # fail if the docs name something the client lacks, or a stale version
```

CI runs `npm run check:generated` in `dev/`, which regenerates and fails on any difference, so a
hand edit to a generated file cannot merge, and neither can a bump without a regenerate.
`.github/workflows/sync-api-types.yml` does the bump for you: it runs when anvil-js publishes a
new `@anvilco/types` (and on a Monday cron as a backstop), regenerates, and opens one PR. A sync
that crosses a major version of `@anvilco/types` is a breaking change here too, since the
generated types are public API: the PR says so and the changelog note it adds is marked
`BREAKING`.

The generator is `dev/generate-types.mjs`, a Node script because the specs ship as an npm
package. It emits into the client's own base classes (`types.AnvilObject`, `payloads.Payload`),
which is why a generated class already maps the API's names and keeps fields it does not declare.

Four things it does on purpose:

- **Every generated file starts with a marker line**, and the generator will not overwrite a file
  that lacks one. That is how a hand-written class can live in the same package as the generated
  ones without being clobbered.
- **Java cannot reopen a class**, so a type that needs a hand-written method of its own is
  generated one tier down. `HAND_WRITTEN` in the generator names it, the fields land in
  `types/generated/<Name>Fields.java`, and the hand-written `types/<Name>.java` extends that.
  Today that is `EtchPacket`, for its null-safe `signers()`. Adding another means adding the name
  to that set, regenerating, and writing the subclass; nothing else moves, and a hand-written
  class never redeclares a field.
- **A type whose name would collide is renamed.** `File` is `AnvilFile`, so no file importing both
  it and `java.io.File` has to qualify one. The list is `RENAMES`.
- **A field whose name Java or a base class already owns gets a `Value` suffix** and keeps the
  API's spelling as its key.

`SignatureField` and `Rect` in `payloads/` are hand-written for the same reason dotnet-anvil
hand-writes them: the API's OpenAPI spec types an Etch file's `fields` as free-form JSON, so there
is nothing to generate them from.

The generated code is written to pass Checkstyle as it stands, which is why the generator wraps
javadoc and long signatures itself.

The GraphQL operation strings in `graphql/Mutations.java` and `graphql/Queries.java` are
hand-written and copied from node-anvil's `src/graphql/`, variable names and default response
fields included, so the same call returns the same fields in either client. Keep them in step.

`npm run check:graphql` validates them against the schema that ships in `@anvilco/types`, so an
operation that no longer matches the API fails CI rather than a request. It reads them from the
client itself: `./gradlew dumpOperations` prints every operation as JSON, so what is validated is
exactly what gets sent. This is what catches a typo in a hand-transcribed document.

### When the generator refuses

Two shapes of spec cannot be turned into Java, and the generator stops rather than writing a file
that will not compile. Both name the spelling that caused it and ask for a `MEMBER_RENAMES` entry
in `dev/generate-types.mjs`, which is keyed by a field or enum value rather than by a type the way
`RENAMES` is:

- a field whose name cannot be a Java method name, such as one starting with a digit. GraphQL
  names cannot start with one, but OpenAPI property names can.
- an enum value whose constant spells `VALUES`, which is already the name of the generated list
  of every value.

Adding a scalar whose list elements need converting means giving it a `listReader` in `SCALARS`,
alongside `Date`, `Float` and `Int`. `AnvilObject#getConvertedList` says why.

## CI and security

Every action is pinned to a full commit SHA with the tag beside it in a comment, rather than to
a tag. A tag is a moving pointer the action's owner can repoint, so a tag pin trusts them not to;
a SHA pin does not have to. Dependabot's `github-actions` entry rewrites both the SHA and the
comment, so they do not go stale. **A new workflow step pins the same way**, and the SHA has to
come from the action's repository rather than from another workflow, which could already be wrong.

Workflows declare `permissions: {}` at the top and grant each job only what it needs, so a job
added later asks rather than inherits. Checkouts in CI pass `persist-credentials: false`: nothing
in CI pushes, so the token has no reason to sit in `.git/config` where a later step or a
dependency's build script could read it.

CodeQL scans the hand-written Java and the workflow files, and its job skips while this
repository is private. Its first run analysed both and then failed on the upload with
`Code Security must be enabled for this repository to use code scanning`; the repository
reports `code_security: disabled`. The skip ends by itself once the repository is public.

Security reports go through [SECURITY.md](SECURITY.md), not a public issue.

## Versioning

[Semantic versioning](https://semver.org). The version lives in one place, `gradle.properties`,
and package-ops writes it during a release. The build stamps it into `Version.VERSION`, the jar
manifest, the POM and the `User-Agent` header.

Two other places name the version by hand, and a release has to update them: the dependency
snippets in `README.md`, and `packageManagerInstall` in `.anvil/metadata.yml`, which the
marketing site renders as the install command. `npm run check:docs` fails when either names a
version other than the one in `gradle.properties`, so forgetting is a red build rather than a
README telling people to depend on a version that does not exist.

What is public: the client's methods, the payload and response types, the exception hierarchy,
and the generated types. Removing or renaming any of them is a major.

`src/main/moduleInfo/module-info.java` is the written-down version of that list. It sits in a
source set of its own because a module descriptor cannot be compiled at the Java 8 floor: it is
built against 11 with the main classes patched in, and packaged under `META-INF/versions/11`,
where only a Java 9 or newer runtime looks. The library is a real
JPMS module named `com.useanvil.anvil`, and it exports exactly the six source packages in the table above. Anything
the client needs but does not intend a consumer to depend on is package-private instead, so a
class path consumer and a module path consumer can reach the same things. Adding a package means
deciding whether to export it, which is the point: the decision cannot be made by accident.
`dev/pack-smoke.sh` builds a consumer on the module path, so a wrong descriptor fails there
rather than in someone else's build.

Record every change under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md) as it lands, in
[keep-a-changelog](https://keepachangelog.com) form. A bullet starting `- BREAKING: ` forces the
next release to be a major. That section becomes the GitHub release notes, so write it for the
people adding the dependency.

## Publishing

Releases are cut from [package-ops](https://github.com/anvilco/package-ops), not from here, the
same way python-anvil, dotnet-anvil and ruby-anvil are. This repo holds no publishing secret and
no publish workflow, and nothing publishes on merge.

To release: make sure the changes are noted under `## [Unreleased]`, then in package-ops run
Actions > Release > Run workflow, picking `anvilco/java-anvil` and the increment, with `dry_run`
on first. It runs the linter and the tests, bumps the version, renames the changelog section,
commits, tags `v<version>`, creates the GitHub release and publishes to Maven Central.

The release config is `repos/java-anvil/release.js` in package-ops, and the notes beside it cover
what is specific to this repo.

Maven Central differs from the other registries in two ways worth knowing. It has no OIDC trusted
publishing, so the release holds a Central Portal user token and a GPG key as secrets rather than
minting a short-lived credential. And it publishes under a verified **namespace** rather than a
package name, so `com.useanvil` is claimed once and every artifact under it follows; there is no
first-publish wall for a new artifact id.
