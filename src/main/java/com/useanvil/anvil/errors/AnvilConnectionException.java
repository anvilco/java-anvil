package com.useanvil.anvil.errors;

/**
 * The request never got a response: nothing to connect to, a DNS failure, or the connection
 * closed before the response arrived.
 *
 * <p>These are retried (see {@link com.useanvil.anvil.Anvil.Builder#maxRetries(int)}); this is
 * what is thrown once the retries are used up.
 */
public class AnvilConnectionException extends AnvilException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what went wrong
   * @param cause the underlying failure
   */
  public AnvilConnectionException(String message, Throwable cause) {
    super(message, cause);
  }
}
