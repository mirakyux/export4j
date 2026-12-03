// SPDX-License-Identifier: Apache-2.0
package consumer;

import com.mirakyux.export4j.adapter.docx.DocxAdapter;
import com.mirakyux.export4j.adapter.web.HtmlAdapter;
import com.mirakyux.export4j.adapter.web.HtmlImporter;
import com.mirakyux.export4j.adapter.web.MarkdownAdapter;
import com.mirakyux.export4j.adapter.web.MarkdownImporter;
import com.mirakyux.export4j.backend.pdf.PdfBackend;
import com.mirakyux.export4j.backend.raster.RasterBackend;
import com.mirakyux.export4j.backend.svg.SvgBackend;
import com.mirakyux.export4j.components.DocumentEngine;
import com.mirakyux.export4j.graphics.CmykColor;
import com.mirakyux.export4j.graphics.DrawCommand;
import com.mirakyux.export4j.graphics.Paint;
import com.mirakyux.export4j.graphics.Point;
import com.mirakyux.export4j.graphics.VectorPath;
import com.mirakyux.export4j.layout.ComponentLayout;
import com.mirakyux.export4j.layout.core.ComponentBlock;
import com.mirakyux.export4j.model.Document;
import com.mirakyux.export4j.model.DocumentMetadata;
import com.mirakyux.export4j.model.PageSettings;
import com.mirakyux.export4j.model.processing.DocumentConversion;
import com.mirakyux.export4j.model.processing.ProcessingException;
import com.mirakyux.export4j.model.processing.ProcessingPolicy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

final class DocumentConversionConsumer {
    private DocumentConversionConsumer() { }
    static void verify(DocumentEngine engine, Path output) throws IOException {
        String source = "<h1>CALLER-CONVERSION</h1><p id=edited>OLD</p><p id=untouched style='color:#123456'>UNCHANGED-COLOR</p>"
                + "<blockquote><p>QUOTE-CONVERSION</p></blockquote><p><a href='https://example.org/conversion'>LINK-CONVERSION</a></p>";
        var policy = ProcessingPolicy.builder().defaultRule(ProcessingPolicy.Action.IGNORE, ProcessingPolicy.Treatment.DEGRADE).build();
        var docx = new DocxAdapter();
        for (var target : List.of(engine.conversionTarget("PDF", new PdfBackend()), docx.conversionTarget(), new HtmlAdapter().conversionTarget(), new MarkdownAdapter().conversionTarget())) {
            var prepared = new HtmlImporter().conversion(source).policy(policy).edit(editor -> editor.replaceText("OLD", "CALLER-READY")).prepare(target);
            Path file = output.resolve("consumer-conversion." + target.format().toLowerCase(Locale.ROOT).replace("markdown", "md"));
            var result = prepared.to(file);
            if (!result.report().warnings().isEmpty() || !prepared.preview().issues().equals(result.report().issues()) || result.bytesWritten() != Files.size(file)) {
                throw new IllegalStateException("isolated conversion reconciliation failed");
            }
            Files.writeString(file.resolveSibling(file.getFileName() + ".losses.tsv"), result.report().losses().stream()
                    .map(issue -> issue.stage() + "\t" + issue.feature() + "\t" + issue.action()).collect(java.util.stream.Collectors.joining("\n")) + "\n");
        }
        docx.conversion(Files.readAllBytes(output.resolve("consumer-conversion.docx"))).edit(editor -> editor.replaceText("CALLER-READY", "DOCX-CALLER-READY"))
                .prepare(engine.conversionTarget("PDF", new PdfBackend())).to(output.resolve("consumer-conversion-docx.pdf"));
        new MarkdownImporter().conversion("# CALLER-MARKDOWN\n\nOLD").edit(editor -> editor.replaceText("OLD", "MD-CALLER-READY"))
                .prepare(new HtmlAdapter().conversionTarget()).to(output.resolve("consumer-conversion-markdown.html"));
        verifyPrintColors(engine, output);
    }

    private static void verifyPrintColors(DocumentEngine engine, Path output) throws IOException {
        var triangle = new VectorPath(List.of(new VectorPath.MoveTo(new Point(0, 0)),
                new VectorPath.LineTo(new Point(20, 0)), new VectorPath.LineTo(new Point(20, 20)), new VectorPath.Close()));
        var swatch = new DrawCommand.PaintFill(triangle, new Paint.Solid(new CmykColor(1, 0, 0, 0)), DrawCommand.FillRule.NONZERO);
        var source = new Document(DocumentMetadata.EMPTY, PageSettings.builder().size(60, 60).margins(10).build(),
                List.of(new ComponentBlock("swatch", ctx -> new ComponentLayout(20, 20, 0, List.of(swatch), List.of()))));
        for (var target : List.of(engine.conversionTarget("SVG", new SvgBackend()),
                engine.conversionTarget("PNG", new RasterBackend(72).singlePage()), engine.conversionTarget("PNG_ZIP", new RasterBackend(72)))) {
            var path = output.resolve("consumer-cmyk." + target.format().toLowerCase(Locale.ROOT).replace('_', '.'));
            Files.writeString(path, "previous output");
            try {
                DocumentConversion.from(source).convertTo(target, path);
                throw new IllegalStateException("strict print-color conversion succeeded");
            } catch (ProcessingException failure) {
                if (!failure.issue().feature().equals("cmyk-color") || !Files.readString(path).equals("previous output")) {
                    throw new IllegalStateException("strict print-color conversion did not preserve destination", failure);
                }
            }
            var action = target.format().equals("PNG") ? ProcessingPolicy.Action.IGNORE : ProcessingPolicy.Action.WARN;
            var policy = ProcessingPolicy.builder().format(target.format(), action, ProcessingPolicy.Treatment.DEGRADE).build();
            var prepared = DocumentConversion.from(source).policy(policy).prepare(target);
            var report = prepared.to(path).report();
            if (report.losses().size() != 1 || !prepared.preview().issues().equals(report.issues())
                    || report.warnings().size() != (action == ProcessingPolicy.Action.WARN ? 1 : 0)) {
                throw new IllegalStateException("print-color report differs from the requested operation");
            }
            var issue = report.losses().getFirst();
            if (!issue.targetFormat().equals(target.format()) || !issue.feature().equals("cmyk-color") || issue.action() != action) {
                throw new IllegalStateException("incorrect print-color loss");
            }
        }
    }
}
