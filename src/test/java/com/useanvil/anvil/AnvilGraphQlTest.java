package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.graphql.Mutations;
import com.useanvil.anvil.graphql.Operations;
import com.useanvil.anvil.graphql.Queries;
import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import com.useanvil.anvil.payloads.ForgeSubmitArgs;
import com.useanvil.anvil.types.EtchPacket;
import com.useanvil.anvil.types.Submission;
import com.useanvil.anvil.types.User;
import java.util.Collections;
import java.util.Map;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.Test;

class AnvilGraphQlTest {

  @Test
  void createsAnEtchPacketWithTheClientSMutation() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\",\"status\":\"sent\"}}");

      EtchPacket packet = api.client().createEtchPacket(new CreateEtchPacketArgs()
          .name("Onboarding")
          .isTest(true)
          .addFile(new EtchFile().id("f1").castEid("cast1")));

      assertEquals("packet1", packet.eid());
      assertEquals("sent", packet.status());

      RecordedRequest request = api.server().takeRequest();
      assertEquals("/graphql", request.getPath());
      assertEquals("application/json", request.getHeader("Content-Type"));
      assertEquals(Mutations.createEtchPacket(null), Json.parseObject(request.getBody().readUtf8()).get("query"));
    }
  }

  @Test
  void sendsEveryArgumentTheMutationDeclares() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs().name("Onboarding").isTest(true));

      @SuppressWarnings("unchecked")
      Map<String, Object> variables = (Map<String, Object>) sentOperation(api).get("variables");
      assertEquals("Onboarding", variables.get("name"));
      assertEquals(true, variables.get("isTest"));
    }
  }

  @Test
  void selectsTheFieldsAResponseQueryAsksFor() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(new CreateEtchPacketArgs().name("x"), "{ eid }", null);

      assertTrue(String.valueOf(sentOperation(api).get("query")).contains("{ eid }"));
    }
  }

  @Test
  void sendsYourOwnMutationWhenYouGiveOne() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"createEtchPacket\":{\"eid\":\"packet1\"}}");

      api.client().createEtchPacket(
          Collections.singletonMap("name", "x"), null, "mutation Mine { createEtchPacket { eid } }");

      assertEquals("mutation Mine { createEtchPacket { eid } }", sentOperation(api).get("query"));
    }
  }

  @Test
  void fetchesAnEtchPacketByEid() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"etchPacket\":{\"eid\":\"packet1\",\"documentGroup\":"
          + "{\"signers\":[{\"eid\":\"s1\",\"name\":\"Sally\"}]}}}");

      EtchPacket packet = api.client().getEtchPacket("packet1");

      assertEquals("packet1", packet.eid());
      assertEquals("Sally", packet.signers().get(0).name());

      Map<String, Object> sent = sentOperation(api);
      assertEquals(Queries.etchPacket(null), sent.get("query"));
      @SuppressWarnings("unchecked")
      Map<String, Object> variables = (Map<String, Object>) sent.get("variables");
      assertEquals("packet1", variables.get("eid"));
    }
  }

  @Test
  void generatesASignUrlAndUnwrapsTheString() throws Exception {
    // The mutation returns a bare string, so the client hands back the URL rather than an object
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"generateEtchSignURL\":\"https://app.useanvil.com/etch/abc\"}");

      String url = api.client().generateEtchSignUrl("signer1", "user-42");

      assertEquals("https://app.useanvil.com/etch/abc", url);
      @SuppressWarnings("unchecked")
      Map<String, Object> variables = (Map<String, Object>) sentOperation(api).get("variables");
      assertEquals("signer1", variables.get("signerEid"));
      assertEquals("user-42", variables.get("clientUserId"));
    }
  }

  @Test
  void submitsToAWebform() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"forgeSubmit\":{\"eid\":\"sub1\",\"status\":\"completed\","
          + "\"weldData\":{\"eid\":\"wd1\"}}}");

      Submission submission = api.client().forgeSubmit(new ForgeSubmitArgs()
          .forgeEid("forge1")
          .payload(Collections.singletonMap("name", "Sally")));

      assertEquals("sub1", submission.eid());
      assertEquals("wd1", submission.weldData().eid());
      assertEquals(Mutations.forgeSubmit(null), sentOperation(api).get("query"));
    }
  }

  @Test
  void removesWeldData() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"removeWeldData\":true}");

      assertTrue(api.client().removeWeldData("wd1"));
      assertEquals(Mutations.removeWeldData(), sentOperation(api).get("query"));
    }
  }

  @Test
  void reportsWeldDataThatWasNotRemoved() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"removeWeldData\":false}");

      assertFalse(api.client().removeWeldData("wd1"));
    }
  }

  @Test
  void fetchesTheCurrentUserAndTheirOrganizations() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\",\"name\":\"Sally\",\"organizations\":"
          + "[{\"eid\":\"o1\",\"slug\":\"acme\"}]}}");

      User user = api.client().getCurrentUser();

      assertEquals("u1", user.eid());
      assertEquals("acme", user.organizations().get(0).slug());
      assertEquals(Queries.currentUser(null), sentOperation(api).get("query"));
    }
  }

  @Test
  void sendsVariablesEvenWhenThereAreNone() throws Exception {
    // The API reads `variables` off the body; leaving it out makes a missing variable look like a
    // malformed request
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"currentUser\":{\"eid\":\"u1\"}}");

      api.client().getCurrentUser();

      assertEquals(Collections.emptyMap(), sentOperation(api).get("variables"));
    }
  }

  @Test
  void sendsAnyOperationTheApiTakes() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"weld\":{\"eid\":\"w1\"}}");

      GraphQLResponse response = api.client().requestGraphQL(
          "query Weld($eid: String!) { weld(eid: $eid) { eid } }",
          Collections.singletonMap("eid", "w1"));

      assertEquals("w1", response.dig("data", "weld", "eid"));
      assertEquals("w1", ((Map<?, ?>) response.field("weld")).get("eid"));
      assertEquals(200, response.statusCode());
    }
  }

  @Test
  void refusesAnEmptyOperation() throws Exception {
    try (MockApi api = new MockApi()) {
      assertThrows(IllegalArgumentException.class, () -> api.client().requestGraphQL("  ", null));
    }
  }

  @Test
  void readsNothingWhereTheApiSelectedNothing() throws Exception {
    try (MockApi api = new MockApi()) {
      api.enqueueGraphQl("{\"etchPacket\":null}");

      assertNull(api.client().getEtchPacket("packet1"));
    }
  }

  @Test
  void knowsEveryOperationTheSchemaDefines() {
    assertTrue(Operations.QUERIES.contains("etchPacket"));
    assertTrue(Operations.QUERIES.contains("currentUser"));
    assertTrue(Operations.MUTATIONS.contains("createEtchPacket"));
    assertTrue(Operations.MUTATIONS.contains("forgeSubmit"));
    assertTrue(Operations.MUTATIONS.contains("generateEtchSignURL"));
    assertTrue(Operations.MUTATIONS.contains("removeWeldData"));
  }

  private static Map<String, Object> sentOperation(MockApi api) throws InterruptedException {
    RecordedRequest request = api.server().takeRequest();
    return Json.parseObject(request.getBody().readUtf8());
  }
}
