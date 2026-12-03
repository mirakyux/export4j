// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.math.docx;

import com.mirakyux.export4j.math.api.MathException;
import com.mirakyux.export4j.math.api.MathOptions;

import com.mirakyux.export4j.adapter.docx.DocxMath;
import com.mirakyux.export4j.model.ExecutionContext;
import com.mirakyux.export4j.model.ExecutionException;
import com.mirakyux.export4j.model.ExecutionOptions;
import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TexToDocxTest {
    @Test void producesEditableFractionRadicalAndCombinedScripts() {
        var actual = parse("\\frac{x_1^2}{\\sqrt[3]{y}}");
        var expected = new DocxMath.Fraction(
                new DocxMath.SubSuperscript(italic("x"), plain("1"), plain("2")),
                new DocxMath.Radical(italic("y"), Optional.of(plain("3"))));
        assertEquals(expected, actual);
        assertEquals(new DocxMath.Fraction(italic("a"), italic("b")), parse("\\frac a b"));
        assertEquals(new DocxMath.Superscript(italic("x"), italic("α")), parse("x^\\alpha"));
    }

    @Test void explicitInnerStylesOverrideTheirLexicalOuterStyle() {
        assertEquals(new DocxMath.Sequence(List.of(
                new DocxMath.Run("x", DocxMath.Style.BOLD),
                new DocxMath.Run("y", DocxMath.Style.ITALIC),
                new DocxMath.Run("z", DocxMath.Style.BOLD))), parse("\\mathbf{x\\mathit{y}z}"));
        assertEquals(new DocxMath.Fraction(new DocxMath.Run("x", DocxMath.Style.BOLD),
                new DocxMath.Run("y", DocxMath.Style.BOLD)), parse("\\mathbf{\\frac{x}{y}}"));
    }

    @Test void leadingScriptsHaveAnEmptyNativeBase() {
        var empty = new DocxMath.Sequence(List.of());
        var digits = new DocxMath.Sequence(List.of(plain("1"), plain("4")));
        assertEquals(new DocxMath.Superscript(empty, digits), parse("^{14}"));
        assertEquals(new DocxMath.Subscript(empty, plain("2")), parse("_2"));
        assertEquals(new DocxMath.SubSuperscript(empty, plain("2"), digits), parse("^{14}_2"));
        assertEquals(new DocxMath.SubSuperscript(empty, plain("2"), digits), parse("_2^{14}"));
        assertEquals(new DocxMath.Fraction(new DocxMath.Superscript(empty, digits), new DocxMath.Subscript(empty, plain("2"))),
                parse("\\frac{^{14}}{_2}"));
    }

    @Test void textWhitespaceEscapesAndSupplementaryCharactersRemainExact() {
        assertEquals(new DocxMath.Run("rate  = 5% & x_1 $", DocxMath.Style.NORMAL_TEXT),
                parse("\\text{rate  = 5\\% \\& x\\_1 \\$}"));
        assertEquals(new DocxMath.Run("汉😀 𝑥", DocxMath.Style.NORMAL_TEXT), parse("\\text{汉😀 𝑥}"));
        assertEquals(italic("𝑥"), parse("𝑥"));
        assertEquals(new DocxMath.Function(plain("sin"), italic("x")), parse("\\sin x"));
        assertEquals(new DocxMath.Sequence(List.of(italic("α"), plain("≤"), plain("Γ"))), parse("\\alpha \\leq \\Gamma"));
    }

    @Test void namedOperatorsAndScriptsKeepNativeMathematicalScope() {
        assertEquals(new DocxMath.Sequence(List.of(new DocxMath.Function(plain("arcsin"), italic("x")),
                plain("+"), new DocxMath.Function(plain("gcd"), italic("y")))),
                parse("\\arcsin x+\\gcd y"));
        var empty = new DocxMath.Sequence(List.of());
        var condition = new DocxMath.Sequence(List.of(italic("i"), plain("="), plain("1")));
        var sum = new DocxMath.Nary(DocxMath.Operator.SUM, Optional.of(condition), Optional.of(italic("n")),
                new DocxMath.Subscript(italic("x"), italic("i")), DocxMath.LimitLocation.UNDER_OVER, true);
        assertEquals(sum, DocxTexMath.parse("\\sum_{i=1}^n x_i", MathOptions.DEFAULT.withDisplay(true)));
        assertEquals(new DocxMath.Sequence(List.of(sum, italic("y"), plain("+"), plain("1"))),
                DocxTexMath.parse("\\sum_{i=1}^n x_i y+1", MathOptions.DEFAULT.withDisplay(true)));
        var product = new DocxMath.Nary(DocxMath.Operator.PRODUCT, Optional.empty(), Optional.empty(),
                new DocxMath.Sequence(List.of(italic("a"), plain("+"), italic("b"))),
                DocxMath.LimitLocation.SUB_SUP, false);
        assertEquals(product, parse("\\prod {a+b}"));
        assertEquals(new DocxMath.Nary(DocxMath.Operator.DOUBLE_INTEGRAL, Optional.of(plain("0")), Optional.of(plain("1")),
                        empty, DocxMath.LimitLocation.SUB_SUP, false), parse("\\iint^1_0"));
        assertEquals(new DocxMath.Nary(DocxMath.Operator.CONTOUR_INTEGRAL, Optional.of(italic("C")), Optional.empty(),
                        empty, DocxMath.LimitLocation.UNDER_OVER, false), parse("\\oint_C\\limits"));
        assertEquals(new DocxMath.LowerLimit(plain("lim inf"), italic("n")), parse("\\liminf\\limits_n"));
        assertEquals(new DocxMath.Subscript(plain("inf"), italic("n")), parse("\\inf_n"));
        var fixedParentheses = new DocxMath.Delimiter("(", ")", "|", List.of(italic("x")), false, DocxMath.DelimiterShape.MATCH);
        assertEquals(new DocxMath.Function(plain("cos"), fixedParentheses), parse("\\cos(x)"));
    }

    @Test void fencesMatricesAndAccentsUseEditableNativeNodes() {
        assertEquals(new DocxMath.Delimiter("⌊", "⌉", new DocxMath.Delimiter("|", "", italic("x"))),
                parse("\\left\\lfloor\\left|x\\right.\\right\\rceil"));
        var rows = List.<List<DocxMath>>of(List.of(italic("a"), italic("b")), List.of(italic("c"), italic("d")));
        var matrix = new DocxMath.Matrix(rows, List.of(DocxMath.ColumnAlignment.CENTER, DocxMath.ColumnAlignment.CENTER),
                DocxMath.BaseAlignment.CENTER);
        assertEquals(new DocxMath.Delimiter("(", ")", matrix), parse("\\begin{pmatrix}a&b\\\\c&d\\end{pmatrix}"));
        assertEquals(new DocxMath.Delimiter("‖", "‖", matrix), parse("\\begin{Vmatrix}a&b\\\\c&d\\end{Vmatrix}"));
        var cases = new DocxMath.Matrix(rows, List.of(DocxMath.ColumnAlignment.LEFT, DocxMath.ColumnAlignment.LEFT),
                DocxMath.BaseAlignment.CENTER);
        assertEquals(new DocxMath.Delimiter("{", "", cases), parse("\\begin{cases}a&b\\\\c&d\\end{cases}"));
        assertEquals(new DocxMath.Superscript(new DocxMath.Accent(italic("x"), "\u0302"), plain("2")),
                parse("\\hat{x}^2"));
        assertEquals(new DocxMath.Accent(italic("x"), "\u20d7"), parse("\\vec{x}"));
        assertEquals(new DocxMath.Bar(new DocxMath.Sequence(List.of(italic("x"), italic("y"))), DocxMath.BarPosition.ABOVE),
                parse("\\overline{xy}"));
        assertEquals(new DocxMath.Bar(italic("x"), DocxMath.BarPosition.BELOW), parse("\\underline{x}"));
    }

    @Test void looksUpScalarMathCommandsWithoutFlatteningStructuredOperators() {
        assertEquals(new DocxMath.Sequence(List.of(italic("ϝ"), plain("↪"), plain("□"), plain("⩾"), plain("∴"))),
                parse("\\digamma\\hookrightarrow\\square\\geqslant\\therefore"));
        assertEquals(new DocxMath.Sequence(List.of(italic("ϵ"), italic("ε"), plain("∈"), plain("Υ"), plain("≠"))),
                parse("\\epsilon\\varepsilon\\in\\Upsilon\\neq"));
        assertEquals(new DocxMath.Run("ϝ", DocxMath.Style.BOLD), parse("\\mathbf{\\digamma}"));
        assertEquals(new DocxMath.Superscript(plain("2"), plain("∘")), parse("2^{\\circ}"));
        for (String tex : List.of("\\bigvee_i", "\\overbrace{x+y}", "\\not =")) {
            failure(tex, MathException.Reason.UNSUPPORTED_SYNTAX);
        }
    }

    @Test void literalGreekAndPlusMinusMatchTheStylesOfTheirCommands() {
        var expected = new DocxMath.Sequence(List.of(italic("α"), plain("±"), plain("Γ"), plain("∓"), italic("ϵ")));
        assertEquals(expected, parse("α±Γ∓ϵ"));
        assertEquals(expected, parse("\\alpha\\pm\\Gamma\\mp\\epsilon"));
        assertEquals(parse("\\mathbf{\\alpha\\pm\\Gamma}"), parse("\\mathbf{α±Γ}"));
    }

    @Test void literalLargeOperatorsReuseNativeLimitsAndOperandScope() {
        var commands = Map.of("∑", "\\sum", "∏", "\\prod", "∫", "\\int", "∬", "\\iint", "∮", "\\oint");
        String arguments = "\\limits_{i=1}^n x_i+y";
        for (var entry : commands.entrySet()) {
            assertEquals(parse(entry.getValue() + arguments), parse(entry.getKey() + arguments));
        }
        assertEquals(parse("\\sin\\sum_i x+1"), parse("\\sin∑_i x+1"));
    }

    @Test void consecutivePrimesKeepSeparateRunsWithoutGrowingTreeDepth() {
        var limited = MathOptions.builder().maxDepth(2).build();
        var prime = plain("′");
        assertEquals(new DocxMath.Superscript(italic("x"), prime), parse("x'"));
        assertEquals(new DocxMath.Superscript(italic("x"), new DocxMath.Sequence(Collections.nCopies(1_000, prime))),
                DocxTexMath.parse("x" + "'".repeat(1_000), limited));
        assertEquals(new DocxMath.SubSuperscript(italic("x"), italic("i"),
                        new DocxMath.Sequence(List.of(plain("1"), plain("2"), prime, prime, prime))),
                parse("x^{12}''_i'"));
        failure("x''^2", MathException.Reason.INVALID_SYNTAX);
    }

    @Test void rejectsUnmodeledConstructsRatherThanInventingWordSemantics() {
        for (var source : List.of("\\displaystyle x", "\\dfrac{x}{y}", "\\begin{align}a&b\\end{align}",
                "\\limits_x", "\\widehat{xy}", "\\!x", "x%comment", "\\text{a_b}")) {
            failure(source, MathException.Reason.UNSUPPORTED_SYNTAX);
        }
    }

    @Test void rejectsIncompleteMalformedAndDuplicateScriptArguments() {
        for (var source : List.of("", " ", "x^", "x_", "^", "_", "^^2", "^{14}^2", "_2_3", "x^a^b", "x_a_b", "x^{a", "x}",
                "\\frac{x}", "\\sqrt[2{x}", "\\sqrt[n^]]x", "\\text{unfinished", "\\", "\\frac{x}{y}}")) {
            failure(source, MathException.Reason.INVALID_SYNTAX);
        }
        failure("\ud800", MathException.Reason.INVALID_SYNTAX);
        failure("x\u0000y", MathException.Reason.INVALID_SYNTAX);
    }

    @Test void allRecursiveArgumentPathsAndCommandCountsAreBounded() {
        var depth = MathOptions.builder().maxDepth(3).build();
        for (var source : List.of("\\sqrt\\sqrt\\sqrt\\sqrt x", "\\frac\\frac\\frac a b c d",
                "x^{x^{x^{x}}}", "\\mathrm\\mathrm\\mathrm x", "\\sqrt[\\sqrt[\\sqrt[2]x]x]x")) {
            var error = assertThrows(MathException.class, () -> DocxTexMath.parse(source, depth));
            assertEquals(MathException.Reason.LIMIT_EXCEEDED, error.reason(), source);
        }
        var commands = MathOptions.builder().maxCommands(2).build();
        assertEquals(new DocxMath.Sequence(List.of(italic("α"), italic("β"))), DocxTexMath.parse("\\alpha\\beta", commands));
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("\\alpha\\beta\\gamma", commands)).reason());
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("\\unknown\\alpha\\beta", commands)).reason());
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("\\unknown{{{{x}}}}", depth)).reason());
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("x".repeat(5), MathOptions.builder().maxSourceLength(4).build())).reason());
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("^{14}", MathOptions.builder().maxSourceLength(4).build())).reason());
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("^{\\alpha\\beta}", MathOptions.builder().maxCommands(1).build())).reason());
    }

    @Test void structuredCommandsRequireBalancedFencesRectangularRowsAndFiniteBudgets() {
        for (String source : List.of("\\left(x", "x\\right)", "\\begin{matrix}a&b\\\\c\\end{matrix}",
                "\\begin{pmatrix}a\\end{matrix}", "\\begin{cases}a\\end{cases}", "\\begin{matrix}a&b",
                "\\sum\\limits_i\\nolimits", "\\int^", "\\vec")) {
            failure(source, MathException.Reason.INVALID_SYNTAX);
        }
        failure("\\begin{matrix}" + "x&".repeat(64) + "x\\end{matrix}", MathException.Reason.LIMIT_EXCEEDED);
        failure("\\left(".repeat(17) + "x" + "\\right)".repeat(17), MathException.Reason.LIMIT_EXCEEDED);
        failure("\\hat".repeat(17) + "x", MathException.Reason.LIMIT_EXCEEDED);
    }

    @Test void diagnosticsDoNotDiscloseInputAndCancellationCanInterruptParsing() throws IOException {
        var error = assertThrows(MathException.class, () -> parse("\\privateSecretCommand"));
        assertFalse(error.getMessage().contains("Secret"));
        assertEquals(MathException.Reason.UNSUPPORTED_SYNTAX, error.reason());
        var checks = new AtomicInteger();
        var cancelled = ExecutionOptions.builder().cancelled(() -> checks.incrementAndGet() > 8).build();
        var cancellation = assertThrows(ExecutionException.class,
                () -> ExecutionContext.execute(cancelled, () -> parse("x".repeat(100))));
        assertEquals(ExecutionException.Code.CANCELLED, cancellation.code());
        assertTrue(checks.get() > 8);
        assertEquals(italic("x"), parse("x"));
    }

    @Test void malformedPrefixesCannotHideLaterBudgets() {
        var commands = MathOptions.builder().maxCommands(1).build();
        for (String prefix : List.of("}", "\u0000", "\ud800", "\uffff")) {
            assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                    assertThrows(MathException.class, () -> DocxTexMath.parse(prefix + "\\alpha\\beta", commands)).reason());
            failure(prefix + "x", MathException.Reason.INVALID_SYNTAX);
        }
        assertEquals(MathException.Reason.LIMIT_EXCEEDED,
                assertThrows(MathException.class, () -> DocxTexMath.parse("}}}" + "{{{{x}}}}",
                        MathOptions.builder().maxDepth(3).build())).reason());
    }

    private static DocxMath parse(String source) { return DocxTexMath.parse(source, MathOptions.DEFAULT); }
    private static DocxMath.Run italic(String text) { return new DocxMath.Run(text, DocxMath.Style.ITALIC); }
    private static DocxMath.Run plain(String text) { return new DocxMath.Run(text, DocxMath.Style.PLAIN); }
    private static void failure(String source, MathException.Reason reason) {
        assertEquals(reason, assertThrows(MathException.class, () -> parse(source)).reason(), source);
    }
}
