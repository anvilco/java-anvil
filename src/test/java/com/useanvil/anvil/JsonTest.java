package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JsonTest {

  @Test
  void parsesAnObjectKeepingTheApiSOrder() {
    Map<String, Object> parsed = Json.parseObject("{\"b\":1,\"a\":2}");

    assertEquals(Arrays.asList("b", "a"), new java.util.ArrayList<>(parsed.keySet()));
  }

  @Test
  void parsesEveryJsonType() {
    Object parsed = Json.parse(
        "{\"s\":\"x\",\"i\":3,\"f\":1.5,\"t\":true,\"f2\":false,\"n\":null,\"a\":[1,\"two\"],\"o\":{\"k\":\"v\"}}");

    @SuppressWarnings("unchecked")
    Map<String, Object> map = (Map<String, Object>) parsed;
    assertEquals("x", map.get("s"));
    assertEquals(3L, map.get("i"));
    assertEquals(1.5, map.get("f"));
    assertEquals(true, map.get("t"));
    assertEquals(false, map.get("f2"));
    assertNull(map.get("n"));
    assertEquals(Arrays.asList(1L, "two"), map.get("a"));
    assertEquals(java.util.Collections.singletonMap("k", "v"), map.get("o"));
  }

  @Test
  void readsEscapesIncludingUnicode() {
    Map<String, Object> parsed = Json.parseObject("{\"k\":\"a\\\"b\\\\c\\nd\\u00e9\\/e\"}");

    assertEquals("a\"b\\c\nd\u00e9/e", parsed.get("k"));
  }

  @Test
  void writesControlCharactersEscapedAndEverythingElseAsItself() {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("text", "line\none\ttab\u0001 \u00e9 \u4f60\u597d");

    assertEquals("{\"text\":\"line\\none\\ttab\\u0001 \u00e9 \u4f60\u597d\"}", Json.write(value));
  }

  @Test
  void writesCollectionsArraysAndPrimitiveArrays() {
    Map<String, Object> value = new LinkedHashMap<>();
    value.put("list", Arrays.asList(1, 2));
    value.put("array", new Object[] {"a", "b"});
    value.put("ints", new int[] {7, 8});

    assertEquals("{\"list\":[1,2],\"array\":[\"a\",\"b\"],\"ints\":[7,8]}", Json.write(value));
  }

  @Test
  void writesAnEmptyMapAsAnEmptyObject() {
    // An empty payload still has to be sent: see Anvil#requestRest
    assertEquals("{}", Json.write(new LinkedHashMap<String, Object>()));
  }

  @Test
  void writesWhatAJsonWritableTurnsInto() {
    Json.JsonWritable writable = () -> java.util.Collections.singletonMap("url", "https://example.com/a.pdf");

    assertEquals("{\"url\":\"https://example.com/a.pdf\"}", Json.write(writable));
  }

  @Test
  void writesAnUnknownValueAsText() {
    // A UUID, an enum or a java.time value reaches the API as text rather than as an empty object
    assertEquals("\"PENDING\"", Json.write(Status.PENDING));
    assertEquals("\"2026-11-23\"", Json.write(java.time.LocalDate.of(2026, 11, 23)));
  }

  @Test
  void refusesNumbersJsonCannotSay() {
    assertThrows(Json.JsonException.class, () -> Json.write(Double.NaN));
    assertThrows(Json.JsonException.class, () -> Json.write(Double.POSITIVE_INFINITY));
  }

  @ParameterizedTest
  @ValueSource(strings = {
      "{",
      "{\"a\"}",
      "{\"a\":}",
      "[1,]",
      "{\"a\":1} trailing",
      "\"unterminated",
      "nope",
      "{\"a\":\"\\q\"}",
      "-",
  })
  void refusesMalformedJson(String text) {
    Json.JsonException thrown = assertThrows(Json.JsonException.class, () -> Json.parse(text));

    assertTrue(thrown.getMessage().contains("offset"), thrown.getMessage());
  }

  @Test
  void parsesAWholeNumberTooBigForALongAsADouble() {
    assertEquals(1.0e30, Json.parse("1000000000000000000000000000000"));
  }

  @Test
  void treatsANonObjectAsNoObject() {
    assertEquals(0, Json.parseObject("[1,2]").size());
    assertEquals(0, Json.parseObject("  ").size());
    assertEquals(0, Json.parseObject(null).size());
  }

  @Test
  void roundTripsADeeplyNestedBody() {
    String text = "{\"data\":{\"createEtchPacket\":{\"eid\":\"abc\",\"documentGroup\":"
        + "{\"signers\":[{\"eid\":\"s1\"},{\"eid\":\"s2\"}]}}}}";

    assertEquals(text, Json.write(Json.parse(text)));
  }

  @Test
  void readsNestedListsOfObjects() {
    Object parsed = Json.parse("[[{\"a\":1}],[]]");

    @SuppressWarnings("unchecked")
    List<Object> outer = (List<Object>) parsed;
    assertEquals(2, outer.size());
  }

  private enum Status {
    PENDING
  }
}
