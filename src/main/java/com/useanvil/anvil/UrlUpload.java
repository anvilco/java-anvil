package com.useanvil.anvil;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A file the API fetches for itself from a URL, rather than one the client uploads.
 *
 * <p>This is a form of the API's {@code Upload} scalar: put one anywhere a file goes, and Anvil
 * downloads it. The URL has to be reachable from Anvil's servers.
 */
public final class UrlUpload implements Json.JsonWritable {

  private final String url;
  private final String filename;

  /**
   * Creates an upload the API fetches.
   *
   * @param url where the file is
   */
  public UrlUpload(String url) {
    this(url, null);
  }

  /**
   * Creates an upload the API fetches, under a name of your choosing.
   *
   * @param url where the file is
   * @param filename the name the API records, or null to let it take the name from the URL
   */
  public UrlUpload(String url, String filename) {
    if (url == null || url.isEmpty()) {
      throw new IllegalArgumentException("url is required for a URL upload");
    }
    this.url = url;
    this.filename = filename;
  }

  @Override
  public Object toJsonValue() {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("url", url);
    if (filename != null && !filename.isEmpty()) {
      value.put("filename", filename);
    }
    return value;
  }

  @Override
  public String toString() {
    return "UrlUpload{url=" + url + (filename == null ? "" : ", filename=" + filename) + "}";
  }
}
