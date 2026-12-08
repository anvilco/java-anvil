package com.useanvil.anvil;

import java.time.Duration;

/** The Java 11 copy: see the base copy for why this class exists twice. */
final class Transports {

  private Transports() {
  }

  static Transport create(Duration connectTimeout) {
    return new HttpClientTransport(connectTimeout);
  }
}
