package com.useanvil.anvil;

import com.useanvil.anvil.errors.AnvilException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A file to upload, with the filename and content type the API should see.
 *
 * <p>Build one with {@link Anvil#prepareGraphQLFile}. Put it anywhere in a GraphQL operation's
 * variables, e.g. as an Etch file's {@code file}, and the client sends the operation as a
 * multipart request per the
 * <a href="https://github.com/jaydenseric/graphql-multipart-request-spec">GraphQL multipart
 * request spec</a>.
 *
 * <p>A file given as a path or as bytes can be sent again if the request is retried. A file given
 * as a stream can only be read once: a retry of that request refuses to send rather than send an
 * empty file.
 */
public final class UploadWithOptions {

  private final Source source;
  private final String filename;
  private final String mimetype;
  private final AtomicBoolean used = new AtomicBoolean(false);

  // RFC 7231's type/subtype as RFC 7230 tokens, then optional parameters. Parameters are
  // allowed because "text/plain; charset=utf-8" is an ordinary content type, but no control
  // character is, and CR and LF are the ones that would end the part's header block.
  private static final java.util.regex.Pattern MIMETYPE = java.util.regex.Pattern.compile(
      "[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+(?:[ \\t]*;[^\\x00-\\x1F\\x7F]*)?");

  UploadWithOptions(Source source, String filename, String mimetype) {
    // The mimetype goes straight into a multipart part's headers, so a CRLF in it would end
    // the header block and start a second one the caller controls. An app forwarding a browser
    // upload passes the browser's declared type through, so this value is often not its own.
    // Checked here rather than at each prepareGraphQLFile overload: this is the one place all
    // three go through, so nothing can route around it.
    if (mimetype != null && !MIMETYPE.matcher(mimetype).matches()) {
      throw new IllegalArgumentException(
          "mimetype must be a type/subtype such as application/pdf, not " + Json.write(mimetype));
    }
    this.source = source;
    this.filename = filename;
    this.mimetype = mimetype;
  }

  /**
   * The name the API records for the file.
   *
   * @return the filename
   */
  public String filename() {
    return filename;
  }

  /**
   * The content type sent with the file's part.
   *
   * @return the content type, defaulting to {@code application/octet-stream}
   */
  public String mimetype() {
    return mimetype == null || mimetype.isEmpty() ? "application/octet-stream" : mimetype;
  }

  /**
   * How many bytes the file holds, when that is known without reading it.
   *
   * @return the size in bytes, or -1 when it is not known
   */
  public long size() {
    return source.size();
  }

  /**
   * Whether this file can be sent again, which a retried request has to do.
   *
   * @return true for a path or bytes, false for a stream that has already been read
   */
  public boolean canSendAgain() {
    return source.rereadable() || !used.get();
  }

  /**
   * Opens the file's bytes.
   *
   * @return the stream, which the caller closes
   * @throws AnvilException if the file cannot be read, or has already been read and cannot be
   *     read again
   */
  public InputStream open() {
    if (!source.rereadable() && !used.compareAndSet(false, true)) {
      throw new AnvilException(
          "Can't send " + filename + " again because its stream has already been read. To upload a "
              + "file in a request that may be retried, pass a Path or a byte[].");
    }
    try {
      return source.open();
    } catch (IOException e) {
      throw new AnvilException("Could not read " + filename + ": " + e.getMessage(), e);
    }
  }

  @Override
  public String toString() {
    return "UploadWithOptions{filename=" + filename + ", mimetype=" + mimetype() + "}";
  }

  /** Where an upload's bytes come from. */
  interface Source {

    InputStream open() throws IOException;

    /** Whether opening it twice gives the same bytes twice, which a retry needs. */
    boolean rereadable();

    long size();
  }

  static Source fromPath(Path path) {
    return new Source() {
      @Override
      public InputStream open() throws IOException {
        return Files.newInputStream(path);
      }

      @Override
      public boolean rereadable() {
        return true;
      }

      @Override
      public long size() {
        try {
          return Files.size(path);
        } catch (IOException e) {
          return -1;
        }
      }
    };
  }

  static Source fromBytes(byte[] bytes) {
    byte[] copy = bytes.clone();
    return new Source() {
      @Override
      public InputStream open() {
        return new ByteArrayInputStream(copy);
      }

      @Override
      public boolean rereadable() {
        return true;
      }

      @Override
      public long size() {
        return copy.length;
      }
    };
  }

  static Source fromStream(InputStream stream) {
    return new Source() {
      @Override
      public InputStream open() {
        // The multipart body reads the parts through a SequenceInputStream, which closes
        // each one as it moves on. The caller gave us this stream and may still want it,
        // so shield it: dotnet-anvil documents the same, "does not dispose".
        return new java.io.FilterInputStream(stream) {
          @Override
          public void close() {
            // the caller closes their own stream
          }
        };
      }

      @Override
      public boolean rereadable() {
        return false;
      }

      @Override
      public long size() {
        return -1;
      }
    };
  }
}
