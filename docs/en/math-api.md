# Optional mathematics API

`export4j-math` provides bounded TeX conversion and opt-in Markdown mathematics. The math modules are available from `0.1.0-rc.4`. The expanded formula support described below is available in the local RC5 candidate. [RC4 release notes](releases/0.1.0-rc.4.md)

## Export Markdown to PDF and Word

Use `com.mirakyux.export4j:export4j-starter` to recognize formulas in Markdown. This example works with released RC4 and the RC5 candidate. PDF contains vector formulas, and DOCX contains native editable equations.

```java
import com.mirakyux.export4j.Export4j;
import java.nio.file.Path;

try (var export = Export4j.builder().build()) {
    var document = export.markdown("The result is $x=\\frac{a+b}{c}$.");
    document.pdf(Path.of("report.pdf"));
    document.docx(Path.of("report.docx"));
}
```

The PDF uses installed fonts for body text. For fixed fonts, mixed HTML tables or per-target fallbacks, see the [Starter guide](easy-export-api.md) and [MathContent](rich-content-api.md).

## Direct conversion

| Use | Artifact | Entry point |
| --- | --- | --- |
| TeX vector outlines | `export4j-math-core` | `TexVectorMath.vector(...)` |
| Visual formulas in semantic Markdown and HTML | `export4j-math-web` | `ContentImporter.builder().formulaProcessor(VisualMathContent.processor())` |
| Editable Word formula trees | `export4j-math-docx` | `DocxTexMath.parse(...)` |
| Whole Markdown or HTML documents with editable Word equations | `export4j-math-docx-web` | `DocxMathContent.read(...)`, `DocxAdapter.writeMath(...)` |
| Shared source with both output targets | `export4j-math` | `TexMath`, `MarkdownMath`, `MathContent` |

Formula types use subpackages of `com.mirakyux.export4j.math`. The `api` package provides `MathOptions` and `MathException`. The `core` package provides `TexVectorMath` and `MathTextFonts`. Use `VisualMathContent` from `web`, `DocxTexMath` from `docx`, and `DocxMathContent` from `docx.web`.

Use the BOM to align Export4j module versions.

```kotlin
dependencies {
    implementation(platform("com.mirakyux.export4j:export4j-bom:0.1.0-rc.4"))
    implementation("com.mirakyux.export4j:export4j-math")
}
```

```java
import com.mirakyux.export4j.math.api.MathOptions;
import com.mirakyux.export4j.math.TexMath;

var options = MathOptions.builder().fontSize(14).display(true).build();
var vector = TexMath.vector("\\frac{a+b}{c}", options);
var nativeMath = TexMath.docx("\\frac{a+b}{c}", options);
```

`vector` returns the existing `InlineVector` for mixed paragraphs, headings, ordered/unordered items, cells and explicit HTML resource registration. PDF/SVG/PNG use shared layout and actual curves. No TeX installation, browser, Office or printing service runs in production. Formulas remain atomic; this direct conversion does not scale them to fit. Callers explicitly supply body fonts and adequate fixed line height.

Coordinates and vector font size are points, relative to the baseline. Reading text retains TeX, with CR/LF/tab changed to spaces. Original Markdown ranges remain available separately. ActualText, search and character selection are distinct capabilities. `docx` returns editable `DocxMath`; its size inherits the paragraph, and this tree does not automatically render through PDF layout.

## Export Markdown or HTML to editable Word documents

Use `export4j-math-docx-web` with the same-version BOM. `DocxMathContent.read` compiles body content, tables and supported TeX equations into a `DocxMathDocument`. `DocxAdapter.writeMath` writes to a caller-owned stream. Word lays out equations and pages. The `read` configuration callback accepts import styles, metadata, page settings, images and limits. Unsupported TeX and limit violations fail compilation. Use `MathContent` when you need formula width preflight or image fallback. [Rich content and cross-format formulas](rich-content-api.md)

```java
import com.mirakyux.export4j.adapter.docx.DocxAdapter;
import com.mirakyux.export4j.math.docx.web.DocxMathContent;
import com.mirakyux.export4j.model.ContentOptions;
import java.nio.file.Files;
import java.nio.file.Path;

var document = DocxMathContent.read("# Report\n\nThe result is $x^2$.", ContentOptions.Format.MARKDOWN);
var adapter = DocxAdapter.builder().lineSpacing(DocxAdapter.LineSpacing.OBJECTS_AT_LEAST).build();
try (var output = Files.newOutputStream(Path.of("report.docx"))) {
    adapter.writeMath(document, output);
}
```

## Import Markdown

```java
import com.mirakyux.export4j.math.MarkdownMath;
import com.mirakyux.export4j.model.ParagraphFormat;

var math = MarkdownMath.builder().options(options).build();
var pdfInput = math.vector("The result is $x^2$.", importer -> importer.paragraphFormat(
        ParagraphFormat.builder().fontSize(12).lineHeight(48).build()));
var wordInput = math.docx("The result is $x^2$.");
// Lay out pdfInput.document() with explicit fonts.
// Write wordInput.document() through DocxAdapter.writeMath.
```

Each call uses a fresh importer builder and invokes the callback synchronously. Results include the document, ordinary Markdown `importReport`, formula `degradations`, and source `formulas`. Process both diagnostic channels.

Single-dollar delimiters stay on one line, require non-space inner boundaries and cannot close immediately before a digit. Adjacent formulas such as `$a$$b$` have separate source ranges. Double-dollar blocks must stand on their own lines and may contain multiline TeX. Code, whole links/images, reference definitions, raw HTML tags and HTML blocks are excluded. Backslash parity is respected. This convention reduces currency ambiguity; unmatched delimiters stay ordinary Markdown. It is neither inference nor OCR.

`scan(source)` returns delimiter-inclusive, original UTF-16 half-open ranges. Each imported occurrence occupies one U+FFFC slot. Repeated TeX binds independently in headings, ordered/unordered items, body paragraphs and cells. Mixed images/vectors remain intact; native header equations use actual physical cell anchors. Unsupported source structures still fail explicitly.

## Supported subset and limits

This table applies to the RC5 candidate. Empty-base scripts include `^{14}`, `_2` and combined subscript/superscript forms. PDF renders the original TeX. DOCX writes editable OMML with an empty base.

| Syntax | Vector output | Native Word output |
| --- | --- | --- |
| Symbols and Greek letters | Built-in argument-free symbol commands and their single-symbol Unicode mappings. For example, `357.69±44.51^{1)}` produces the same outlines as the `\pm` spelling and retains the original reading text | W3C single-character symbol mappings and valid Unicode. Both spellings of the plus-minus sign produce editable math text |
| Fractions, indexed roots and scripts | `\frac`, `\dfrac`, `\tfrac` and `\sqrt` with braced arguments, plus scripts | `\frac`, `\sqrt` and scripts. Forced-size `\dfrac` and `\tfrac` remain unsupported |
| `\text` and `\textrm` | Bundled fonts cover the supported ASCII subset. `MathTextFonts` can supply supported Unicode text | Supported |
| `\mathrm`, `\mathit` and `\mathbf` | Bounded math styles | Supported, with `\textbf` and `\textit` also available |
| Accents such as `\hat`, `\bar`, `\vec` and `\dot`, plus `\overline` and `\underline` | Vector marks, including `\widehat` and `\widetilde` | Native `m:acc` accents and `m:bar` bars |
| Functions and limits such as `\sin`, `\arctan`, `\lg`, `\det`, `\Pr` and `\limsup` | Built-in functions and limits | Native functions when an operand is present. Formula mode and supported directives select limit placement |
| `\sum`, `\prod`, `\int`, `\iint` and `\oint` | Operators with limits | Native `m:nary` with one following math term and its scripts as the operand |
| `\left` and `\right`, `matrix`, `pmatrix`, `bmatrix`, `Bmatrix`, `vmatrix`, `Vmatrix` and `cases` | Paired delimiters and rectangular matrices. At most 64 cells per expression, with two columns for `cases` | Native `m:d` and `m:m` with the same shape and cell limits |
| User-defined macros, external resources, arbitrary font or size commands | Rejected | Rejected |

Word functions and large operators consume one following math term. Braces, matched parentheses or brackets, and `\left` with `\right` can group an entire operand. Use `\sin{xy}` or `\sum_{i=1}^n{a_i b_i}` to bind a compound operand. Later terms stay in order outside the operand. Source size, nesting depth, commands and matrix cells remain bounded for each formula.

Supply explicit physical fonts for Unicode text in `\text`/`\textrm`:

```java
import com.mirakyux.export4j.math.core.MathTextFonts;

var textFonts = MathTextFonts.of(explicitStaticFontBytes);
var withUnit = TexMath.vector("24\\text{岁}", options, textFonts);
// MathContent.builder().textFonts(textFonts) accepts the same configuration.
```

This extends only literal text groups, not ordinary TeX math syntax. Supported text is left-to-right BMP Latin, Han, Kana, Hangul, Greek, Cyrillic and common characters. Combining characters, complex scripts, supplementary characters and controls are rejected. Font order is the explicit per-character missing-glyph fallback order; missing coverage fails. The configuration accepts at most eight static standalone TrueType/OpenType CFF fonts, 32 MiB each and 64 MiB combined. TTC, variable, restricted, bitmap-only and no-subsetting fonts are rejected. Callers still need permission to use their fonts. Without explicit fonts, text groups retain the fixed-font ASCII subset.

Per-formula hard ceilings in `MathOptions` may only be tightened: 1,024 source UTF-16 units, depth 16, 256 commands, 2,048 captured paths, 10,000 captured/final segments, extent 1,024 pt and font size 6–72 pt.

Document totals are separate configurable budgets. `MarkdownMath` defaults to 1,048,576 input UTF-16 units, 256 formulas and 400,000 total vector segments; `maxInputLength`, `maxFormulas` and `maxTotalSegments` may raise these to explicit positive values. Configure the corresponding `MarkdownImporter.limits(...)` in the import callback as well, since raising scanner capacity does not bypass downstream input/output budgets. `MathContent` uses `ImportLimits.DEFAULT`, 1,000 formulas and 1,000,000 vector segments by default, adjustable through `limits`, `maxFormulas` and `maxVectorSegments`. Higher document totals never increase per-formula hard ceilings. Existing native DOCX tree/package limits still apply.

Strict failure is the default. `MarkdownMath.builder().fallback(MarkdownMath.Fallback.KEEP_SOURCE)` explicitly retains an unsupported formula as escaped literal text and reports its original range/reason. `MathException.reason()` distinguishes invalid syntax, unsupported syntax, limits and rendering failures. Messages are redacted; retained causes are for internal diagnostics. Limits and cancellation/timeouts never enter fallback. Wrap the entire call in `ExecutionContext.execute` to propagate cooperative controls, including lock waiting. Third-party parsing and Java2D calls observe cancellation at their next checkpoint; this is not a preemptive hostile-input sandbox.

## Resources and distribution

Vector preparation serializes library calls and caches the mathematical fonts shipped with the pinned JLaTeXMath version. Code sharing JLaTeXMath in the same JVM must keep the upstream global command, font, DPI, size and scaling settings at their defaults. Known overrides cause conversion to fail.

`MathTextFonts.of` privately snapshots encoded font bytes for the lifetime of that configuration and any compiler retaining it. Construction validates without shared font-cache retention; each conversion requiring text outlines parses physical fonts locally, without system registration or a cross-document parsed-font cache. Release the configuration and compiler references to release the byte snapshots; this is not an expiring cache.

JLaTeXMath 1.0.7 is a private runtime dependency of the optional module. Its license is **GPL-2.0-or-later with the original upstream linking exception**, not LGPL or a standard Classpath exception. Original library/font terms remain intact. The math JAR embeds the fixed upstream sources JAR and original Maven build POMs; see [dependencies (Chinese)](../dependencies.md). No shaded/replaced upstream classes are introduced.

Run `./gradlew build sbom publishLocalBundle :examples:math`, then `python scripts/verify_math.py` using the pinned verification environment and Poppler. On Windows use `.\gradlew.bat`. See [verification (Chinese)](../verification/math.md) for actual results and [ADR0113 (Chinese)](../adr/0113-optional-bounded-math.md) for boundaries.
