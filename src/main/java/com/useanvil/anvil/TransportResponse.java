package com.useanvil.anvil;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

/** What a transport got back: the status, the headers, and the body still unread. */
final class TransportResponse {

  private final int status;
  private final Map<String, List<String>> headers;
  private final InputStream body;

  TransportResponse(int status, Map<String, List<String>> headers, InputStream body) {
    this.status = status;
    this.headers = headers;
    this.body = body;
  }

  int status() {
    return status;
  }

  Map<String, List<String>> headers() {
    return headers;
  }

  /** The body, unread, for the caller to consume or discard. */
  InputStream body() {
    return body;
  }
}
