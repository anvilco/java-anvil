package com.useanvil.anvil.types;

import com.useanvil.anvil.Json;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * An object the API returned.
 *
 * <p>Every field the schema declares has a typed getter, generated from it. Anything the API sent
 * that this client does not know about is still in {@link #raw()}, so a new API field is reachable
 * without a client release, and a custom {@code responseQuery} that selects fields this class does
 * not declare still returns all of them: reach those with {@link #get(String)} and
 * {@link #dig(Object...)}.
 *
 * <p>A field the response query did not select reads as null. That is the same as a field the API
 * returned as null, which is deliberate: a client cannot tell them apart, and pretending otherwise
 * would mean two kinds of absent.
 */
public abstract class AnvilObject {

  private final Map<String, Object> raw;

  /**
   * Wraps an object the API returned.
   *
   * @param raw the object exactly as the API sent it
   */
  protected AnvilObject(Map<String, Object> raw) {
    this.raw = raw == null ? Collections.emptyMap() : raw;
  }

  /**
   * The object exactly as the API returned it, including fields this client does not declare.
   *
   * @return the raw object
   */
  public Map<String, Object> raw() {
    return Collections.unmodifiableMap(raw);
  }

  /**
   * Reads a field by its API name, including fields this class does not declare.
   *
   * @param key the field's name as the API spells it, e.g. {@code webhookURL}
   * @return the value, or null
   */
  public Object get(String key) {
    return raw.get(key);
  }

  /**
   * Reaches into a field the way {@link #get(String)} does, and on down the path. A string step
   * reads an object's field; an integer step reads a list's element.
   *
   * <pre>{@code
   * packet.dig("documentGroup", "signers", 0, "eid")
   * }</pre>
   *
   * @param path the field names and list indexes to follow
   * @return the value at the end of the path, or null if any step was missing
   */
  public Object dig(Object... path) {
    Object current = raw;
    for (Object step : path) {
      current = step(current, step);
      if (current == null) {
        return null;
      }
    }
    return current;
  }

  @SuppressWarnings("unchecked")
  private static Object step(Object current, Object key) {
    if (current instanceof AnvilObject) {
      current = ((AnvilObject) current).raw;
    }
    if (current instanceof Map && key instanceof String) {
      return ((Map<String, Object>) current).get(key);
    }
    if (current instanceof List && key instanceof Integer) {
      List<Object> list = (List<Object>) current;
      int index = (Integer) key;
      return index >= 0 && index < list.size() ? list.get(index) : null;
    }
    return null;
  }

  /**
   * This object as JSON, the way the API sent it.
   *
   * @return the JSON text
   */
  public String toJson() {
    return Json.write(raw);
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (other == null || !getClass().equals(other.getClass())) {
      return false;
    }
    return raw.equals(((AnvilObject) other).raw);
  }

  @Override
  public int hashCode() {
    return getClass().hashCode() * 31 + raw.hashCode();
  }

  /**
   * The class name and the fields the API actually sent, so a response reads in a log or a
   * debugger without being the whole JSON document.
   *
   * @return the description
   */
  @Override
  public String toString() {
    StringBuilder out = new StringBuilder(getClass().getSimpleName()).append('{');
    boolean first = true;
    for (Map.Entry<String, Object> entry : raw.entrySet()) {
      if (entry.getValue() == null) {
        continue;
      }
      if (!first) {
        out.append(", ");
      }
      first = false;
      out.append(entry.getKey()).append('=').append(summarize(entry.getValue()));
    }
    return out.append('}').toString();
  }

  private static String summarize(Object value) {
    if (value instanceof Map) {
      return "{" + ((Map<?, ?>) value).size() + " fields}";
    }
    if (value instanceof List) {
      return "[" + ((List<?>) value).size() + " items]";
    }
    return String.valueOf(value);
  }

  // ---------------------------------------------------------------------
  // What the generated getters are built from. These are not part of the
  // public API's shape; they exist so a generated getter is one line.

  /**
   * Reads a string field.
   *
   * @param key the API's name for the field
   * @return the value, or null
   */
  protected String getString(String key) {
    Object value = raw.get(key);
    return value == null ? null : String.valueOf(value);
  }

  /**
   * Reads a boolean field.
   *
   * @param key the API's name for the field
   * @return the value, or null when the field was not selected or was null
   */
  protected Boolean getBoolean(String key) {
    Object value = raw.get(key);
    if (value instanceof Boolean) {
      return (Boolean) value;
    }
    return value == null ? null : Boolean.valueOf(String.valueOf(value));
  }

  /**
   * Reads an integer field.
   *
   * @param key the API's name for the field
   * @return the value, or null
   */
  protected Long getLong(String key) {
    Object value = raw.get(key);
    if (value instanceof Number) {
      return ((Number) value).longValue();
    }
    if (value == null) {
      return null;
    }
    try {
      return Long.valueOf(String.valueOf(value));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /**
   * Reads a floating point field.
   *
   * @param key the API's name for the field
   * @return the value, or null
   */
  protected Double getDouble(String key) {
    Object value = raw.get(key);
    if (value instanceof Number) {
      return ((Number) value).doubleValue();
    }
    if (value == null) {
      return null;
    }
    try {
      return Double.valueOf(String.valueOf(value));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  /**
   * Reads a timestamp field.
   *
   * @param key the API's name for the field
   * @return the value, or null when the field was absent or is not a timestamp the JDK can read.
   *     The text is always in {@link #get(String)} either way.
   */
  protected OffsetDateTime getDateTime(String key) {
    Object value = raw.get(key);
    if (value == null) {
      return null;
    }
    try {
      return OffsetDateTime.parse(String.valueOf(value));
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /**
   * Reads a list field whose elements need converting, element by element.
   *
   * <p>{@link #getList(String)} hands back the parsed JSON as it stands, which is right when the
   * elements are already the type the getter promises, as for a list of strings. It is wrong for
   * a list the schema types as timestamps or as floats: the JSON holds text and whole numbers,
   * so the cast would only fail later, in the caller's own loop, as a {@code ClassCastException}
   * against a type they never named.
   *
   * @param key the API's name for the field
   * @param convert turns one raw element into the type the getter promises, or null
   * @param <T> the element type
   * @return the elements, unmodifiable, with the ones that would not convert left out. Empty when
   *     the field was absent or is not a list.
   */
  protected <T> List<T> getConvertedList(String key, Function<Object, T> convert) {
    Object value = raw.get(key);
    if (!(value instanceof List)) {
      return Collections.emptyList();
    }
    List<T> converted = new ArrayList<>();
    for (Object element : (List<?>) value) {
      T item = element == null ? null : convert.apply(element);
      if (item != null) {
        converted.add(item);
      }
    }
    return Collections.unmodifiableList(converted);
  }

  /**
   * Reads a list of timestamps.
   *
   * @param key the API's name for the field
   * @return the timestamps, with any element the JDK cannot read left out
   */
  protected List<OffsetDateTime> getDateTimeList(String key) {
    return getConvertedList(key, element -> {
      try {
        return OffsetDateTime.parse(String.valueOf(element));
      } catch (DateTimeParseException e) {
        return null;
      }
    });
  }

  /**
   * Reads a list of floating point numbers.
   *
   * @param key the API's name for the field
   * @return the numbers, with any element that is not one left out
   */
  protected List<Double> getDoubleList(String key) {
    return getConvertedList(key, element -> element instanceof Number ? ((Number) element).doubleValue() : null);
  }

  /**
   * Reads a list of whole numbers.
   *
   * @param key the API's name for the field
   * @return the numbers, with any element that is not one left out
   */
  protected List<Long> getLongList(String key) {
    return getConvertedList(key, element -> element instanceof Number ? ((Number) element).longValue() : null);
  }

  /**
   * Reads a nested object field, building it with its own type.
   *
   * @param key the API's name for the field
   * @param factory the nested type's constructor
   * @param <T> the nested type
   * @return the nested object, or null
   */
  @SuppressWarnings("unchecked")
  protected <T> T getObject(String key, Function<Map<String, Object>, T> factory) {
    Object value = raw.get(key);
    if (!(value instanceof Map)) {
      return null;
    }
    return factory.apply((Map<String, Object>) value);
  }

  /**
   * Reads a list of nested objects, building each with its own type.
   *
   * @param key the API's name for the field
   * @param factory the nested type's constructor
   * @param <T> the nested type
   * @return the list, empty when the field was absent. A list the API sent as null reads as empty
   *     too: there is nothing a caller can do differently about the two.
   */
  @SuppressWarnings("unchecked")
  protected <T> List<T> getObjectList(String key, Function<Map<String, Object>, T> factory) {
    Object value = raw.get(key);
    if (!(value instanceof List)) {
      return Collections.emptyList();
    }
    List<T> built = new ArrayList<>();
    for (Object element : (List<Object>) value) {
      built.add(element instanceof Map ? factory.apply((Map<String, Object>) element) : null);
    }
    return Collections.unmodifiableList(built);
  }

  /**
   * Reads a list of scalars.
   *
   * @param key the API's name for the field
   * @param <T> the element type
   * @return the list, empty when the field was absent
   */
  @SuppressWarnings("unchecked")
  protected <T> List<T> getList(String key) {
    Object value = raw.get(key);
    if (!(value instanceof List)) {
      return Collections.emptyList();
    }
    return Collections.unmodifiableList(new ArrayList<>((List<T>) value));
  }

  /**
   * Reads a field the schema types as {@code JSON}, which can be anything.
   *
   * @param key the API's name for the field
   * @return the value, or null
   */
  protected Object getJson(String key) {
    return raw.get(key);
  }

  /**
   * Reads a field the schema types as an object of unknown shape.
   *
   * @param key the API's name for the field
   * @return the value as a map, or null
   */
  @SuppressWarnings("unchecked")
  protected Map<String, Object> getMap(String key) {
    Object value = raw.get(key);
    return value instanceof Map ? Collections.unmodifiableMap((Map<String, Object>) value) : null;
  }

  /**
   * An empty object of a type, for a test or a default.
   *
   * @return an empty map
   */
  protected static Map<String, Object> emptyRaw() {
    return new LinkedHashMap<>();
  }
}
