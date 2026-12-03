// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.math.core;

import com.mirakyux.export4j.math.api.MathException;
import com.mirakyux.export4j.math.api.MathOptions;

import com.mirakyux.export4j.model.ExecutionContext;
import com.mirakyux.export4j.model.ExecutionException;
import com.mirakyux.export4j.model.ExecutionOptions;
import com.mirakyux.export4j.model.VectorResource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.scilab.forge.jlatexmath.TeXFormula;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TexVectorMathTest {
    @Test void formulasHaveCurvedOutlinesAndARealBaseline() {
        for (String tex : List.of("E=mc^2", "\\frac{-b\\pm\\sqrt{b^2-4ac}}{2a}",
                "\\sqrt[3]{x}", "\\sum_{i=1}^{n}i", "\\int_0^1 x^2dx",
                "\\alpha+\\beta=\\gamma", "\\left(x+y\\right)",
                "\\begin{pmatrix}a&b\\\\c&d\\end{pmatrix}",
                "f(x)=\\begin{cases}x^2&x\\geq0\\\\-x&x<0\\end{cases}")) {
            var vector = TexVectorMath.vector(tex, MathOptions.builder().fontSize(14).display(true).build());
            assertEquals(tex, vector.logicalText());
            var resource = vector.resource();
            assertTrue(resource.width() > 0);
            assertTrue(resource.ascent() > 0);
            assertTrue(resource.descent() >= 0);
            assertTrue(resource.segments().stream().anyMatch(segment -> segment.operation() == VectorResource.Operation.CURVE));
            for (var segment : resource.segments()) {
                for (int index = 0; index < segment.coordinates().size(); index += 2) {
                    assertTrue(segment.coordinates().get(index) >= 0 && segment.coordinates().get(index) <= resource.width());
                    assertTrue(segment.coordinates().get(index + 1) >= -resource.ascent()
                            && segment.coordinates().get(index + 1) <= resource.descent());
                }
            }
            assertThrows(UnsupportedOperationException.class, () -> resource.segments().clear());
        }
    }

    @Test void fractionsAndMatricesKeepVerticalExtentAndDisplayStyle() {
        var options = MathOptions.builder().fontSize(16).display(true).build();
        double plain = height(TexVectorMath.vector("x", options).resource());
        assertTrue(height(TexVectorMath.vector("\\frac{x}{y}", options).resource()) > plain * 1.4);
        assertTrue(height(TexVectorMath.vector("\\begin{bmatrix}a&b\\\\c&d\\end{bmatrix}", options).resource()) > plain * 1.4);
        assertTrue(height(TexVectorMath.vector("x_1^2", options).resource()) > plain);
        assertTrue(height(TexVectorMath.vector("\\sum_{i=1}^{n}i", options).resource())
                > height(TexVectorMath.vector("\\sum_{i=1}^{n}i", options.withDisplay(false)).resource()));
    }

    @Test void inlineReadingTextNormalizesOnlyAsciiWhitespace() {
        assertEquals("x + y", TexVectorMath.vector("x\n+\ty").logicalText());
        assertEquals("x  +y", TexVectorMath.vector("x\r\n+y").logicalText());
    }

    @Test void leadingScriptsKeepTheirSourceAndVerticalPlacement() {
        var upper = TexVectorMath.vector("^{14}");
        var lower = TexVectorMath.vector("_2");
        assertEquals("^{14}", upper.logicalText());
        assertEquals("_2", lower.logicalText());
        assertTrue(upper.resource().segmentCount() > 0);
        assertTrue(lower.resource().segmentCount() > 0);
        assertTrue(upper.resource().ascent() > lower.resource().ascent());
        assertTrue(lower.resource().descent() > upper.resource().descent());
        for (String tex : List.of("^{14}_2", "_2^{14}", "\\frac{^{14}}{_2}")) {
            assertEquals(tex, TexVectorMath.vector(tex).logicalText());
        }
        for (String tex : List.of("^", "_", "^^2", "^{14}{", "^{14}^2", "_2_3")) {
            assertEquals(MathException.Reason.INVALID_SYNTAX,
                    assertThrows(MathException.class, () -> TexVectorMath.vector(tex)).reason(), tex);
        }
        assertLimit("^{14}", MathOptions.builder().maxSourceLength(4).build());
        assertLimit("^{\\alpha\\beta}", MathOptions.builder().maxCommands(1).build());
        assertLimit("^{14}", MathOptions.builder().maxSegments(1).build());
    }

    @Test void supportedAsciiTextAndStylesUseExplicitBundledFonts() {
        for (String tex : List.of("\\text{mean value}=x", "\\textrm{rate}=r",
                "\\mathrm{abc}+\\mathit{x}")) {
            var vector = TexVectorMath.vector(tex);
            assertEquals(tex, vector.logicalText());
            assertTrue(vector.resource().segmentCount() > 0);
        }
    }

    @Test void drawsSymbolsFromDifferentBundledMathFonts() {
        for (String tex : List.of("\\square", "\\varnothing", "\\llbracket x \\rrbracket",
                "\\nsubseteq", "\\aleph", "x^{\\circ}")) {
            var vector = TexVectorMath.vector(tex);
            assertEquals(tex, vector.logicalText());
            assertTrue(vector.resource().segmentCount() > 0, tex);
        }
    }

    @Test void commonFunctionsAccentsAndMatrixFencesUseBundledOutlines() {
        for (String tex : List.of("\\arcsin x+\\ln y", "\\gcd(a,b)", "\\limsup_{n} x_n",
                "\\ddot x+\\hat{y}+\\vec{v}", "\\breve{u}+\\acute{a}+\\grave{e}+\\check{s}",
                "\\widehat{AB}+\\widetilde{xy}", "\\underline{\\mathbf{v}}", "\\iiint_V x",
                "\\left\\lceil x\\right\\rceil", "\\begin{Bmatrix}a&b\\end{Bmatrix}",
                "\\begin{vmatrix}a&b\\\\c&d\\end{vmatrix}", "\\begin{Vmatrix}v\\end{Vmatrix}")) {
            var vector = TexVectorMath.vector(tex);
            assertEquals(tex, vector.logicalText());
            assertTrue(vector.resource().segmentCount() > 0, tex);
        }
        assertTrue(height(TexVectorMath.vector("\\hat{x}").resource()) > height(TexVectorMath.vector("x").resource()));
    }

    @Test void unicodeMathAtomsPreserveReadingTextAndMatchNamedOutlines() {
        for (String[] pair : List.of(
                new String[] {"357.69±44.51^{1)}", "357.69\\pm 44.51^{1)}"},
                new String[] {"αx×β", "\\alpha x\\times\\beta"},
                new String[] {"x^∞≤y", "x^\\infty\\leq y"},
                new String[] {"∑_{i=1}^n i", "\\sum_{i=1}^n i"})) {
            var literal = TexVectorMath.vector(pair[0]);
            assertEquals(pair[0], literal.logicalText());
            assertEquals(TexVectorMath.vector(pair[1]).resource(), literal.resource(), pair[0]);
        }
    }

    @Test void unsupportedCommandsNeverReachMacroExpansionOrResourceLoading() {
        for (String tex : List.of("\\includegraphics{https://example.invalid/a}",
                "\\input{local-file}", "\\newcommand{\\a}{x}", "\\def\\a{\\a}",
                "\\href{https://example.invalid}{x}", "\\color{red}x", "\\fontsize{9999}{9999}x",
                "\\begin{unknown}x\\end{unknown}", "\\usepackage{amsmath}", "中文", "x%comment", "x$y")) {
            var failure = assertThrows(MathException.class, () -> TexVectorMath.vector(tex));
            assertEquals(MathException.Reason.UNSUPPORTED_SYNTAX, failure.reason());
            assertFalse(failure.getMessage().contains(tex));
        }
    }

    @Test void malformedAndUnbracedRecursiveConstructsAreRejectedBeforeParsing() {
        for (String tex : List.of("\\frac{x}\\frac{y}{z}", "\\sqrt\\sqrt{x}",
                "x^\\frac{x}{y}", "x^^2", "\\left(x", "\\begin{matrix}x&y\\\\z\\end{matrix}",
                "\\begin{pmatrix}x\\end{bmatrix}", "\\frac".repeat(100) + "x")) {
            assertThrows(MathException.class, () -> TexVectorMath.vector(tex));
        }
    }

    @Test void sourceCommandsDepthCellsAndActualGeometryAreLimited() {
        assertLimit("x".repeat(1025), MathOptions.DEFAULT);
        assertLimit("{".repeat(17) + "x" + "}".repeat(17), MathOptions.DEFAULT);
        assertLimit("\\quad ".repeat(3) + "x", MathOptions.builder().maxCommands(2).build());
        assertLimit("\\begin{matrix}" + "x&".repeat(64) + "x\\end{matrix}", MathOptions.DEFAULT);
        assertLimit("x+y", MathOptions.builder().maxPaths(1).build());
        assertLimit("x", MathOptions.builder().maxSegments(1).build());
        assertLimit("WWWW", MathOptions.builder().maxExtent(8).build());
        assertLimit("\\unknown " + "\\alpha ".repeat(3), MathOptions.builder().maxCommands(2).build());
        assertLimit("\\unknown " + "{".repeat(17) + "x" + "}".repeat(17), MathOptions.DEFAULT);
    }

    @Test void malformedPrefixesCannotHideLaterBudgets() {
        var commands = MathOptions.builder().maxCommands(1).build();
        for (String prefix : List.of("}", "\u0000", "\ud800", "\uffff")) {
            assertLimit(prefix + "\\alpha\\beta", commands);
            assertEquals(MathException.Reason.INVALID_SYNTAX,
                    assertThrows(MathException.class, () -> TexVectorMath.vector(prefix + "x")).reason());
        }
        assertLimit("}}}" + "{{{{x}}}}", MathOptions.builder().maxDepth(3).build());
    }

    @Test void concurrentCallsProduceIdenticalImmutableGeometry() throws Exception {
        var options = MathOptions.builder().fontSize(14).display(true).build();
        var expected = TexVectorMath.vector("\\frac{x_1^2+y_2^2}{\\sqrt{z}}", options);
        var tasks = new ArrayList<Callable<com.mirakyux.export4j.model.InlineVector>>();
        for (int index = 0; index < 12; index++) {
            tasks.add(() -> TexVectorMath.vector("\\frac{x_1^2+y_2^2}{\\sqrt{z}}", options));
        }
        try (var executor = Executors.newFixedThreadPool(4)) {
            for (var future : executor.invokeAll(tasks, 30, TimeUnit.SECONDS)) {
                assertFalse(future.isCancelled());
                assertEquals(expected, future.get(1, TimeUnit.SECONDS));
            }
        }
    }

    @Test void dependencyDpiOverrideCannotSilentlyChangePointUnits() {
        float original = TeXFormula.PIXELS_PER_POINT;
        try {
            TeXFormula.PIXELS_PER_POINT = 2;
            assertEquals(MathException.Reason.RENDERING_FAILED,
                    assertThrows(MathException.class, () -> TexVectorMath.vector("x")).reason());
        } finally {
            TeXFormula.PIXELS_PER_POINT = original;
        }
        assertTrue(TexVectorMath.vector("x").resource().width() > 0);
    }

    @Test void cancellationDuringGrammarOrDrawingPropagatesAndRestoresScope() throws Exception {
        for (int cancelAfter : new int[] {2, 20, 120}) {
            var checks = new java.util.concurrent.atomic.AtomicInteger();
            var options = ExecutionOptions.builder().cancelled(() -> checks.incrementAndGet() > cancelAfter).build();
            var failure = assertThrows(ExecutionException.class, () -> ExecutionContext.execute(options,
                    () -> TexVectorMath.vector("\\frac{x_1^2+y_2^2}{\\sqrt{z}}")));
            assertEquals(ExecutionException.Code.CANCELLED, failure.code());
            assertTrue(TexVectorMath.vector("x").resource().width() > 0);
        }
    }

    private static double height(VectorResource resource) { return resource.ascent() + resource.descent(); }
    private static void assertLimit(String tex, MathOptions options) {
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> TexVectorMath.vector(tex, options)).reason());
    }
}
