/**
 * The Anvil API client.
 *
 * <p>Every package here is part of the published API. Anything this client needs but does not
 * intend a consumer to depend on is package-private rather than hidden by this descriptor, so
 * the two views of the library agree: what a module path cannot reach, a class path cannot
 * reach either.
 */
module com.useanvil.anvil {

  // Used only by the transport under META-INF/versions/11, which a Java 11 or newer runtime
  // loads in place of the base one. Not transitive: no public signature exposes a type from it.
  requires java.net.http;

  exports com.useanvil.anvil;
  exports com.useanvil.anvil.errors;
  exports com.useanvil.anvil.graphql;
  exports com.useanvil.anvil.payloads;
  exports com.useanvil.anvil.types;
  // EtchPacket extends a generated class that lives here, so this is reachable from the public
  // API whether or not it is exported; exporting it is the honest description of that.
  exports com.useanvil.anvil.types.generated;
}
