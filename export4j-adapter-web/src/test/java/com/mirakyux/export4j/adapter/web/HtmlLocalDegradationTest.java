// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.adapter.web;

import com.mirakyux.export4j.model.ContentOptions;
import com.mirakyux.export4j.model.ImageResource;
import com.mirakyux.export4j.model.InlineImage;
import com.mirakyux.export4j.model.InlineVector;
import com.mirakyux.export4j.model.Paragraph;
import com.mirakyux.export4j.model.VectorResource;
import com.mirakyux.export4j.model.processing.ProcessingException;
import com.mirakyux.export4j.model.processing.ProcessingPolicy;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

import static com.mirakyux.export4j.model.processing.ProcessingPolicy.Action.IGNORE;
import static com.mirakyux.export4j.model.processing.ProcessingPolicy.Action.WARN;
import static com.mirakyux.export4j.model.processing.ProcessingPolicy.Treatment.DEGRADE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HtmlLocalDegradationTest {
    private static final String BAD_TABLE = "<table><tr><td rowspan='3'>Broken</td><td>row</td></tr></table>";
    private static final String BAD_LIST = "<ul><p>Malformed</p><li>list</li></ul>";
    private static final String STRAY_END = "</span>";
    private static final ProcessingPolicy LOCAL = ProcessingPolicy.builder()
            .feature(ImportFeature.TABLE_STRUCTURE, WARN, DEGRADE)
            .feature(ImportFeature.LIST_STRUCTURE, IGNORE, DEGRADE)
            .feature(ImportFeature.HTML_REPAIR, WARN, DEGRADE).build();
    private static final VectorResource FORMULA = VectorResource.of(8, 8, 0, List.of(
            new VectorResource.Segment(VectorResource.Operation.MOVE, List.of(0.0, 0.0)),
            new VectorResource.Segment(VectorResource.Operation.LINE, List.of(8.0, -8.0))));

    @Test void onlyFaultyStructuresDegradeInMixedMarkdownWithAdjacentObjects() throws Exception {
        var placeholder = new InlineImage(ImageResource.load(Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+aG9sAAAAASUVORK5CYII=")),
                16, 8, 1, "configured");
        String missingImage = "<img alt='Photo &amp; alt' src='oss://123'>";
        String input = "😀 Before $x^2$\r\n\r\n" + BAD_TABLE + "\r\n\r\n"
                + BAD_LIST + "\r\n<p>Neighbor $^{13}$C with " + missingImage + ".</p>\r\n"
                + "<p>Left" + STRAY_END + "Right</p>\r\n\r\nAfter $y$";
        var result = importer(LOCAL).missingImagePlaceholder(placeholder).build().read(input).execute();
        var blocks = result.document().blocks().stream().map(Paragraph.class::cast).toList();
        assertEquals(List.of("😀 Before \ufffc", "Broken row", "Malformed list", "Neighbor \ufffcC with \ufffc.", "LeftRight", "After \ufffc"),
                blocks.stream().map(Paragraph::text).toList());
        assertEquals("x^2", blocks.getFirst().vectors().getFirst().vector().logicalText());
        assertEquals("y", blocks.getLast().vectors().getFirst().vector().logicalText());
        assertEquals("^{13}", blocks.get(3).vectors().getFirst().vector().logicalText());
        assertEquals(placeholder.toBuilder().altText("Photo & alt").build(), blocks.get(3).images().getFirst().image());
        var issues = result.report().losses();
        assertEquals(4, issues.size());
        assertEquals(3, result.report().warnings().size());
        assertTrue(issues.stream().allMatch(issue -> issue.sourceFormat().equals("MARKDOWN")));
        var locations = issues.stream().collect(java.util.stream.Collectors.toMap(issue -> issue.feature(),
                issue -> input.substring(issue.location().startUtf16(), issue.location().endUtf16())));
        assertEquals(BAD_TABLE, locations.get("TABLE_STRUCTURE"));
        assertEquals(BAD_LIST, locations.get("LIST_STRUCTURE"));
        assertEquals(STRAY_END, locations.get("HTML_REPAIR"));
        assertEquals(missingImage, locations.get("IMAGE_RESOURCE"));
    }

    @Test void defaultStrictFailuresAndUnavailableRepairsStayExplicit() throws Exception {
        var strict = importer(ProcessingPolicy.STRICT).build();
        assertThrows(IllegalArgumentException.class, () -> strict.read(BAD_TABLE).execute());
        assertThrows(IllegalArgumentException.class, () -> strict.read(BAD_LIST).execute());
        String source = "Before $x$\n\n<p>Left" + STRAY_END + "Right</p>";
        var failure = assertThrows(ProcessingException.class, () -> strict.read(source).execute());
        assertEquals("HTML_REPAIR", failure.issue().feature());
        assertEquals(STRAY_END, source.substring(failure.issue().location().startUtf16(), failure.issue().location().endUtf16()));

        var local = importer(LOCAL).build();
        assertThrows(ProcessingException.class, () -> local.read("<p title=one title=two>text</p>").execute());
        assertThrows(ProcessingException.class, () -> local.read("<p><b><i>x</b>y</i></p>").execute());
        assertThrows(ProcessingException.class, () -> local.read("<p><span><em>x</span>y</em></p>").execute());
        assertThrows(IllegalArgumentException.class,
                () -> local.read("<ul><p onclick='blocked()'>wrong</p><li>list</li></ul>").execute());
        assertThrows(IllegalArgumentException.class, () -> local.read("<ul><p>Wrong with $x$</p></ul>").execute());
        assertThrows(IllegalArgumentException.class,
                () -> local.read("<table><tr><td rowspan='0'>invalid</td></tr></table>").execute());
        var limited = importer(LOCAL).limits(new ImportLimits(1000, 1000, 1000, 64, 1000, 2, 20, 10_000)).build();
        assertThrows(IllegalArgumentException.class, () -> limited.read(BAD_TABLE).execute());
    }

    private static ContentImporter.Builder importer(ProcessingPolicy value) {
        return ContentImporter.builder().defaults(ContentOptions.builder().format(ContentOptions.Format.MARKDOWN)
                        .rawHtml(true).formulas(true).build()).processingPolicy(value)
                .formulaProcessor((tex, display, size, rgb, segments) -> new InlineVector(FORMULA, tex, rgb, ""));
    }
}
