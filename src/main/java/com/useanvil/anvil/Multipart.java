package com.useanvil.anvil;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.SequenceInputStream;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Turns a GraphQL operation carrying files into a multipart request, per the
 * <a href="https://github.com/jaydenseric/graphql-multipart-request-spec">GraphQL multipart
 * request spec</a>: an {@code operations} part with the files replaced by null, a {@code map} part
 * naming where each file goes, and one part per file.
 */
final class Multipart {

  private Multipart() {
  }

  /** An operation with its files pulled out, and where each one belonged. */
  static final class Extracted {

    final Object operation;
    final List<UploadWithOptions> files;
    /** The paths each file sat at, in step with {@link #files}. A file used twice has two. */
    final List<List<String>> paths;

    Extracted(Object operation, List<UploadWithOptions> files, List<List<String>> paths) {
      this.operation = operation;
      this.files = files;
      this.paths = paths;
    }

    boolean hasFiles() {
      return !files.isEmpty();
    }

    /** Every path, flattened, for a test or an error message. */
    List<String> allPaths() {
      List<String> all = new ArrayList<>();
      for (List<String> each : paths) {
        all.addAll(each);
      }
      return all;
    }
  }

  /**
   * Copies an operation with every {@link UploadWithOptions} replaced by null, recording the JSON
   * path each one sat at.
   *
   * <p>The same file put in two places is sent once, as one part named by both paths, which is
   * what the spec's {@code map} is for. Otherwise a packet that reuses a PDF would upload it twice.
   *
   * <p>A file may only appear under a key named {@code file}, which is where every Anvil operation
   * takes one, and what sits under a {@code file} key has to be something the API can read as a
   * file. Both are checked here, because the API rejects either less clearly.
   * {@link Base64Upload} and {@link UrlUpload} are not files in the multipart sense: they travel
   * inside the JSON and are left where they are.
   */
  static Extracted extract(Object operation) {
    // Keyed by identity, in order of first appearance: two uploads built from the same bytes are
    // still two files, but one upload used twice is one part
    Map<UploadWithOptions, List<String>> found = new java.util.LinkedHashMap<>();
    IdentityHashMap<UploadWithOptions, List<String>> byIdentity = new IdentityHashMap<>();
    Object copy = walk(operation, "", null, found, byIdentity, 0);
    return new Extracted(copy, new ArrayList<>(found.keySet()), new ArrayList<>(found.values()));
  }

  /** The deepest an operation's variables may nest before extraction refuses them. */
  private static final int MAX_DEPTH = 1000;

  @SuppressWarnings("unchecked")
  private static Object walk(
      Object value,
      String path,
      String key,
      Map<UploadWithOptions, List<String>> found,
      IdentityHashMap<UploadWithOptions, List<String>> byIdentity,
      int depth) {
    // Capped like Json.parse and Json.write, for the same reason: this recurses once per level
    // of the operation's variables, and variables built from a request body are not always as
    // shallow as the API expects. A StackOverflowError is an Error, so it would pass straight
    // through the IllegalArgumentException a caller catches around this.
    if (depth > MAX_DEPTH) {
      throw new IllegalArgumentException(
          "The operation's variables are nested more than " + MAX_DEPTH + " levels deep");
    }
    if (value instanceof UploadWithOptions) {
      UploadWithOptions upload = (UploadWithOptions) value;
      if (!"file".equals(key)) {
        throw new IllegalArgumentException(
            "Invalid File schema detected: a file can only be uploaded under a `file` key, and this "
                + "one is at " + describe(path) + ". Pass it as the `file` of an EtchFile.");
      }
      List<String> paths = byIdentity.get(upload);
      if (paths == null) {
        paths = new ArrayList<>();
        byIdentity.put(upload, paths);
        found.put(upload, paths);
      }
      paths.add(path);
      return null;
    }
    if (value instanceof Json.JsonWritable) {
      // A payload, or a base64/URL upload: walk what it turns into, so a file nested inside one
      // is still found
      return walk(((Json.JsonWritable) value).toJsonValue(), path, key, found, byIdentity, depth + 1);
    }
    if (value instanceof Map) {
      Map<String, Object> source = (Map<String, Object>) value;
      if ("file".equals(key)) {
        checkFileObject(source, path);
      }
      Map<String, Object> copy = new LinkedHashMap<>();
      for (Map.Entry<String, Object> entry : source.entrySet()) {
        String childPath = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
        copy.put(entry.getKey(), walk(entry.getValue(), childPath, entry.getKey(), found, byIdentity, depth + 1));
      }
      return copy;
    }
    if (value instanceof List) {
      List<Object> source = (List<Object>) value;
      List<Object> copy = new ArrayList<>(source.size());
      for (int i = 0; i < source.size(); i++) {
        // A list under `file` is not a thing the API takes, but keep the key so a file in one
        // is reported against the key its reader would recognize
        copy.add(walk(source.get(i), path + "." + i, key, found, byIdentity, depth + 1));
      }
      return copy;
    }
    if (value instanceof CharSequence && "file".equals(key)) {
      throw new IllegalArgumentException(
          "Invalid File schema detected: `file` at " + describe(path) + " is a string. Pass a file "
              + "with Anvil.prepareGraphQLFile, a Base64Upload, or a UrlUpload for a file at a URL.");
    }
    if (value != null && "file".equals(key)) {
      throw new IllegalArgumentException(
          "Invalid File schema detected: `file` at " + describe(path) + " must be a file from "
              + "Anvil.prepareGraphQLFile, a Base64Upload or a UrlUpload.");
    }
    return value;
  }

  // The two forms of the Upload scalar that travel as JSON. Base64Upload and UrlUpload build
  // these correctly; a caller who assembled the map by hand gets told what is missing.
  private static void checkFileObject(Map<String, Object> file, String path) {
    if (file.containsKey("data")) {
      if (!(file.get("data") instanceof CharSequence)
          || !isText(file.get("filename"))
          || !isText(file.get("mimetype"))) {
        throw new IllegalArgumentException(
            "Invalid File schema detected: a base64 file at " + describe(path)
                + " needs string data, filename and mimetype. Base64Upload builds one for you.");
      }
      return;
    }
    if (file.containsKey("url")) {
      if (!isText(file.get("url"))) {
        throw new IllegalArgumentException(
            "Invalid File schema detected: a URL file at " + describe(path)
                + " needs a string url. UrlUpload builds one for you.");
      }
      return;
    }
    throw new IllegalArgumentException(
        "Invalid File schema detected: `file` at " + describe(path) + " must be a file from "
            + "Anvil.prepareGraphQLFile, a base64 object (data, filename, mimetype) or a url object.");
  }

  private static boolean isText(Object value) {
    return value instanceof CharSequence && ((CharSequence) value).length() > 0;
  }

  private static String describe(String path) {
    return path.isEmpty() ? "the top level" : path;
  }

  /** A multipart body, and the boundary its content type has to name. */
  static final class Body {

    final String boundary;
    final HttpRequest.BodyPublisher publisher;

    Body(String boundary, HttpRequest.BodyPublisher publisher) {
      this.boundary = boundary;
      this.publisher = publisher;
    }

    String contentType() {
      return "multipart/form-data; boundary=" + boundary;
    }
  }

  /**
   * Builds the multipart body. Files are streamed rather than read into memory, and the body is
   * built again from scratch if the request is retried.
   */
  static Body body(String operationsJson, Extracted extracted) {
    String boundary = "anvil-" + UUID.randomUUID().toString().replace("-", "");

    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i < extracted.paths.size(); i++) {
      map.put(String.valueOf(i + 1), extracted.paths.get(i));
    }

    List<byte[]> prelude = new ArrayList<>();
    prelude.add(fieldPart(boundary, "operations", operationsJson));
    prelude.add(fieldPart(boundary, "map", Json.write(map)));

    List<byte[]> fileHeaders = new ArrayList<>();
    for (int i = 0; i < extracted.files.size(); i++) {
      fileHeaders.add(filePartHeader(boundary, String.valueOf(i + 1), extracted.files.get(i)));
    }
    byte[] closing = bytes("--" + boundary + "--\r\n");

    long length = contentLength(prelude, fileHeaders, extracted.files, closing);
    HttpRequest.BodyPublisher streaming = HttpRequest.BodyPublishers.ofInputStream(
        () -> stream(prelude, fileHeaders, extracted.files, closing));
    // A known length lets the request go out with Content-Length rather than chunked, which is
    // what every other Anvil client sends. An upload from a stream has no length to state.
    HttpRequest.BodyPublisher publisher = length < 0
        ? streaming
        : HttpRequest.BodyPublishers.fromPublisher(streaming, length);
    return new Body(boundary, publisher);
  }

  private static long contentLength(
      List<byte[]> prelude, List<byte[]> fileHeaders, List<UploadWithOptions> files, byte[] closing) {
    long total = closing.length;
    for (byte[] part : prelude) {
      total += part.length;
    }
    for (int i = 0; i < files.size(); i++) {
      long size = files.get(i).size();
      if (size < 0) {
        return -1;
      }
      total += fileHeaders.get(i).length + size + 2; // the CRLF after the file's bytes
    }
    return total;
  }

  private static InputStream stream(
      List<byte[]> prelude, List<byte[]> fileHeaders, List<UploadWithOptions> files, byte[] closing) {
    List<InputStream> parts = new ArrayList<>();
    for (byte[] part : prelude) {
      parts.add(new ByteArrayInputStream(part));
    }
    for (int i = 0; i < files.size(); i++) {
      parts.add(new ByteArrayInputStream(fileHeaders.get(i)));
      parts.add(files.get(i).open());
      parts.add(new ByteArrayInputStream(bytes("\r\n")));
    }
    parts.add(new ByteArrayInputStream(closing));
    Enumeration<InputStream> enumeration = Collections.enumeration(parts);
    return new SequenceInputStream(enumeration);
  }

  private static byte[] fieldPart(String boundary, String name, String value) {
    return bytes("--" + boundary + "\r\n"
        + "Content-Disposition: form-data; name=\"" + name + "\"\r\n"
        + "Content-Type: application/json\r\n\r\n"
        + value + "\r\n");
  }

  private static byte[] filePartHeader(String boundary, String name, UploadWithOptions file) {
    String filename = file.filename() == null || file.filename().isEmpty() ? "blob" : file.filename();
    return bytes("--" + boundary + "\r\n"
        + "Content-Disposition: form-data; name=\"" + name + "\"; filename=\"" + escape(filename) + "\"\r\n"
        + "Content-Type: " + file.mimetype() + "\r\n\r\n");
  }

  // A quote or a newline in a filename would break the part's headers
  private static String escape(String filename) {
    return filename.replace("\\", "\\\\").replace("\"", "\\\"").replace("\r", "").replace("\n", "");
  }

  private static byte[] bytes(String value) {
    return value.getBytes(StandardCharsets.UTF_8);
  }
}
