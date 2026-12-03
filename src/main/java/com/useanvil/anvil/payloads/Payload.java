package com.useanvil.anvil.payloads;

import com.useanvil.anvil.Json;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A request payload, built field by field.
 *
 * <p>Every field the API documents has a setter, generated from the schema, and they chain:
 *
 * <pre>{@code
 * new FillPdfRequest()
 *     .title("Order 1234")
 *     .data(Map.of("name", "Sally"))
 * }</pre>
 *
 * <p>A payload is a map underneath, so anything the API accepts that this client does not declare
 * yet can still be sent with {@link #set(String, Object)}. Only fields that were set are sent: an
 * unset field is left out of the JSON, not sent as null, since the two mean different things to
 * the API.
 *
 * @param <T> the concrete payload type, so setters chain
 */
public abstract class Payload<T extends Payload<T>> implements Json.JsonWritable {

  private final Map<String, Object> values = new LinkedHashMap<>();

  /** Creates an empty payload. */
  protected Payload() {
  }

  /**
   * Creates a payload holding the given fields.
   *
   * @param values the fields, by the API's name for each
   */
  protected Payload(Map<String, Object> values) {
    if (values != null) {
      this.values.putAll(values);
    }
  }

  /**
   * Sets a field by its API name, including fields this class does not declare.
   *
   * @param key the field's name as the API spells it
   * @param value the value; null sends an explicit null
   * @return this payload
   */
  public T set(String key, Object value) {
    values.put(key, value);
    return self();
  }

  /**
   * Removes a field, so it is left out of the request entirely.
   *
   * @param key the field's name as the API spells it
   * @return this payload
   */
  public T unset(String key) {
    values.remove(key);
    return self();
  }

  /**
   * Reads a field back.
   *
   * @param key the field's name as the API spells it
   * @return the value, or null if it was never set
   */
  public Object get(String key) {
    return values.get(key);
  }

  /**
   * Whether a field has been set, which is not the same as it being non-null.
   *
   * @param key the field's name as the API spells it
   * @return true if it was set, even to null
   */
  public boolean has(String key) {
    return values.containsKey(key);
  }

  /**
   * The fields this payload will send.
   *
   * @return the fields, by the API's name for each
   */
  public Map<String, Object> toMap() {
    return Collections.unmodifiableMap(values);
  }

  /**
   * The fields the API requires in this payload, from the schema.
   *
   * @return the required field names, empty when the API requires none
   */
  public Set<String> required() {
    return Collections.emptySet();
  }

  /**
   * The required fields this payload has not been given.
   *
   * <p>The API is the authority on what a payload needs, and it says so clearly, so the client
   * does not refuse to send an incomplete payload. This is here for a caller who would rather
   * check first.
   *
   * @return the missing field names, empty when nothing is missing
   */
  public Set<String> missing() {
    Set<String> missing = new java.util.LinkedHashSet<>();
    for (String key : required()) {
      if (!values.containsKey(key) || values.get(key) == null) {
        missing.add(key);
      }
    }
    return missing;
  }

  @Override
  public Object toJsonValue() {
    return values;
  }

  /**
   * This payload as the JSON it will be sent as.
   *
   * @return the JSON text
   */
  public String toJson() {
    return Json.write(values);
  }

  @SuppressWarnings("unchecked")
  private T self() {
    return (T) this;
  }

  /**
   * Sets a field, for a generated setter.
   *
   * @param key the API's name for the field
   * @param value the value
   * @return this payload
   */
  protected T put(String key, Object value) {
    return set(key, value);
  }

  /**
   * Adds one element to a list field, creating the list if it is not there yet.
   *
   * @param key the API's name for the field
   * @param value the element to add
   * @return this payload
   */
  @SuppressWarnings("unchecked")
  protected T add(String key, Object value) {
    Object existing = values.get(key);
    // Copied rather than appended to: the caller's list may be immutable
    // (Arrays.asList, List.of) or still in use on their side, and every generated list
    // setter pairs with an adder, so both are on documented paths.
    List<Object> list = existing instanceof List
        ? new java.util.ArrayList<>((List<Object>) existing)
        : new java.util.ArrayList<>();
    list.add(value);
    values.put(key, list);
    return self();
  }

  @Override
  public boolean equals(Object other) {
    if (this == other) {
      return true;
    }
    if (other == null || !getClass().equals(other.getClass())) {
      return false;
    }
    return values.equals(((Payload<?>) other).values);
  }

  @Override
  public int hashCode() {
    return getClass().hashCode() * 31 + values.hashCode();
  }

  @Override
  public String toString() {
    return getClass().getSimpleName() + toJson();
  }
}
