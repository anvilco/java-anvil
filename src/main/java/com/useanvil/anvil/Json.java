package com.useanvil.anvil;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads and writes the JSON the API speaks.
 *
 * <p>The JDK ships no JSON parser, and a client library that depends on one forces its version on
 * every consumer. This is the whole of java-anvil's JSON: RFC 8259, parsed into {@link Map},
 * {@link List}, {@link String}, {@link Double} or {@link Long}, {@link Boolean} and {@code null},
 * and written back from the same plus any {@link Number}, {@link Collection} or array.
 *
 * <p>Objects keep the order the API sent them in, so a parsed and re-written body reads the same.
 */
public final class Json {

  private Json() {
  }

  /**
   * Parses a JSON document.
   *
   * @param text the document
   * @return a {@link Map}, {@link List}, {@link String}, {@link Number}, {@link Boolean} or null
   * @throws JsonException if the text is not one well-formed JSON value
   */
  public static Object parse(String text) {
    if (text == null) {
      throw new JsonException("Cannot parse null as JSON");
    }
    Parser parser = new Parser(text);
    Object value = parser.readValue();
    parser.skipWhitespace();
    if (!parser.atEnd()) {
      throw new JsonException("Unexpected trailing content at offset " + parser.index);
    }
    return value;
  }

  /**
   * Parses a JSON document expected to be an object.
   *
   * @param text the document
   * @return the object as a map, or an empty map when the text is null, blank or not an object
   */
  @SuppressWarnings("unchecked")
  public static Map<String, Object> parseObject(String text) {
    if (text == null || text.trim().isEmpty()) {
      return new LinkedHashMap<>();
    }
    Object value = parse(text);
    return value instanceof Map ? (Map<String, Object>) value : new LinkedHashMap<>();
  }

  /** The deepest a value may nest before {@link #write} refuses it, as for reading. */
  private static final int MAX_WRITE_DEPTH = 255;

  /**
   * Writes a value as JSON.
   *
   * @param value a map, collection, array, number, boolean, string or null. Anything else is
   *     written as its {@code toString()}, so a value object reaches the API as text rather than
   *     as an empty object.
   * @return the JSON text
   */
  public static String write(Object value) {
    StringBuilder out = new StringBuilder();
    writeValue(value, out, 0);
    return out.toString();
  }

  // The same cap the parser applies, for the same reason: writing recurses once per level,
  // so without it a deeply nested value, or one that contains itself, throws StackOverflowError
  // rather than a JsonException a caller can catch. A value this deep is a bug in the caller's
  // data, not something the API would accept.
  private static void writeValue(Object value, StringBuilder out, int depth) {
    if (depth > MAX_WRITE_DEPTH) {
      throw new JsonException("Cannot write a value nested more than " + MAX_WRITE_DEPTH + " levels deep");
    }
    if (value == null) {
      out.append("null");
    } else if (value instanceof JsonWritable) {
      writeValue(((JsonWritable) value).toJsonValue(), out, depth + 1);
    } else if (value instanceof Map) {
      writeObject((Map<?, ?>) value, out, depth);
    } else if (value instanceof Collection) {
      writeArray((Collection<?>) value, out, depth);
    } else if (value instanceof Object[]) {
      writeArray(java.util.Arrays.asList((Object[]) value), out, depth);
    } else if (value instanceof Boolean) {
      out.append(value);
    } else if (value instanceof Number) {
      writeNumber((Number) value, out);
    } else if (value instanceof CharSequence || value instanceof Character) {
      writeString(value.toString(), out);
    } else if (value.getClass().isArray()) {
      writePrimitiveArray(value, out, depth);
    } else {
      writeString(value.toString(), out);
    }
  }

  private static void writeNumber(Number number, StringBuilder out) {
    double d = number.doubleValue();
    if (Double.isNaN(d) || Double.isInfinite(d)) {
      // JSON has no way to say these, and the API would reject the body anyway
      throw new JsonException("Cannot write " + number + " as JSON");
    }
    out.append(number);
  }

  private static void writePrimitiveArray(Object array, StringBuilder out, int depth) {
    int length = java.lang.reflect.Array.getLength(array);
    out.append('[');
    for (int i = 0; i < length; i++) {
      if (i > 0) {
        out.append(',');
      }
      writeValue(java.lang.reflect.Array.get(array, i), out, depth + 1);
    }
    out.append(']');
  }

  private static void writeObject(Map<?, ?> map, StringBuilder out, int depth) {
    out.append('{');
    boolean first = true;
    for (Map.Entry<?, ?> entry : map.entrySet()) {
      if (!first) {
        out.append(',');
      }
      first = false;
      writeString(String.valueOf(entry.getKey()), out);
      out.append(':');
      writeValue(entry.getValue(), out, depth + 1);
    }
    out.append('}');
  }

  private static void writeArray(Collection<?> values, StringBuilder out, int depth) {
    out.append('[');
    boolean first = true;
    for (Object value : values) {
      if (!first) {
        out.append(',');
      }
      first = false;
      writeValue(value, out, depth + 1);
    }
    out.append(']');
  }

  private static void writeString(String value, StringBuilder out) {
    out.append('"');
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '"':
          out.append("\\\"");
          break;
        case '\\':
          out.append("\\\\");
          break;
        case '\n':
          out.append("\\n");
          break;
        case '\r':
          out.append("\\r");
          break;
        case '\t':
          out.append("\\t");
          break;
        case '\b':
          out.append("\\b");
          break;
        case '\f':
          out.append("\\f");
          break;
        default:
          // Control characters must be escaped; everything else, including every
          // non-ASCII character, is sent as itself in the UTF-8 body
          if (c < 0x20) {
            out.append(String.format("\\u%04x", (int) c));
          } else {
            out.append(c);
          }
          break;
      }
    }
    out.append('"');
  }

  /**
   * Something that knows how to turn itself into a value {@link Json#write} understands. The
   * payload types implement it so a payload can be passed straight to a request.
   */
  public interface JsonWritable {

    /**
     * This value as a map, collection, number, boolean, string or null.
     *
     * @return the value to write
     */
    Object toJsonValue();
  }

  /** Thrown when JSON cannot be parsed or written. */
  public static class JsonException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what went wrong
     */
    public JsonException(String message) {
      super(message);
    }
  }

  /** A recursive descent parser over one JSON document. */
  private static final class Parser {

    // The parser recurses once per level of nesting, so without a cap deep input throws
    // StackOverflowError. That is an Error, not a JsonException, so it goes straight past
    // every catch a caller writes around this client.
    //
    // 255, the limit Gson uses: a cap only works if the counter is reached before the stack
    // runs out, and 1000 is not reliably reached on a small thread stack.
    private static final int MAX_DEPTH = 255;

    private final String text;
    private int index;
    private int depth;

    Parser(String text) {
      this.text = text;
    }

    boolean atEnd() {
      return index >= text.length();
    }

    void skipWhitespace() {
      while (index < text.length()) {
        char c = text.charAt(index);
        if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
          index++;
        } else {
          return;
        }
      }
    }

    Object readValue() {
      skipWhitespace();
      if (atEnd()) {
        throw error("Unexpected end of JSON");
      }
      char c = text.charAt(index);
      switch (c) {
        case '{':
        case '[':
          if (++depth > MAX_DEPTH) {
            throw error("JSON is nested more than " + MAX_DEPTH + " levels deep");
          }
          try {
            return c == '{' ? readObject() : readArray();
          } finally {
            depth--;
          }
        case '"':
          return readString();
        case 't':
          expect("true");
          return Boolean.TRUE;
        case 'f':
          expect("false");
          return Boolean.FALSE;
        case 'n':
          expect("null");
          return null;
        default:
          return readNumber();
      }
    }

    private Map<String, Object> readObject() {
      Map<String, Object> map = new LinkedHashMap<>();
      index++;
      skipWhitespace();
      if (peek() == '}') {
        index++;
        return map;
      }
      while (true) {
        skipWhitespace();
        if (peek() != '"') {
          throw error("Expected a string key");
        }
        String key = readString();
        skipWhitespace();
        if (peek() != ':') {
          throw error("Expected ':' after a key");
        }
        index++;
        map.put(key, readValue());
        skipWhitespace();
        char c = peek();
        index++;
        if (c == '}') {
          return map;
        }
        if (c != ',') {
          throw error("Expected ',' or '}' in an object");
        }
      }
    }

    private List<Object> readArray() {
      List<Object> list = new ArrayList<>();
      index++;
      skipWhitespace();
      if (peek() == ']') {
        index++;
        return list;
      }
      while (true) {
        list.add(readValue());
        skipWhitespace();
        char c = peek();
        index++;
        if (c == ']') {
          return list;
        }
        if (c != ',') {
          throw error("Expected ',' or ']' in an array");
        }
      }
    }

    private String readString() {
      index++;
      StringBuilder out = new StringBuilder();
      while (true) {
        if (atEnd()) {
          throw error("Unterminated string");
        }
        char c = text.charAt(index++);
        if (c == '"') {
          return out.toString();
        }
        if (c != '\\') {
          if (c < 0x20) {
            throw error("Unescaped control character in a string");
          }
          out.append(c);
          continue;
        }
        if (atEnd()) {
          throw error("Unterminated escape");
        }
        char escaped = text.charAt(index++);
        switch (escaped) {
          case '"':
          case '\\':
          case '/':
            out.append(escaped);
            break;
          case 'n':
            out.append('\n');
            break;
          case 'r':
            out.append('\r');
            break;
          case 't':
            out.append('\t');
            break;
          case 'b':
            out.append('\b');
            break;
          case 'f':
            out.append('\f');
            break;
          case 'u':
            if (index + 4 > text.length()) {
              throw error("Truncated \\u escape");
            }
            // Checked digit by digit rather than handed to Integer.parseInt, which accepts a
            // leading + or -, so \\u+041 and \\u-001 would both be read as escapes
            for (int offset = 0; offset < 4; offset++) {
              if (Character.digit(text.charAt(index + offset), 16) < 0) {
                throw error("Invalid \\u escape");
              }
            }
            out.append((char) Integer.parseInt(text.substring(index, index + 4), 16));
            index += 4;
            break;
          default:
            throw error("Invalid escape \\" + escaped);
        }
      }
    }

    private Object readNumber() {
      int start = index;
      if (peek() == '-') {
        index++;
      }
      while (!atEnd() && isNumberChar(text.charAt(index))) {
        index++;
      }
      String literal = text.substring(start, index);
      if (literal.isEmpty() || "-".equals(literal)) {
        throw error("Expected a value");
      }
      boolean fractional = literal.indexOf('.') >= 0 || literal.indexOf('e') >= 0 || literal.indexOf('E') >= 0;
      try {
        if (fractional) {
          return finite(literal, Double.valueOf(literal));
        }
        return Long.valueOf(literal);
      } catch (NumberFormatException e) {
        // A whole number too big for a long still has a value worth keeping
        try {
          return finite(literal, Double.valueOf(literal));
        } catch (NumberFormatException ignored) {
          throw error("Invalid number " + literal);
        }
      }
    }

    // An exponent past Double's range reads as Infinity, which write() refuses to emit. Parsing
    // it would leave a response that came back fine but cannot be turned back into JSON, so a
    // GraphQLResponse.toJson() on it would throw. Refused here, where the offset is still known.
    private double finite(String literal, double parsed) {
      if (Double.isInfinite(parsed)) {
        throw error("Number out of range: " + literal);
      }
      return parsed;
    }

    private static boolean isNumberChar(char c) {
      return (c >= '0' && c <= '9') || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-';
    }

    private char peek() {
      if (atEnd()) {
        throw error("Unexpected end of JSON");
      }
      return text.charAt(index);
    }

    private void expect(String literal) {
      if (!text.startsWith(literal, index)) {
        throw error("Expected " + literal);
      }
      index += literal.length();
    }

    private JsonException error(String message) {
      return new JsonException(message + " at offset " + index);
    }
  }
}
