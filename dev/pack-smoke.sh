#!/usr/bin/env bash
# Publishes the library to a scratch Maven repository and builds a small app
# against it with each supported build tool, so what gets published is exercised
# and not just the source tree: the POM resolves, the jar carries the classes,
# and an app that depends on it can build a client. CI runs this on every PR.
#
# Both tools are checked because the README tells people to use either one, and
# they read different metadata: Gradle prefers the Gradle Module Metadata
# (.module), Maven reads the .pom.
#
# Which is stricter is not what you would guess, so it is written down here
# rather than assumed. Truncating the .pom to malformed XML fails the Gradle
# consumer and only *warns* the Maven one ("the POM is invalid, transitive
# dependencies (if any) will not be available"), because the library has no
# dependencies for Maven to lose. So the Maven consumer is not here to catch a
# bad POM; it is here because the README promises Maven works, and because the
# two metadata files can diverge the day this library gains a dependency.
#
# Usage: dev/pack-smoke.sh
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
OUT="$ROOT/build/pack-smoke"
REPO="$ROOT/build/staging-deploy"
VERSION="$(sed -n 's/^version=//p' "$ROOT/gradle.properties")"
# Read from the build rather than hardcoded, so the coordinate can change in one place
GROUP="$(sed -n "s/^group = '\(.*\)'$/\1/p" "$ROOT/build.gradle")"
GROUP_PATH="${GROUP//.//}"
test -n "$GROUP" || { echo "::error::Could not read the groupId from build.gradle"; exit 1; }

echo "Publishing $GROUP:java-anvil $VERSION to a scratch repository..."
rm -rf "$OUT" "$REPO"
(cd "$ROOT" && ./gradlew --quiet --console=plain publishMavenPublicationToStagingRepository)

ARTIFACTS="$REPO/$GROUP_PATH/java-anvil/$VERSION"
for entry in "java-anvil-$VERSION.jar" "java-anvil-$VERSION-sources.jar" "java-anvil-$VERSION-javadoc.jar" "java-anvil-$VERSION.pom"; do
  test -f "$ARTIFACTS/$entry" || { echo "::error::$entry was not produced"; exit 1; }
done

# Maven Central requires these in the POM; a release that lost one fails validation
# there rather than here, which is much later. Anchored on the two-space indent of a
# direct child of <project>: <name> and <url> also appear inside <licenses>,
# <developers> and <scm>, so an unanchored grep passes even with the project-level
# ones deleted.
for field in name description url licenses developers scm; do
  grep -qE "^  <$field>" "$ARTIFACTS/java-anvil-$VERSION.pom" \
    || { echo "::error::The POM has no project-level <$field>, which Maven Central requires"; exit 1; }
done

echo "Checking the jar's contents..."
CONTENTS="$(unzip -l "$ARTIFACTS/java-anvil-$VERSION.jar")"
for entry in com/useanvil/anvil/Anvil.class com/useanvil/anvil/types/EtchPacket.class \
  com/useanvil/anvil/payloads/FillPdfRequest.class META-INF/MANIFEST.MF; do
  echo "$CONTENTS" | grep -q "$entry\$" || { echo "::error::$entry is not in the jar"; exit 1; }
done
# The examples and the test client are documentation, not library code
if echo "$CONTENTS" | grep -qE " (Fill|TestClient|DumpOperations)\.class\$"; then
  echo "::error::The jar carries an example or the test client"
  exit 1
fi

# The same app, built by each tool. Kept in one place so the two consumers are
# proving the artifact rather than two different programs.
mkdir -p "$OUT/app/src/main/java"
cat > "$OUT/app/src/main/java/PackSmoke.java" <<'JAVA'
import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.FillPdfRequest;
import com.useanvil.anvil.types.EtchPacket;
import java.util.Collections;

public class PackSmoke {
  public static void main(String[] args) {
    Anvil anvil = Anvil.builder().apiKey("pack-smoke").baseUrl("https://app.useanvil.com").build();
    String payload = new FillPdfRequest().title("Smoke").data(Collections.singletonMap("a", 1)).toJson();
    EtchPacket packet = new EtchPacket(Collections.singletonMap("eid", "packet1"));
    if (!"{\"title\":\"Smoke\",\"data\":{\"a\":1}}".equals(payload)) {
      throw new AssertionError("payload: " + payload);
    }
    if (!"packet1".equals(packet.eid()) || packet.signers().size() != 0) {
      throw new AssertionError("packet: " + packet);
    }
    System.out.println("The published package works: " + anvil.userAgent());
  }
}
JAVA

echo
echo "Gradle consumer..."
mkdir -p "$OUT/gradle/src/main/java"
cp "$OUT/app/src/main/java/PackSmoke.java" "$OUT/gradle/src/main/java/"
cat > "$OUT/gradle/settings.gradle" <<GRADLE
rootProject.name = 'pack-smoke'
GRADLE
cat > "$OUT/gradle/build.gradle" <<GRADLE
plugins { id 'application' }
repositories { maven { url = uri('$REPO') } }
dependencies { implementation '$GROUP:java-anvil:$VERSION' }
// A toolchain, not sourceCompatibility: this consumer is built by the same wrapper,
// which now runs on the build JDK, so without one it would quietly stop being a
// Java 11 consumer and stop proving the library is usable from Java 11 at all.
java { toolchain { languageVersion = JavaLanguageVersion.of(11) } }
application { mainClass = 'PackSmoke' }
GRADLE
# --project-dir means this build reads its own directory's gradle.properties, not the
# library's, so the Java 11 toolchain it asks for has to be findable some other way.
# Locally Gradle auto-detects jabba, SDKMAN and the like; on a CI runner the JDKs are
# in the tool cache, which it does not scan, so the workflow exports JDK11 and it is
# named here. -D, not -P: Gradle 9.1 deprecated -P for toolchain settings.
TOOLCHAINS=""
if [ -n "${JDK11:-}" ]; then
  TOOLCHAINS="-Dorg.gradle.java.installations.fromEnv=JDK11"
fi
# shellcheck disable=SC2086 # deliberately unquoted: empty means pass no flag at all
"$ROOT/gradlew" --quiet --console=plain $TOOLCHAINS --project-dir "$OUT/gradle" run

echo
echo "Maven consumer..."
if ! command -v mvn >/dev/null 2>&1; then
  # A laptop without Maven skips; CI must not, or the coverage disappears quietly.
  # PACK_SMOKE_REQUIRE_MAVEN=1 in the workflow turns the skip into a failure.
  if [ -n "${PACK_SMOKE_REQUIRE_MAVEN:-}" ]; then
    echo "::error::mvn is not on PATH and PACK_SMOKE_REQUIRE_MAVEN is set. The Maven consumer must run here."
    exit 1
  fi
  echo "SKIP: mvn is not installed. CI runs this consumer; install Maven to run it here."
else
  mkdir -p "$OUT/maven/src/main/java"
  cp "$OUT/app/src/main/java/PackSmoke.java" "$OUT/maven/src/main/java/"
  cat > "$OUT/maven/pom.xml" <<POM
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.useanvil.packsmoke</groupId>
  <artifactId>pack-smoke</artifactId>
  <version>1.0.0</version>
  <properties>
    <maven.compiler.release>11</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>
  <repositories>
    <repository>
      <id>staging</id>
      <url>file://$REPO</url>
    </repository>
  </repositories>
  <dependencies>
    <dependency>
      <groupId>$GROUP</groupId>
      <artifactId>java-anvil</artifactId>
      <version>$VERSION</version>
    </dependency>
  </dependencies>
</project>
POM
  # A scratch local repository, not ~/.m2. Republishing the same version with
  # different contents (a renamed package, say) otherwise resolves the stale
  # cached copy and the check passes against an artifact we did not just build.
  # Gradle re-resolves from a file: repo; Maven does not.
  #
  # compile proves Maven resolved the POM and the jar; running it proves the
  # classes are usable, without pulling the exec plugin over the network
  (cd "$OUT/maven" && mvn --quiet --batch-mode -Dmaven.repo.local="$OUT/m2" compile)
  java -cp "$OUT/maven/target/classes:$ARTIFACTS/java-anvil-$VERSION.jar" PackSmoke
fi

# A consumer on the module path, not the class path. See CONTRIBUTING.md,
# "The published package".
echo
echo "Module path consumer..."
mkdir -p "$OUT/modular/src/consumer/app"
cat > "$OUT/modular/src/consumer/module-info.java" <<'MODULE'
module consumer {
  requires com.useanvil.anvil;
}
MODULE
cat > "$OUT/modular/src/consumer/app/Main.java" <<'MAIN'
package app;

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.FillPdfRequest;
import java.net.http.HttpClient;

public class Main {
  public static void main(String[] args) {
    // Naming HttpClient without `requires java.net.http` only compiles because the
    // library declares it `requires transitive`
    HttpClient http = HttpClient.newHttpClient();
    Anvil anvil = Anvil.builder().apiKey("pack-smoke").httpClient(http).build();
    System.out.println("The published package works on the module path: "
        + new FillPdfRequest().title("pack-smoke").toJson());
    anvil.close();
  }
}
MAIN
javac --module-path "$ARTIFACTS/java-anvil-$VERSION.jar" \
  -d "$OUT/modular/out" \
  --module-source-path "$OUT/modular/src" \
  --module consumer
java --module-path "$ARTIFACTS/java-anvil-$VERSION.jar:$OUT/modular/out" \
  --module consumer/app.Main

echo
echo "Pack smoke passed."
