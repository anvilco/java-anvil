package com.useanvil.anvil.errors;

/**
 * The request was sent but no response arrived in time.
 *
 * <p>This is never retried, deliberately: the API may already have acted on the request, and
 * filling a PDF or sending a signature packet twice is worse than failing once. Raise the
 * timeout ({@link com.useanvil.anvil.Anvil.Builder#timeout(java.time.Duration)}) or retry it
 * yourself if the operation is safe to repeat.
 */
public class AnvilTimeoutException extends AnvilConnectionException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what went wrong
   * @param cause the underlying failure
   */
  public AnvilTimeoutException(String message, Throwable cause) {
    super(message, cause);
  }
}
