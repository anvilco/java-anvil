package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HeadersTest {

  @Test
  void readsAHeaderHoweverItWasSpelled() {
    // The API, a proxy in front of it and a mock server do not agree on how to spell a header
    Map<String, List<String>> raw = new LinkedHashMap<>();
    raw.put("X-RateLimit-Limit", Collections.singletonList("10"));
    raw.put("Set-Cookie", Arrays.asList("a=1", "b=2"));
    raw.put(null, Collections.singletonList("ignored"));
    raw.put("No-Value", null);

    Headers headers = Headers.of(raw);

    assertEquals("10", headers.first("x-ratelimit-limit"));
    assertEquals("10", headers.first("X-RATELIMIT-LIMIT"));
    assertEquals(Arrays.asList("a=1", "b=2"), headers.all("set-cookie"));
    assertNull(headers.first("no-value"));
    assertEquals(Collections.emptyList(), headers.all("nothing"));
    assertTrue(headers.toString().contains("x-ratelimit-limit"), headers.toString());
  }

  @Test
  void hasNoHeadersWhenThereWereNone() {
    assertEquals(Headers.empty().asMap(), Headers.of(null).asMap());
    assertEquals(Headers.empty().asMap(), Headers.of(Collections.emptyMap()).asMap());
    assertNull(Headers.empty().first("anything"));
  }
}
