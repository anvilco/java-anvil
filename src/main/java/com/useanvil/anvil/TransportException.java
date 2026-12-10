package com.useanvil.anvil;

/**
 * A request that produced no response the client can use, tagged with enough for the caller to
 * decide whether sending it again is safe.
 *
 * <p>The distinction the {@link Kind} draws is the whole reason this type exists: a request that
 * never connected cannot have been acted on, while one that timed out waiting for its response
 * may already have filled a PDF or sent a packet.
 */
final class TransportException extends Exception {

  private static final long serialVersionUID = 1L;

  /** Why the request produced no response. */
  enum Kind {
    /** The connection never established, so the API cannot have seen the request. Safe to retry. */
    CONNECT_TIMEOUT,
    /** The request was sent and the response never came. Never retried. */
    READ_TIMEOUT,
    /** The connection failed or broke. The API is assumed not to have completed it. */
    IO,
    /**
     * The request reached the API, but the stack cannot carry on with what came back and sending
     * it again is not safe. Never retried.
     */
    NOT_RETRYABLE
  }

  private final transient Kind kind;

  TransportException(Kind kind, String message, Throwable cause) {
    super(message, cause);
    this.kind = kind;
  }

  Kind kind() {
    return kind;
  }
}
