package com.useanvil.anvil.types;

import com.useanvil.anvil.types.generated.EtchPacketFields;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * A signature packet.
 *
 * <p>Every field is generated from the schema into {@link EtchPacketFields}; this adds what the
 * API's shape does not say outright.
 */
public final class EtchPacket extends EtchPacketFields {

  /**
   * Wraps a packet the API returned.
   *
   * @param raw the object exactly as the API sent it
   */
  public EtchPacket(Map<String, Object> raw) {
    super(raw);
  }

  /**
   * The packet's signers.
   *
   * <p>They hang off the packet's document group, which only exists once the packet has been sent
   * for signature, so reading them through {@link #documentGroup()} means a null check on a
   * draft and another on a response query that did not select it.
   *
   * @return the signers, empty when the packet has none or the response query did not select them
   */
  public List<Signer> signers() {
    DocumentGroup group = documentGroup();
    return group == null ? Collections.emptyList() : group.signers();
  }
}
