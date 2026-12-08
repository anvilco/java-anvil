// Fill a PDF template with JSON data and write the result.
// Docs: https://www.useanvil.com/docs/api/fill-pdf
//
//   ANVIL_API_KEY=yourKey ./gradlew example -Pname=Fill
//
// Run it from the root of a clone of https://github.com/anvilco/java-anvil, as
// above. The examples are not shipped inside the published artifact.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.FillPdfRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashMap;
import java.util.Map;

public class Fill {

  // A sample PDF template available to any account. See
  // https://www.useanvil.com/help/tutorials/set-up-a-pdf-template to set up your own,
  // and find its eid on its page in the dashboard
  private static final String PDF_TEMPLATE_ID = "05xXsZko33JIO6aq5Pnr";

  public static void main(String[] args) throws Exception {
    Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();

    // Keys are the field ids from the template's API info page. A field may take an
    // object rather than a string when it holds structured data, like a name,
    // a phone number or an address
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("shortText", "Hello World!");
    data.put("longText", "Lorem ipsum dolor sit amet, consectetur adipiscing elit.");
    data.put("date", "2026-01-30");
    data.put("name", map("firstName", "Sally", "lastName", "Jones"));
    data.put("email", "sally@example.com");
    data.put("phone", map("num", "5554443333", "region", "US", "baseRegion", "US"));
    data.put("usAddress", map(
        "street1", "123 Main St #234",
        "city", "San Francisco",
        "state", "CA",
        "zip", "94106",
        "country", "US"));
    data.put("ssn", "456454567");
    data.put("ein", "897654321");
    data.put("checkbox", true);
    data.put("integer", 12345);
    data.put("decimalNumber", 12345.67);
    data.put("dollar", 123.45);
    data.put("percent", 50.3);

    // Fills the latest published version. Pass Anvil.VERSION_LATEST in a
    // RequestOptions to fill a draft instead
    byte[] pdf = anvil.fillPdf(PDF_TEMPLATE_ID, new FillPdfRequest()
        .title("My PDF Title")
        .fontSize(10)
        .textColor("#333333")
        .data(data));

    Path output = Paths.get("fill-output.pdf");
    Files.write(output, pdf);
    System.out.println("Filled " + PDF_TEMPLATE_ID + " and saved the PDF to " + output
        + " (" + pdf.length + " bytes)");
  }

  private static Map<String, Object> map(String... keysAndValues) {
    Map<String, Object> built = new LinkedHashMap<>();
    for (int i = 0; i < keysAndValues.length; i += 2) {
      built.put(keysAndValues[i], keysAndValues[i + 1]);
    }
    return built;
  }
}
