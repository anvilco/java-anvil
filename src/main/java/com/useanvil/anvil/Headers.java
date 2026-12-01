package com.useanvil.anvil;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * A response's headers, read without caring about case.
 *
 * <p>HTTP header names are case insensitive, and the API, a proxy in front of it and a mock server
 * in a test do not agree on how to spell {@code X-RateLimit-Limit}. Every name is lowercased on
 * the way in, so {@link #first} finds a header however it was sent.
 */
public final class Headers {

  private static final Headers EMPTY = new Headers(Collections.emptyMap());

  private final Map<String, List<String>> values;

  private Headers(Map<String, List<String>> values) {
    this.values = values;
  }

  /**
   * Headers with nothing in them.
   *
   * @return the empty headers
   */
  public static Headers empty() {
    return EMPTY;
  }

  /**
   * Reads a map of headers, lowercasing the names.
   *
   * @param raw the headers as the HTTP client reported them
   * @return the headers
   */
  public static Headers of(Map<String, List<String>> raw) {
    if (raw == null || raw.isEmpty()) {
      return EMPTY;
    }
    Map<String, List<String>> lowered = new TreeMap<>();
    for (Map.Entry<String, List<String>> entry : raw.entrySet()) {
      if (entry.getKey() == null) {
        continue;
      }
      lowered.put(
          entry.getKey().toLowerCase(Locale.ROOT),
          entry.getValue() == null ? Collections.emptyList() : Collections.unmodifiableList(entry.getValue()));
    }
    return new Headers(Collections.unmodifiableMap(lowered));
  }

  /**
   * The first value of a header.
   *
   * @param name the header name, in any case
   * @return the value, or null if the response had no such header
   */
  public String first(String name) {
    List<String> found = values.get(name.toLowerCase(Locale.ROOT));
    return found == null || found.isEmpty() ? null : found.get(0);
  }

  /**
   * Every value of a header.
   *
   * @param name the header name, in any case
   * @return the values, empty if the response had no such header
   */
  public List<String> all(String name) {
    List<String> found = values.get(name.toLowerCase(Locale.ROOT));
    return found == null ? Collections.emptyList() : found;
  }

  /**
   * Every header, by its lowercased name.
   *
   * @return the headers
   */
  public Map<String, List<String>> asMap() {
    return values;
  }

  @Override
  public String toString() {
    return values.toString();
  }
}
