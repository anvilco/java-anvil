package com.useanvil.anvil.errors;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One error the API reported.
 *
 * <p>REST and GraphQL error responses come in several shapes; they are all normalized into these.
 * Each has a {@link #message()}, a {@link #name()}, or both, and keeps whatever else the API said
 * in {@link #raw()}: a GraphQL error's {@code path} and {@code locations}, a REST validation
 * error's {@code fields}.
 */
public final class ResponseError {

  private final String name;
  private final String message;
  private final List<ErrorField> fields;
  private final Map<String, Object> raw;

  /**
   * Creates an error from the API's JSON.
   *
   * @param raw the error object exactly as the API sent it
   */
  public ResponseError(Map<String, Object> raw) {
    this.raw = raw == null ? Collections.emptyMap() : new LinkedHashMap<>(raw);
    this.name = string(this.raw.get("name"));
    this.message = string(this.raw.get("message"));
    this.fields = readFields(this.raw.get("fields"));
  }

  /**
   * Creates an error with a name and a message, for a response the API did not shape itself.
   *
   * @param name the error's name, e.g. the HTTP status text
   * @param message the message
   */
  public ResponseError(String name, String message) {
    this(mapOf(name, message));
  }

  private static Map<String, Object> mapOf(String name, String message) {
    Map<String, Object> map = new LinkedHashMap<>();
    map.put("name", name);
    map.put("message", message);
    return map;
  }

  private static String string(Object value) {
    return value == null ? null : String.valueOf(value);
  }

  @SuppressWarnings("unchecked")
  private static List<ErrorField> readFields(Object value) {
    if (!(value instanceof List)) {
      return Collections.emptyList();
    }
    List<ErrorField> fields = new ArrayList<>();
    for (Object element : (List<Object>) value) {
      if (element instanceof Map) {
        fields.add(new ErrorField((Map<String, Object>) element));
      }
    }
    return Collections.unmodifiableList(fields);
  }

  /**
   * The error's name, e.g. {@code ValidationError}.
   *
   * @return the name, or null if the API did not give one
   */
  public String name() {
    return name;
  }

  /**
   * What went wrong.
   *
   * @return the message, or null if the API did not give one
   */
  public String message() {
    return message;
  }

  /**
   * The properties a validation error objected to.
   *
   * @return the fields, empty when the error names none
   */
  public List<ErrorField> fields() {
    return fields;
  }

  /**
   * The error exactly as the API sent it, including anything this client does not read, such as a
   * GraphQL error's {@code path} and {@code locations}.
   *
   * @return the raw error
   */
  public Map<String, Object> raw() {
    return Collections.unmodifiableMap(raw);
  }

  /**
   * One line describing the error, including any field details, e.g.
   * {@code ValidationError (data: Required)}.
   *
   * @return the description
   */
  public String describe() {
    StringBuilder description = new StringBuilder();
    if (name != null && !name.isEmpty()) {
      description.append(name);
    }
    if (message != null && !message.isEmpty()) {
      if (description.length() > 0) {
        description.append(": ");
      }
      description.append(message);
    }
    if (description.length() == 0) {
      description.append("Unknown Error");
    }
    if (!fields.isEmpty()) {
      StringBuilder details = new StringBuilder();
      for (ErrorField field : fields) {
        if (details.length() > 0) {
          details.append(", ");
        }
        details.append(field);
      }
      description.append(" (").append(details).append(')');
    }
    return description.toString();
  }

  @Override
  public String toString() {
    return describe();
  }
}
