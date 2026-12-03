# Versions and current status

This page separates the published candidate, development source, and historical verification. Use the [documentation index](README.md) for API guides and the [capability matrix](capabilities-api.md) for exact boundaries.

## Choose a version

| Version | Where to obtain it | Before using it |
| --- | --- | --- |
| `0.1.0-rc.4` | Maven Central, 29 libraries and the BOM | Current candidate. See the [RC4 notes](releases/0.1.0-rc.4.md) for dependency selection and migration |
| `0.1.0-rc.5` | Build from `develop` into a local Maven repository | Local builds and isolated consumers have been verified. See the [RC5 candidate notes](releases/0.1.0-rc.5.md) for equations, import policies, and upgrade details |
| `0.1.0-rc.3` | Maven Central, 16 libraries and the BOM | Previous candidate. See the [RC3 notes](releases/0.1.0-rc.3.md) for feature coverage |
| `develop` / `0.1.0-SNAPSHOT` | Build from source. The default local repository is `build/repository/` | To evaluate the current source, follow [local build and consumption](releasing.md#local-verification) |
| `0.0.0-verification-*` | The isolated local repository named in a verification record | Identifies one tested artifact batch and its hashes; it is not a release installable from Central |

Java 21 is required. A BOM aligns modules from the same batch. The optional local `export4j-designer` application and `examples` project are excluded from library publication and the BOM.

## Added in RC4

| Need | API | Conditions and evidence |
| --- | --- | --- |
| Configure fonts/styles once and export PDF/DOCX | [`export4j-starter` / `Export4j`](easy-export-api.md) | PDF can use installed fonts. Ordinary DOCX can export without font packages. XML supports sections, headers, and footers, and Java callers can export a `Document` directly. [Verification (Chinese)](../verification/easy-export.md) |
| Export a Java `Document` to one format | `PdfExport` in `export4j-starter-pdf` or `DocxExport` in `export4j-adapter-docx` | Select template, Web, and formula modules according to the input. [Module selection](easy-export-api.md#select-dependencies-by-output-format) |
| Pass DTOs, records, or JavaBeans directly | [`DocumentTemplate.render(Object)` / `Export4j.xml(String, Object)`](xml-template-api.md#java-objects) | Map methods remain available; record components/public getters and nested Lists/Maps share budgets. Preprocess nulls, dates, and other unsupported values. [Verification (Chinese)](../verification/easy-export.md#2026-11-14-dto-record-绑定补齐) |
| Declare per-block fonts, colors, parsing, and inherited defaults | [Source content blocks](content-blocks-api.md) | Java/XML select text, Markdown, or HTML explicitly, with formula/table switches. [Verification (Chinese)](../verification/content-blocks.md) |
| Recognize formulas and compile format-specific representations | [`export4j-math`](math-api.md) and [mixed content](rich-content-api.md) | Bounded TeX/Markdown, vector PDF and native Word mathematics; no OCR or full LaTeX execution. [Verification (Chinese)](../verification/rich-content.md) |
| Reuse fonts across exports and release idle entries | [Font caching](font-cache-api.md) | Bounded caches and parser leases, separate from PDFBox's system-font disk cache. [Lifecycle verification (Chinese)](../verification/font-cache.md) |
| Reuse parsed XML syntax | [`XmlTemplate.Syntax` / `Export4j.prepareXml`](xml-template-api.md#reusing-parsed-syntax) | Each execution applies its theme, resources, parser, data, and budgets. [Verification (Chinese)](../verification/architecture-convergence.md) |

The [browser playground](documentation-site.md#browser-template-playground) edits XML/JSON with an approximate preview. Java object binding runs in the JVM. Use the [local designer](designer.md) for Java-engine previews, resource bundles, and exports.

## Limits to check before integration

- Formula font-count, per-font byte, and aggregate byte limits report `LIMIT_EXCEEDED`, including when a `TEXT` fallback is configured. [Verification of the fix (Chinese)](../verification/easy-export.md#2026-11-19-修复结果)
- Register named roles and their variants with `fontRole(name, family)`. To use a business font for default glyph fallback, register it as a fallback candidate. Unknown roles and missing variants fail. [Business font roles](easy-export-api.md#stable-business-font-roles)
- PDF, DOCX, and HTML support is defined per entry point. DOCX and PDF pagination can differ. Business migrations still require verification with actual templates, fonts, images, and capacity settings.

See the [capability gaps](capability-gaps.md) for pending platform coverage, stable API/version work, and broader input compatibility. The [execution plan (Chinese)](../remaining-capabilities-plan.md) defines their order.

## Verification records

The local RC5 candidate passed the full build, isolated Gradle metadata and POM-only consumption, and output checks for the affected features. Published candidates and historical tests have their own records. [RC5 candidate verification](releases/0.1.0-rc.5.md) · [Published candidate record](releasing.md#published-candidate-record)

The [verification index](verification/README.md) connects topics to evidence. Stage records retain their original dates, inputs, tools, and limits. [ADRs (Chinese)](../adr/README.md) explain decisions; acceptance of a design does not prove complete output verification. Central publication, website deployment, and search-engine indexing are separate results.
