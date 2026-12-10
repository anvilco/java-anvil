package com.useanvil.anvil;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A file uploaded as base64 inside the GraphQL variables, rather than as a multipart part.
 *
 * <p>The API accepts this form of its {@code Upload} scalar wherever it accepts a file. It costs
 * about a third more bytes on the wire than a multipart upload, so prefer
 * {@link Anvil#prepareGraphQLFile} for anything large; this is the simpler thing to build when
 * the bytes are already in memory, and the only one that survives a request being retried
 * without re-reading anything.
 */
public final class Base64Upload implements Json.JsonWritable {

  private final String data;
  private final String filename;
  private final String mimetype;

  /**
   * Creates an upload from already encoded base64.
   *
   * @param base64Data the file's bytes, base64 encoded
   * @param filename the name the API records
   * @param mimetype the file's content type, e.g. {@code application/pdf}
   */
  public Base64Upload(String base64Data, String filename, String mimetype) {
    if (base64Data == null) {
      throw new IllegalArgumentException("base64Data is required");
    }
    if (filename == null || filename.isEmpty()) {
      throw new IllegalArgumentException("filename is required for a base64 upload");
    }
    if (mimetype == null || mimetype.isEmpty()) {
      throw new IllegalArgumentException("mimetype is required for a base64 upload");
    }
    this.data = base64Data;
    this.filename = filename;
    this.mimetype = mimetype;
  }

  /**
   * Creates an upload from bytes, encoding them.
   *
   * @param bytes the file's bytes
   * @param filename the name the API records
   * @param mimetype the file's content type
   * @return the upload
   */
  public static Base64Upload fromBytes(byte[] bytes, String filename, String mimetype) {
    return new Base64Upload(Base64.getEncoder().encodeToString(bytes), filename, mimetype);
  }

  /**
   * Creates an upload from a file on disk, reading and encoding it.
   *
   * @param path the file
   * @param mimetype the file's content type
   * @return the upload
   */
  public static Base64Upload fromPath(Path path, String mimetype) {
    try {
      return fromBytes(Files.readAllBytes(path), path.getFileName().toString(), mimetype);
    } catch (java.io.IOException e) {
      throw new com.useanvil.anvil.errors.AnvilException("Could not read " + path + ": " + e.getMessage(), e);
    }
  }

  /**
   * Creates an upload from text, encoding it as UTF-8.
   *
   * @param text the file's contents
   * @param filename the name the API records
   * @param mimetype the file's content type, e.g. {@code text/html}
   * @return the upload
   */
  public static Base64Upload fromText(String text, String filename, String mimetype) {
    return fromBytes(text.getBytes(StandardCharsets.UTF_8), filename, mimetype);
  }

  @Override
  public Object toJsonValue() {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("data", data);
    value.put("filename", filename);
    value.put("mimetype", mimetype);
    return value;
  }

  @Override
  public String toString() {
    return "Base64Upload{filename=" + filename + ", mimetype=" + mimetype + ", bytes=" + data.length() + "}";
  }
}
