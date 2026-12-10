// Embedded e-signing: create a packet whose signer signs inside your own app
// rather than through an email from Anvil, get the URL to show them, check on the
// packet, and download its documents.
// Docs: https://www.useanvil.com/docs/api/e-signatures#controlling-the-signature-process-with-embedded-signers
//
//   ANVIL_API_KEY=yourKey ./gradlew example -Pname=SignEmbedded --args signer@example.com
//
// Run it from the root of a clone of https://github.com/anvilco/java-anvil, as
// above. The examples are not shipped inside the published artifact.
//
// Embedded signers are not emailed, so this one is safe to run with any address.
// The packet appears in your dashboard's e-sign area.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import com.useanvil.anvil.payloads.EtchSigner;
import com.useanvil.anvil.payloads.EtchSignerField;
import com.useanvil.anvil.types.EtchPacket;
import com.useanvil.anvil.types.Signer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class SignEmbedded {

  private static final String PDF_TEMPLATE_ID = "05xXsZko33JIO6aq5Pnr";
  private static final String FILE_ID = "templatePdf";

  public static void main(String[] args) throws Exception {
    String signerEmail = args.length > 0 && !args[0].isEmpty() ? args[0] : "testy@example.com";

    Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();

    // 1. Create the packet, with a signer who will sign in your app
    EtchPacket packet = anvil.createEtchPacket(new CreateEtchPacketArgs()
        .name("Embedded signing - Testy Signer")
        .isDraft(false)
        .isTest(true)
        .addFile(new EtchFile()
            .id(FILE_ID)
            .castEid(PDF_TEMPLATE_ID))
        .addSigner(new EtchSigner()
            .id("signer1")
            .name("Testy Signer")
            .email(signerEmail)
            // No email is sent: you generate a signing URL and show it yourself
            .signerType("embedded")
            // Where to send the signer once they have finished
            .redirectURL("https://example.com/signed")
            .addField(new EtchSignerField().fileId(FILE_ID).fieldId("signature"))));

    Signer signer = packet.signers().get(0);
    System.out.println("Created packet " + packet.eid() + " with signer " + signer.eid());

    // 2. Get the URL for the signer. Show it in an iframe, or redirect to it. It is
    // short-lived, so generate it when the signer is ready to sign
    String signUrl = anvil.generateEtchSignUrl(signer.eid(), "your-user-id-123");
    System.out.println("Send the signer to: " + signUrl);

    // 3. Check on the packet, e.g. after your app is told signing is done. A webhook
    // can tell you instead: https://www.useanvil.com/docs/api/webhooks
    EtchPacket current = anvil.getEtchPacket(packet.eid());
    System.out.println("Packet status: " + current.status()
        + ", signers remaining: " + current.numberRemainingSigners());

    // 4. Download the packet's documents as a zip. Once everyone has signed, these
    // are the signed versions
    if (current.documentGroup() != null) {
      Path output = Paths.get("documents.zip");
      anvil.downloadDocumentsToFile(current.documentGroup().eid(), output);
      System.out.println("Documents saved to " + output + " (" + Files.size(output) + " bytes)");
    }
  }
}
