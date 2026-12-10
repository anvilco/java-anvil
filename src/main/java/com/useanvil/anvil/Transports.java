package com.useanvil.anvil;

import java.time.Duration;

/**
 * Picks the transport for the runtime.
 *
 * <p>This is the only class the multi-release jar carries twice. The base copy builds the Java 8
 * transport; the copy under {@code META-INF/versions/11} builds the {@code java.net.http} one.
 * Everything else in the library is version neutral and talks to {@link Transport}.
 */
final class Transports {

  private Transports() {
  }

  static Transport create(Duration connectTimeout) {
    return new UrlConnectionTransport(connectTimeout);
  }
}
