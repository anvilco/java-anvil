package com.useanvil.anvil;

import java.io.IOException;
import java.io.InputStream;

/**
 * A request body the transport can send, and send again if the request is retried.
 *
 * <p>{@link #open()} returns a fresh stream each time rather than one shared stream, so a retry
 * after a 500 resends the whole body instead of a drained one. A body that can only be read once
 * says so by refusing a second {@code open()}.
 */
interface BodySource {

  /** How many bytes {@link #open()} will produce, or -1 when that is not known up front. */
  long length();

  /**
   * A fresh stream over the body.
   *
   * @return the stream, which the caller closes
   * @throws IOException if the body cannot be read
   */
  InputStream open() throws IOException;

  /**
   * A body of JSON, or any other text.
   *
   * @param text the body
   * @return the body source
   */
  static BodySource ofString(String text) {
    byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    return new BodySource() {
      @Override
      public long length() {
        return bytes.length;
      }

      @Override
      public InputStream open() {
        return new java.io.ByteArrayInputStream(bytes);
      }
    };
  }

  /**
   * A body built fresh from a supplier each time it is sent.
   *
   * @param streams supplies a new stream per send
   * @param length the byte count, or -1 when it is not known
   * @return the body source
   */
  static BodySource ofStreams(StreamSupplier streams, long length) {
    return new BodySource() {
      @Override
      public long length() {
        return length;
      }

      @Override
      public InputStream open() throws IOException {
        return streams.get();
      }
    };
  }

  /** Supplies a stream, and may fail doing it. */
  interface StreamSupplier {
    InputStream get() throws IOException;
  }
}
