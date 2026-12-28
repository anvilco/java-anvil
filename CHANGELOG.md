# Changelog

All notable changes to java-anvil are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.0.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

- Sync the generated API types with the production API.

## [v0.1.1] - 2026-12-18

- Signed with the key that can sign. 0.1.0's `.asc` files were made by the key's encryption
  subkey, which gpg will not verify: it looks for a signing-capable key with that id and finds
  none. Anyone verifying 0.1.0 saw `Can't check signature: No public key` even with the right
  public key. The library itself is unchanged between the two.

## [v0.1.0] - 2026-12-16

- The first release of java-anvil: a Java client for the Anvil API.
- Fill PDF templates, generate PDFs from HTML or Markdown, and download document groups.
- Create and fetch Etch e-sign packets, generate signing URLs, submit to Workflow webforms and
  remove submissions.
- `requestGraphQL` and `requestRest` for anything the client does not wrap.
- API key and OAuth access token auth, with the `ANVIL_API_KEY` environment fallback.
- A process-wide rate limiter that learns the account's real limit from the API, retries after a
  429, and retries 5xx and connection failures with backoff.
- Typed request payloads and response types generated from `@anvilco/types`.
- A JPMS module descriptor, so the jar resolves as the module `com.useanvil.anvil` on a module
  path as well as a class path.
- Java 8 and later. The jar is multi-release: Java 11 and up load a transport built on
  `java.net.http`, Java 8 falls back to one on `HttpURLConnection`. Every documented method
  behaves the same on both; Java 8 gets HTTP/1.1 rather than HTTP/2, and `requestRest` cannot
  send `PATCH` there, which no Anvil REST endpoint uses.
- Multipart, base64 and URL file uploads for GraphQL operations, with the same validation the
  other clients do: a file only goes under a `file` key, a base64 object needs its `filename` and
  `mimetype`, and the same upload used twice is sent once. A `mimetype` has to look like one: it
  goes into a multipart header, so an app forwarding a browser's declared type cannot be made to
  write that header itself.
- Limits on what a response or a payload can do to the client: JSON is refused past 255 levels of
  nesting whether it is being read or written, as are an operation's variables; an error body is
  read only as far as the snippet the exception carries; and a `baseUrl` carrying credentials
  before the `@` is refused so `toString()` stays safe to log.
- `SignatureField` and `Rect` for placing fields on a PDF uploaded with a packet.
- `onRateLimited`, called when the API rate limits a request and the client retries it.
- Response queries take their braces or leave them off.
- No runtime dependencies.
- Sync the generated API types with the production API.

