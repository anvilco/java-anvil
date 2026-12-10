// Create an Etch e-sign packet from your own PDF: upload the file, place the
// signature fields on it, and send it to a signer by email.
// Docs: https://www.useanvil.com/docs/api/e-signatures#uploading-a-new-pdf
//
//   ANVIL_API_KEY=yourKey ./gradlew example -Pname=SignUpload \
//     --args "your.real.email@example.com /path/to/file.pdf"
//
// Run it from the root of a clone of https://github.com/anvilco/java-anvil, as
// above. The examples are not shipped inside the published artifact.
//
// A signature request email goes to the address you pass, so use a real one.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.CreateEtchPacketArgs;
import com.useanvil.anvil.payloads.EtchFile;
import com.useanvil.anvil.payloads.EtchSigner;
import com.useanvil.anvil.payloads.EtchSignerField;
import com.useanvil.anvil.payloads.Rect;
import com.useanvil.anvil.payloads.SignatureField;
import com.useanvil.anvil.types.EtchPacket;
import java.nio.file.Path;
import java.nio.file.Paths;

public class SignUpload {

  // Your own id for the uploaded file within the packet
  private static final String FILE_ID = "uploadedPdf";

  public static void main(String[] args) {
    if (args.length < 2) {
      System.err.println("Pass the signer's email address and a path to a PDF:");
      System.err.println("  ./gradlew example -Pname=SignUpload --args \"you@example.com file.pdf\"");
      System.exit(1);
    }
    String signerEmail = args[0];
    Path pdfPath = Paths.get(args[1]);

    Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();

    EtchPacket packet = anvil.createEtchPacket(new CreateEtchPacketArgs()
        .name("Uploaded PDF - Testy Signer")
        .isDraft(false)
        .isTest(true)
        .signatureEmailSubject("Please sign this document")
        .addFile(new EtchFile()
            .id(FILE_ID)
            .title("Please sign this document")
            // Sent as a multipart upload, streamed rather than read into memory. For a
            // small file Base64Upload works too, and for one already online, UrlUpload
            .file(Anvil.prepareGraphQLFile(pdfPath))
            // Where the signer signs. A PDF template set up in the dashboard already has
            // its fields placed, so it needs none of this
            .addField(new SignatureField()
                .id("signature1")
                .type(SignatureField.TYPE_SIGNATURE)
                .pageNum(0)
                .rect(new Rect(400, 100, 150, 30)))
            .addField(new SignatureField()
                .id("signatureDate1")
                .type(SignatureField.TYPE_SIGNATURE_DATE)
                .pageNum(0)
                .rect(new Rect(400, 140, 150, 30))))
        .addSigner(new EtchSigner()
            .id("signer1")
            .name("Testy Signer")
            .email(signerEmail)
            .signerType("email")
            // The fields this signer clicks through, in this order
            .addField(new EtchSignerField().fileId(FILE_ID).fieldId("signature1"))
            .addField(new EtchSignerField().fileId(FILE_ID).fieldId("signatureDate1"))));

    System.out.println("Created packet " + packet.eid() + " from " + pdfPath);
    System.out.println("Details: " + packet.detailsURL());
    System.out.println("A signature request was emailed to " + signerEmail);
  }
}
