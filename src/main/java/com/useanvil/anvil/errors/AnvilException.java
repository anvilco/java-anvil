package com.useanvil.anvil.errors;

/**
 * The base of every error java-anvil raises on purpose.
 *
 * <p>Catch this to catch anything the client itself reports: an error response
 * ({@link AnvilRequestException}), a request that never got one
 * ({@link AnvilConnectionException}), or a call the client refused to make.
 *
 * <p>It is unchecked, so a call does not have to be wrapped in a try, and the compiler does not
 * make every caller decide what to do about the API being down.
 */
public class AnvilException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  /**
   * Creates the exception.
   *
   * @param message what went wrong
   */
  public AnvilException(String message) {
    super(message);
  }

  /**
   * Creates the exception.
   *
   * @param message what went wrong
   * @param cause the underlying failure
   */
  public AnvilException(String message, Throwable cause) {
    super(message, cause);
  }
}
