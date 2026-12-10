// Create an Etch e-sign packet from a PDF template and send it to a signer by email.
// Docs: https://www.useanvil.com/docs/api/e-signatures
//
//   ANVIL_API_KEY=yourKey ./gradlew example -Pname=Sign --args your.real.email@example.com
//
// Run it from the root of a clone of https://github.com/anvilco/java-anvil, as
// above. The examples are not shipped inside the published artifact.
//
// A signature request email goes to the address you pass, so use a real one. The
// new packet also appears in your dashboard's e-sign area.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import com.useanvil.anvil.payloads.EtchSigner;
import com.useanvil.anvil.payloads.EtchSignerField;
import com.useanvil.anvil.types.EtchPacket;
import com.useanvil.anvil.types.Signer;
import java.util.LinkedHashMap;
import java.util.Map;

public class Sign {

  // A sample PDF template available to any account. See
  // https://www.useanvil.com/help/tutorials/set-up-a-pdf-template to set up your own
  private static final String PDF_TEMPLATE_ID = "05xXsZko33JIO6aq5Pnr";

  // Your own id for the file within the packet. The signer's fields and the fill
  // data below both refer to the file by this id, not by the template's eid
  private static final String FILE_ID = "templatePdf";

  public static void main(String[] args) {
    if (args.length == 0 || args[0].isEmpty()) {
      System.err.println("Pass the signer's email address as the first argument");
      System.exit(1);
    }
    String signerEmail = args[0];

    Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();

    EtchPacket packet = anvil.createEtchPacket(new CreateEtchPacketArgs()
        .name("Test Docs - Testy Signer")
        // Ready to send: an email goes to the first signer. Pass true to review it
        // in the dashboard first
        .isDraft(false)
        // Test packets use development signatures and are not billed
        .isTest(true)
        .signatureEmailSubject("Custom email subject")
        .signatureEmailBody("Custom please sign these documents")
        .addFile(new EtchFile()
            .id(FILE_ID)
            .castEid(PDF_TEMPLATE_ID))
        // Fills the template before it goes out for signature. Keyed by file id,
        // then by the field ids on that file
        .data(fillData(signerEmail))
        .addSigner(new EtchSigner()
            .id("signer1")
            .name("Testy Signer")
            .email(signerEmail)
            // Signs by email, which is the default. See EtchSigner.SIGNER_TYPE_VALUES
            .signerType("email")
            // The fields this signer clicks through, in this order
            .addField(new EtchSignerField().fileId(FILE_ID).fieldId("signature"))));

    System.out.println("Created packet " + packet.eid() + ", status " + packet.status());
    System.out.println("Details: " + packet.detailsURL());
    for (Signer signer : packet.signers()) {
      System.out.println("  Signer " + signer.name() + " <" + signer.email() + ">: " + signer.status());
    }
    System.out.println("A signature request was emailed to " + signerEmail);
  }

  // { payloads: { <fileId>: { data: { <fieldId>: value } } } }
  private static Map<String, Object> fillData(String signerEmail) {
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("shortText", "Hello World!");
    fields.put("date", "2026-01-30");
    fields.put("email", signerEmail);

    Map<String, Object> file = new LinkedHashMap<>();
    file.put("data", fields);

    Map<String, Object> payloads = new LinkedHashMap<>();
    payloads.put(FILE_ID, file);

    Map<String, Object> data = new LinkedHashMap<>();
    data.put("payloads", payloads);
    return data;
  }
}
