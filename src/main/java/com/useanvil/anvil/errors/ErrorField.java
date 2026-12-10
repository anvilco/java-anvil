package com.useanvil.anvil.errors;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One field of a validation error: which property was wrong, and why.
 *
 * <p>The API reports these under an error's {@code fields}, e.g.
 * {@code {"name": "ValidationError", "fields": [{"property": "data", "message": "Required"}]}}.
 */
public final class ErrorField {

  private final String property;
  private final String message;
  private final Map<String, Object> raw;

  /**
   * Creates a field from the API's JSON.
   *
   * @param raw the field object exactly as the API sent it
   */
  public ErrorField(Map<String, Object> raw) {
    this.raw = raw == null ? Collections.emptyMap() : new LinkedHashMap<>(raw);
    this.property = string(this.raw.get("property"));
    this.message = string(this.raw.get("message"));
  }

  private static String string(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  /**
   * The property the API objected to, e.g. {@code data}.
   *
   * @return the property name, or null if the API did not name one
   */
  public String property() {
    return property;
  }

  /**
   * Why the API objected, e.g. {@code Required}.
   *
   * @return the message, or null
   */
  public String message() {
    return message;
  }

  /**
   * The field exactly as the API sent it, including anything this client does not read.
   *
   * @return the raw field
   */
  public Map<String, Object> raw() {
    return Collections.unmodifiableMap(raw);
  }

  @Override
  public String toString() {
    return property != null ? property + ": " + message : String.valueOf(message);
  }
}
