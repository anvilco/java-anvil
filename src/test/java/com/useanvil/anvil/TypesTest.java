package com.useanvil.anvil;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import com.useanvil.anvil.payloads.FillPdfRequest;
import com.useanvil.anvil.payloads.PageOptions;
import com.useanvil.anvil.types.DownloadFormat;
import com.useanvil.anvil.types.EtchPacket;
import com.useanvil.anvil.types.Signer;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TypesTest {

  @Test
  void readsEveryKindOfFieldTheSchemaDeclares() {
    EtchPacket packet = new EtchPacket(Json.parseObject(
        "{\"eid\":\"packet1\",\"id\":42,\"isTest\":true,\"createdAt\":\"2026-11-23T10:30:00Z\","
            + "\"payload\":{\"name\":\"Sally\"},\"webhookURL\":\"https://example.com/hook\","
            + "\"documentGroup\":{\"eid\":\"dg1\"},\"etchLogEvents\":[{\"eid\":\"log1\"}]}"));

    assertEquals("packet1", packet.eid());
    assertEquals(42L, packet.id());
    assertEquals(true, packet.isTest());
    assertEquals(OffsetDateTime.parse("2026-11-23T10:30:00Z"), packet.createdAt());
    assertEquals(Collections.singletonMap("name", "Sally"), packet.payload());
    assertEquals("https://example.com/hook", packet.webhookURL());
    assertEquals("dg1", packet.documentGroup().eid());
    assertEquals("log1", packet.etchLogEvents().get(0).eid());
  }

  @Test
  void readsAFieldTheResponseQueryDidNotSelectAsNull() {
    EtchPacket packet = new EtchPacket(Json.parseObject("{\"eid\":\"packet1\"}"));

    assertNull(packet.status());
    assertNull(packet.documentGroup());
    assertNull(packet.createdAt());
    assertEquals(Collections.emptyList(), packet.etchLogEvents());
  }

  @Test
  void keepsATimestampTheJdkCannotReadAsText() {
    EtchPacket packet = new EtchPacket(Json.parseObject("{\"createdAt\":\"whenever\"}"));

    assertNull(packet.createdAt());
    assertEquals("whenever", packet.get("createdAt"), "the text is still there to look at");
  }

  @Test
  void reachesFieldsTheClientDoesNotDeclare() {
    // A new API field, or one a custom response query selected, needs no client release
    EtchPacket packet = new EtchPacket(Json.parseObject(
        "{\"eid\":\"packet1\",\"somethingNew\":\"soon\"}"));

    assertEquals("soon", packet.get("somethingNew"));
    assertEquals("soon", packet.dig("somethingNew"));
  }

  @Test
  void digsThroughObjectsAndLists() {
    EtchPacket packet = new EtchPacket(Json.parseObject(
        "{\"documentGroup\":{\"signers\":[{\"eid\":\"s1\"},{\"eid\":\"s2\"}]}}"));

    assertEquals("s2", packet.dig("documentGroup", "signers", 1, "eid"));
    assertNull(packet.dig("documentGroup", "signers", 9, "eid"), "past the end of the list");
    assertNull(packet.dig("documentGroup", "nope", "eid"));
    assertNull(packet.dig("documentGroup", 0), "an index into an object is not a step");
  }

  @Test
  void readsThePacketSSignersWithoutANullCheckOnTheDocumentGroup() {
    // The one method hand-written on top of the generated fields
    EtchPacket sent = new EtchPacket(Json.parseObject(
        "{\"documentGroup\":{\"signers\":[{\"eid\":\"s1\",\"name\":\"Sally\"}]}}"));
    EtchPacket draft = new EtchPacket(Json.parseObject("{\"status\":\"draft\"}"));

    assertEquals("Sally", sent.signers().get(0).name());
    assertEquals(Collections.emptyList(), draft.signers(), "a draft has no document group yet");
  }

  @Test
  void comparesTwoObjectsByWhatTheApiSent() {
    EtchPacket one = new EtchPacket(Json.parseObject("{\"eid\":\"packet1\"}"));
    EtchPacket same = new EtchPacket(Json.parseObject("{\"eid\":\"packet1\"}"));
    EtchPacket other = new EtchPacket(Json.parseObject("{\"eid\":\"packet2\"}"));
    Signer signer = new Signer(Json.parseObject("{\"eid\":\"packet1\"}"));

    assertEquals(one, same);
    assertEquals(one.hashCode(), same.hashCode());
    assertNotEquals(one, other);
    assertNotEquals(one, signer, "the same fields on a different type is a different object");
  }

  @Test
  void describesItselfWithTheFieldsTheApiActuallySent() {
    EtchPacket packet = new EtchPacket(Json.parseObject(
        "{\"eid\":\"packet1\",\"status\":null,\"documentGroup\":{\"eid\":\"dg1\"},"
            + "\"etchLogEvents\":[{},{}]}"));

    String described = packet.toString();
    assertTrue(described.startsWith("EtchPacket{"), described);
    assertTrue(described.contains("eid=packet1"), described);
    assertTrue(described.contains("documentGroup={1 fields}"), described);
    assertTrue(described.contains("etchLogEvents=[2 items]"), described);
    assertTrue(!described.contains("status"), "a field the API sent as null is not worth showing");
  }

  @Test
  void handsBackTheObjectAsTheApiSentIt() {
    EtchPacket packet = new EtchPacket(Json.parseObject("{\"eid\":\"packet1\"}"));

    assertEquals("{\"eid\":\"packet1\"}", packet.toJson());
    assertEquals(Collections.singletonMap("eid", "packet1"), packet.raw());
  }

  @Test
  void namesTheValuesOfAnEnum() {
    assertEquals("zip", DownloadFormat.ZIP);
    assertTrue(DownloadFormat.VALUES.contains(DownloadFormat.ZIP));
  }

  @Test
  void buildsAPayloadFieldByField() {
    FillPdfRequest payload = new FillPdfRequest()
        .title("Order 1234")
        .fontSize(12)
        .data(Collections.singletonMap("name", "Sally"));

    assertEquals("{\"title\":\"Order 1234\",\"fontSize\":12,\"data\":{\"name\":\"Sally\"}}", payload.toJson());
    assertEquals("Order 1234", payload.get("title"));
    assertTrue(payload.has("title"));
  }

  @Test
  void sendsOnlyTheFieldsThatWereSet() {
    // An unset field is left out, not sent as null: the two mean different things to the API
    assertEquals("{}", new FillPdfRequest().toJson());
    assertEquals("{\"title\":null}", new FillPdfRequest().title(null).toJson());
    assertEquals("{}", new FillPdfRequest().title("x").unset("title").toJson());
  }

  @Test
  void setsAFieldTheClientDoesNotDeclare() {
    assertEquals("{\"brandNew\":1}", new FillPdfRequest().set("brandNew", 1).toJson());
  }

  @Test
  void addsToAListFieldOneEntryAtATime() {
    CreateEtchPacketArgs args = new CreateEtchPacketArgs()
        .addFile(new EtchFile().id("f1"))
        .addFile(new EtchFile().id("f2"));

    assertEquals("{\"files\":[{\"id\":\"f1\"},{\"id\":\"f2\"}]}", args.toJson());
  }

  @Test
  void addsToAListFieldThatWasSetWholesale() {
    CreateEtchPacketArgs args = new CreateEtchPacketArgs()
        .files(new java.util.ArrayList<>(Collections.singletonList(new EtchFile().id("f1"))))
        .addFile(new EtchFile().id("f2"));

    assertEquals("{\"files\":[{\"id\":\"f1\"},{\"id\":\"f2\"}]}", args.toJson());
  }

  @Test
  void addingToAListDoesNotTouchTheListTheCallerPassedIn() {
    // Arrays.asList is fixed-size, and a caller's own list is theirs. Every generated list
    // setter pairs with an adder, so both are documented paths.
    List<Object> fixedSize = Arrays.asList("x", "y");
    EtchFile file = new EtchFile().fields(fixedSize).addField("z");

    assertEquals(Arrays.asList("x", "y", "z"), file.get("fields"));
    assertEquals(Arrays.asList("x", "y"), fixedSize, "the caller's list is unchanged");

    List<Object> mine = new java.util.ArrayList<>(Arrays.asList("a"));
    new EtchFile().fields(mine).addField("b");
    assertEquals(Arrays.asList("a"), mine, "a mutable caller list is left alone too");
  }

  @Test
  void saysWhatTheApiRequiresAndWhatIsMissing() {
    // The API is the authority and says so clearly, so the client does not refuse to send
    EtchFile empty = new EtchFile();

    assertEquals(Collections.singleton("id"), empty.required());
    assertEquals(Collections.singleton("id"), empty.missing());
    assertEquals(Collections.emptySet(), empty.id("f1").missing());
  }

  @Test
  void requiresNothingOfAPayloadTheApiRequiresNothingOf() {
    assertEquals(Collections.emptySet(), new PageOptions().required());
    assertEquals(Collections.emptySet(), new PageOptions().missing());
  }

  @Test
  void readsWhatTheRestApiRequiresFromTheOpenApiSpec() {
    assertEquals(Collections.singleton("data"), new FillPdfRequest().required());
    assertEquals(Collections.singleton("data"), new FillPdfRequest().missing());
    assertEquals(
        Collections.emptySet(),
        new FillPdfRequest().data(Collections.singletonMap("name", "Sally")).missing());
  }

  @Test
  void comparesTwoPayloadsByWhatTheyWillSend() {
    assertEquals(new EtchFile().id("f1"), new EtchFile().id("f1"));
    assertEquals(new EtchFile().id("f1").hashCode(), new EtchFile().id("f1").hashCode());
    assertNotEquals(new EtchFile().id("f1"), new EtchFile().id("f2"));
  }

  @Test
  void buildsAPayloadFromFieldsAlreadyToHand() {
    Map<String, Object> fields = Collections.singletonMap("title", "Order 1234");

    assertEquals("{\"title\":\"Order 1234\"}", new FillPdfRequest(fields).toJson());
    assertEquals(fields, new FillPdfRequest(fields).toMap());
  }

  /** Reaches the protected list readers, which only a subclass can call. */
  static final class Probe extends com.useanvil.anvil.types.AnvilObject {

    Probe(String json) {
      super(Json.parseObject(json));
    }

    java.util.List<OffsetDateTime> dates(String key) {
      return getDateTimeList(key);
    }

    java.util.List<Double> doubles(String key) {
      return getDoubleList(key);
    }

    java.util.List<Long> longs(String key) {
      return getLongList(key);
    }
  }

  @Test
  void readsAListOfTimestampsAsTimestamps() {
    Probe probe = new Probe("{\"at\":[\"2026-01-02T03:04:05Z\",\"2026-02-03T04:05:06Z\"]}");

    java.util.List<OffsetDateTime> read = probe.dates("at");

    assertEquals(2, read.size());
    assertEquals(OffsetDateTime.parse("2026-01-02T03:04:05Z"), read.get(0));
  }

  @Test
  void leavesOutATimestampItCannotRead() {
    Probe probe = new Probe("{\"at\":[\"2026-01-02T03:04:05Z\",\"whenever\",null]}");

    assertEquals(1, probe.dates("at").size());
  }

  @Test
  void readsAListOfFloatsEvenWhenTheJsonHeldWholeNumbers() {
    // 3 parses as a Long, so a plain cast to Double would throw in the caller's loop
    Probe probe = new Probe("{\"n\":[1.5,3,-2]}");

    assertEquals(java.util.Arrays.asList(1.5, 3.0, -2.0), probe.doubles("n"));
  }

  @Test
  void readsAListOfWholeNumbersEvenWhenOneArrivedWithADecimalPoint() {
    // [1,2,3] alone would prove nothing: those already parse as Long, so handing the raw list
    // back would pass too. 2.0 is the element that separates converting from not.
    Probe probe = new Probe("{\"n\":[1,2.0,3]}");

    assertEquals(java.util.Arrays.asList(1L, 2L, 3L), probe.longs("n"));
  }

  @Test
  void readsAnAbsentOrWrongShapedListAsEmpty() {
    assertTrue(new Probe("{}").dates("at").isEmpty());
    assertTrue(new Probe("{\"at\":\"not a list\"}").dates("at").isEmpty());
  }
}
