package com.useanvil.anvil;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A response from the GraphQL API.
 *
 * <p>The typed methods on {@link Anvil} hand back the object an operation returns; this is what
 * {@link Anvil#requestGraphQL} gives, for an operation this client does not wrap.
 *
 * <p>The API answers {@code { "data": { "<operation>": ... } }}, so {@link #data()} is the
 * {@code data} object and {@link #field(String)} reaches into it by operation name.
 */
public final class GraphQLResponse {

  private final int statusCode;
  private final Headers headers;
  private final Map<String, Object> body;

  GraphQLResponse(int statusCode, Headers headers, Map<String, Object> body) {
    this.statusCode = statusCode;
    this.headers = headers;
    this.body = body == null ? Collections.emptyMap() : body;
  }

  /**
   * The HTTP status code. A GraphQL error usually comes with a 200, and is thrown rather than
   * returned, so this is nearly always 200.
   *
   * @return the status code
   */
  public int statusCode() {
    return statusCode;
  }

  /**
   * The response headers, read without caring about case.
   *
   * @return the headers
   */
  public Headers headers() {
    return headers;
  }

  /**
   * The whole response body, which is {@code data} and nothing else once the client has checked
   * for errors.
   *
   * @return the body
   */
  public Map<String, Object> body() {
    return Collections.unmodifiableMap(body);
  }

  /**
   * The {@code data} object.
   *
   * @return the data, or an empty map if the response had none
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> data() {
    Object data = body.get("data");
    return data instanceof Map ? (Map<String, Object>) data : Collections.emptyMap();
  }

  /**
   * One operation's result, by the name the operation has in the schema.
   *
   * @param name the operation name, e.g. {@code createEtchPacket}
   * @return the value, or null if the response did not carry it
   */
  public Object field(String name) {
    return data().get(name);
  }

  /**
   * One operation's result as an object.
   *
   * @param name the operation name
   * @return the object, or null if the response did not carry one
   */
  @SuppressWarnings("unchecked")
  public Map<String, Object> fieldObject(String name) {
    Object value = field(name);
    return value instanceof Map ? (Map<String, Object>) value : null;
  }

  /**
   * One operation's result, built into its type.
   *
   * @param name the operation name
   * @param factory the type's constructor, e.g. {@code EtchPacket::new}
   * @param <T> the type
   * @return the object, or null if the response did not carry one
   */
  public <T> T fieldAs(String name, Function<Map<String, Object>, T> factory) {
    Map<String, Object> value = fieldObject(name);
    return value == null ? null : factory.apply(value);
  }

  /**
   * Reaches into the response body by path. A string step reads an object's field; an integer step
   * reads a list's element.
   *
   * <pre>{@code
   * response.dig("data", "createEtchPacket", "documentGroup", "signers", 0, "eid")
   * }</pre>
   *
   * @param path the field names and list indexes to follow
   * @return the value at the end of the path, or null if any step was missing
   */
  @SuppressWarnings("unchecked")
  public Object dig(Object... path) {
    Object current = body;
    for (Object step : path) {
      if (current instanceof Map && step instanceof String) {
        current = ((Map<String, Object>) current).get(step);
      } else if (current instanceof List && step instanceof Integer) {
        List<Object> list = (List<Object>) current;
        int index = (Integer) step;
        current = index >= 0 && index < list.size() ? list.get(index) : null;
      } else {
        return null;
      }
      if (current == null) {
        return null;
      }
    }
    return current;
  }

  /**
   * The response as JSON, the way the API sent it.
   *
   * @return the JSON text
   */
  public String toJson() {
    return Json.write(body);
  }

  @Override
  public String toString() {
    return "GraphQLResponse{status=" + statusCode + ", data=" + data().keySet() + "}";
  }
}
