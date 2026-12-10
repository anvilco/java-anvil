// Generate a PDF from Markdown content blocks.
// Docs: https://www.useanvil.com/docs/api/generate-pdf#markdown-to-pdf
//
//   ANVIL_API_KEY=yourKey ./gradlew example -Pname=GenerateMarkdown
//
// Run it from the root of a clone of https://github.com/anvilco/java-anvil, as
// above. The examples are not shipped inside the published artifact.

import com.useanvil.anvil.Anvil;
import com.useanvil.anvil.payloads.GenerateMarkdownPdfRequest;
import com.useanvil.anvil.payloads.GenerateMarkdownPdfRequestData;
import com.useanvil.anvil.payloads.GenerateMarkdownPdfRequestDataTable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

public class GenerateMarkdown {

  public static void main(String[] args) throws Exception {
    Anvil anvil = Anvil.builder().apiKey(System.getenv("ANVIL_API_KEY")).build();

    byte[] pdf = anvil.generatePdf(new GenerateMarkdownPdfRequest()
        .title("Example Invoice")
        .addData(new GenerateMarkdownPdfRequestData()
            .label("Name")
            .content("Sally Jones"))
        .addData(new GenerateMarkdownPdfRequestData()
            .content("Lorem **ipsum** dolor sit _amet_"))
        .addData(new GenerateMarkdownPdfRequestData()
            .table(new GenerateMarkdownPdfRequestDataTable()
                .firstRowHeaders(true)
                .rows(Arrays.asList(
                    Arrays.asList("Description", "Quantity", "Price"),
                    Arrays.asList("4x Large Widgets", "4", "$40.00"),
                    Arrays.asList("10x Medium Widgets", "10", "$100.00"))))));

    Path output = Paths.get("generate-markdown.output.pdf");
    Files.write(output, pdf);
    System.out.println("Wrote " + output + " (" + pdf.length + " bytes)");
  }
}
