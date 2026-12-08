// Generate a PDF from HTML and CSS.
// Docs: https://www.useanvil.com/docs/api/generate-pdf#html--css-to-pdf
//
//   ANVIL_API_KEY=yourKey ./gradlew example -Pname=GenerateHtml
//
// Run it from the root of a clone of https://github.com/anvilco/java-anvil, as
// above. The examples are not shipped inside the published artifact.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.GenerateHtmlPdfRequest;
import com.useanvil.anvil.payloads.GenerateHtmlPdfRequestData;
import com.useanvil.anvil.payloads.PageOptions;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public class GenerateHtml {

  public static void main(String[] args) throws Exception {
    Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();

    byte[] pdf = anvil.generatePdf(new GenerateHtmlPdfRequest()
        .title("Example HTML Document")
        .type("html")
        .data(new GenerateHtmlPdfRequestData()
            .html("<h1>Hello from java-anvil</h1>"
                + "<p>This PDF was generated from HTML and CSS.</p>"
                + "<p class=\"muted\">Anything a browser can render, Anvil can print.</p>")
            .css("body { font-family: Helvetica, sans-serif; }"
                + "h1 { color: #333333; }"
                + ".muted { color: #999999; }"))
        // The page the PDF is printed on. Left out, the API uses US Letter
        .page(new PageOptions().width("8.5in").height("11in").margin("60px")));

    Path output = Paths.get("generate-html.output.pdf");
    Files.write(output, pdf);
    System.out.println("Wrote " + output + " (" + pdf.length + " bytes)");
  }
}
