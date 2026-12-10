package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.types.User;
import java.util.Collections;
import org.junit.jupiter.api.Test;

class GraphQLResponseTest {

  @Test
  void readsAnOperationSResultByNameAndByPath() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\",\"organizations\":[{\"slug\":\"acme\"}]}}");

      GraphQLResponse response = api.client().requestGraphQL("query { currentUser { eid } }", null);

      assertEquals("u1", response.fieldObject("currentUser").get("eid"));
      assertEquals("u1", response.fieldAs("currentUser", User::new).eid());
      assertEquals("acme", response.dig("data", "currentUser", "organizations", 0, "slug"));
      assertEquals(Collections.singleton("currentUser"), response.data().keySet());
      assertTrue(response.body().containsKey("data"));
      assertTrue(response.toJson().startsWith("{\"data\":"), response.toJson());
      assertTrue(response.toString().contains("currentUser"), response.toString());
    }
  }

  @Test
  void readsNothingWhereTheResponseHasNothing() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueJson("{}");

      GraphQLResponse response = api.client().requestGraphQL("query { currentUser { eid } }", null);

      assertEquals(Collections.emptyMap(), response.data());
      assertNull(response.field("currentUser"));
      assertNull(response.fieldObject("currentUser"));
      assertNull(response.fieldAs("currentUser", User::new));
      assertNull(response.dig("data", "currentUser"));
      assertNull(response.dig("data", 0), "an index into an object is not a step");
    }
  }

  @Test
  void readsAFieldThatIsNotAnObjectAsNoObject() throws Exception {
    // generateEtchSignURL returns a bare string
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"generateEtchSignURL\":\"https://app.useanvil.com/etch/abc\"}");

      GraphQLResponse response = api.client().requestGraphQL("mutation { generateEtchSignURL }", null);

      assertNull(response.fieldObject("generateEtchSignURL"));
    }
  }
}
