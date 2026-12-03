// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.backend.pdf;

import java.awt.image.BufferedImage;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.NumberFormatUtil;
import com.mirakyux.export4j.graphics.AffineTransform;
import com.mirakyux.export4j.graphics.DisplayDocument;
import com.mirakyux.export4j.graphics.DisplayPage;
import com.mirakyux.export4j.graphics.DocumentBackend;
import com.mirakyux.export4j.graphics.DocumentExtras;
import com.mirakyux.export4j.graphics.DrawCommand;
import com.mirakyux.export4j.graphics.FontFamily;
import com.mirakyux.export4j.graphics.PageBackend;
import com.mirakyux.export4j.graphics.PageWriter;
import com.mirakyux.export4j.graphics.Point;
import com.mirakyux.export4j.graphics.Rect;
import com.mirakyux.export4j.graphics.RgbColor;
import com.mirakyux.export4j.graphics.RgbImage;
import com.mirakyux.export4j.graphics.VectorPath;
import com.mirakyux.export4j.font.FontData;
import com.mirakyux.export4j.font.TrueTypeFontLoader;
import com.mirakyux.export4j.text.GlyphRun;
import com.mirakyux.export4j.text.PositionedGlyph;
import com.mirakyux.export4j.model.DocumentMetadata;
import com.mirakyux.export4j.model.ExecutionContext;

/**
 * PDFBox output backend, reusable concurrently with independent output streams.
 * Supports RGB with explicit per-paint alpha, standard-font Latin text and premeasured embedded TrueType glyph runs.
 * Performs no shaping or automatic layout. Output streams remain caller-owned.
 * Non-painting logical anchors embed the fixed font bundled with PDFBox; archival
 * output uses its configured anchor font. Both count toward the font byte budget.
 * Page sessions consume each DisplayPage immediately and do not retain it. PDFBox's
 * document, page tree and COS objects still grow with the number of converted pages;
 * temporary stream storage is not a constant-memory PDF writer.
 */
public final class PdfBackend implements DocumentBackend, PageBackend {
    private static final double MAX_PAGE_POINTS = 14_400;
    private final PdfLimits limits;
    private final PdfOptions options;
    private final PdfFontCache fontCache;

    /** Task-confined backend configuration; resulting backend owns no caller resources. */
    public static Builder builder() { return new Builder(); }
    public static final class Builder {
        private PdfLimits limits = PdfLimits.DEFAULT;
        private PdfOptions options = PdfOptions.DEFAULT;
        private PdfFontCache fontCache = PdfFontCache.defaultCache();
        private Builder() { }
        public Builder limits(PdfLimits value) { limits = Objects.requireNonNull(value, "limits"); return this; }
        public Builder options(PdfOptions value) { options = Objects.requireNonNull(value, "options"); return this; }
        /** Borrows a caller-owned parsed-font cache; closing the backend's sessions never closes it. */
        public Builder fontCache(PdfFontCache value) { fontCache = Objects.requireNonNull(value, "fontCache"); return this; }
        public Builder options(java.util.function.Consumer<PdfOptions.Builder> configure) {
            var value = PdfOptions.builder().storage(options.storage());
            options.encryption().ifPresent(value::encryption); options.archival().ifPresent(value::archival);
            options.accessibility().ifPresent(value::accessibility);
            configure.accept(value); return options(value.build());
        }
        public PdfBackend build() { return new PdfBackend(limits, options, fontCache); }
    }

    public PdfBackend() {
        this(PdfLimits.DEFAULT);
    }

    public PdfBackend(PdfLimits limits) {
        this(limits, PdfOptions.DEFAULT);
    }

    public PdfBackend(PdfLimits limits, PdfOptions options) {
        this(limits, options, PdfFontCache.defaultCache());
    }

    /** Uses explicit immutable budgets/options and borrows the supplied thread-safe font cache. */
    public PdfBackend(PdfLimits limits, PdfOptions options, PdfFontCache fontCache) {
        this.limits = Objects.requireNonNull(limits, "limits");
        this.options = Objects.requireNonNull(options, "options");
        this.fontCache = Objects.requireNonNull(fontCache, "fontCache");
    }

    @Override
    public void write(DisplayDocument document, OutputStream output) throws IOException {
        write(document, output, com.mirakyux.export4j.model.processing.ProcessingPolicy.STRICT);
    }

    public com.mirakyux.export4j.model.processing.ProcessingReport write(DisplayDocument document, OutputStream output,
            com.mirakyux.export4j.model.processing.ProcessingPolicy policy) throws IOException {
        return writeForConversion(document, output, "PDF", policy);
    }

    @Override
    public com.mirakyux.export4j.model.processing.ProcessingReport writeForConversion(DisplayDocument document, OutputStream output,
            String targetFormat, com.mirakyux.export4j.model.processing.ProcessingPolicy policy) throws IOException {
        try (var programs = new PdfFontPrograms(fontCache, false)) {
            return write(document, output, policy, programs, null, null, targetFormat);
        }
    }

    /** Spool sessions may borrow parsed programs; PDF fonts and every PDF document remain independent. */
    com.mirakyux.export4j.model.processing.ProcessingReport write(DisplayDocument document, OutputStream output,
            com.mirakyux.export4j.model.processing.ProcessingPolicy policy, PdfFontPrograms programs) throws IOException {
        return write(document, output, policy, programs, null);
    }

    com.mirakyux.export4j.model.processing.ProcessingReport write(DisplayDocument document, OutputStream output,
            com.mirakyux.export4j.model.processing.ProcessingPolicy policy, PdfFontPrograms programs,
            PdfImagePrograms imagePrograms) throws IOException {
        return write(document, output, policy, programs, imagePrograms, null, "PDF");
    }

    /** Consumes one finalized page while its document and borrowed font programs are still owned here.
     * The serialization output is measured/discarded by the caller; saving follows the ordinary path
     * so font subsets and the exact serialized-page byte budget retain their existing meaning.
     */
    void withRenderedPage(DisplayDocument document, OutputStream serialization, PdfFontPrograms programs,
            PdfImagePrograms imagePrograms, RenderedPageConsumer consumer) throws IOException {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(consumer, "consumer");
        if (document.pages().size() != 1) { throw new IllegalArgumentException("one rendered page is required"); }
        write(document, serialization, com.mirakyux.export4j.model.processing.ProcessingPolicy.STRICT,
                programs, imagePrograms, consumer, "PDF");
    }

    @FunctionalInterface
    interface RenderedPageConsumer {
        void accept(PDPage page) throws IOException;
    }

    private com.mirakyux.export4j.model.processing.ProcessingReport write(DisplayDocument document, OutputStream output,
            com.mirakyux.export4j.model.processing.ProcessingPolicy policy, PdfFontPrograms programs,
            PdfImagePrograms imagePrograms, RenderedPageConsumer consumer, String targetFormat) throws IOException {
        Objects.requireNonNull(document, "document"); Objects.requireNonNull(policy, "policy");
        var issues = new java.util.ArrayList<com.mirakyux.export4j.model.processing.ProcessingIssue>();
        var pages = new java.util.ArrayList<DisplayPage>();
        for (var page : document.pages()) {
            pages.add(new DisplayPage(page.size(), com.mirakyux.export4j.graphics.core.GraphicsResources.mapPaints(page.commands(),
                    paint -> PdfPaintWriter.prepare(paint, options.archival().map(PdfArchival::target).orElse(null), targetFormat, policy, issues))));
        }
        document = new DisplayDocument(document.metadata(), pages, document.extras(), document.accessibility());
        Objects.requireNonNull(output, "output");
        preflight(document);
        try (PDDocument pdf = createDocument(document.metadata())) {
            if (programs != null && programs.reusesSubsets()) { programs.subsets().begin(document.pages(), this::anchorFontData); }
            if (options.archival().isPresent()) { options.archival().orElseThrow().configure(pdf, document.metadata(), document.extras()); }
            Map<FontFamily, PDType1Font> fonts = new EnumMap<>(FontFamily.class);
            Map<String, PDFont> embedded = new HashMap<>();
            var glyphMappings = new PdfGlyphMappingCache();
            var images = new ImageCache(imagePrograms);
            var tags = options.accessibility().isPresent() ? new PdfTagWriter(document) : null;
            for (int pageIndex = 0; pageIndex < document.pages().size(); pageIndex++) {
                com.mirakyux.export4j.model.ExecutionContext.progress("PDF_PAGE", "", pageIndex, pageIndex, document.pages().size());
                renderPage(pdf, document.pages().get(pageIndex), pageIndex, fonts, embedded, images, tags, programs, glyphMappings);
            }
            PdfExtrasWriter.write(pdf, document.extras());
            if (tags != null) { tags.finish(pdf); }
            finishFonts(embedded);
            protect(pdf);
            // Explicitly shield borrowed streams from implementation-specific close behavior.
            save(pdf, output);
            if (programs != null && programs.reusesSubsets()) { programs.subsets().remember(); }
            if (consumer != null) {
                ExecutionContext.checkpoint();
                consumer.accept(pdf.getPage(0));
            }
        } catch (PdfRenderException failure) {
            if (programs != null) { programs.discard(); }
            throw failure;
        } catch (IOException failure) {
            if (programs != null) { programs.discard(); }
            throw new PdfRenderException(PdfErrorCode.OUTPUT_FAILED, -1, -1,
                    "PDF output failed", failure);
        } catch (RuntimeException | Error failure) {
            if (programs != null) { programs.discard(); }
            throw failure;
        } finally {
            if (programs != null) { programs.releasePage(); }
        }
        return new com.mirakyux.export4j.model.processing.ProcessingReport(com.mirakyux.export4j.model.processing.ProcessingReport.Phase.ACTUAL, issues);
    }

    /**
     * Opens a caller-thread PDF session. Encryption uses the configured AES-256 permissions;
     * archival output keeps the static PDF/A-2b subset and rejects passive links and standard-font text.
     * Pages are converted synchronously; PDF bytes are saved only by explicit finish. Output remains borrowed.
     */
    @Override
    public PageWriter open(DocumentMetadata metadata, OutputStream output) throws IOException {
        Objects.requireNonNull(metadata, "metadata");
        Objects.requireNonNull(output, "output");
        ExecutionContext.checkpoint();
        if (options.accessibility().isPresent()) { throw new IOException("PDF/UA requires a complete semantic DisplayDocument; page sessions have no logical tree"); }
        var budget = new BudgetState(DocumentExtras.EMPTY);
        return new PdfPageWriter(createDocument(metadata), metadata, output, budget);
    }

    private void protect(PDDocument pdf) throws IOException {
        if (options.encryption().isEmpty()) { return; }
        var encryption = options.encryption().orElseThrow();
        var permissions = new org.apache.pdfbox.pdmodel.encryption.AccessPermission();
        var requested = encryption.permissions();
        permissions.setCanPrint(requested.print());
        permissions.setCanPrintFaithful(requested.print());
        permissions.setCanModify(requested.modify());
        permissions.setCanExtractContent(requested.extract());
        permissions.setCanModifyAnnotations(requested.annotations());
        permissions.setCanFillInForm(requested.forms());
        permissions.setCanAssembleDocument(requested.assemble());
        var policy = new org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy(encryption.ownerPassword(), encryption.userPassword(), permissions);
        policy.setEncryptionKeyLength(256);
        policy.setPreferAES(true);
        pdf.protect(policy);
    }

    private void save(PDDocument pdf, OutputStream output) throws IOException {
        // Object-stream packing builds an additional index over the complete PDF object graph.
        // Write dictionaries separately; existing content and image stream compression is unchanged.
        pdf.save(new BorrowedOutputStream(output), org.apache.pdfbox.pdfwriter.compress.CompressParameters.NO_COMPRESSION);
    }

    private PDDocument createDocument(DocumentMetadata metadata) {
        var pdf = new PDDocument(options.storage() == PdfOptions.Storage.TEMP_FILE
                ? org.apache.pdfbox.io.IOUtils.createTempFileOnlyStreamCache() : org.apache.pdfbox.io.IOUtils.createMemoryOnlyStreamCache());
        pdf.getDocumentInformation().setTitle(metadata.title());
        pdf.getDocumentInformation().setAuthor(metadata.author());
        pdf.getDocumentInformation().setCreator("Export4j");
        return pdf;
    }

    private void preflight(DisplayDocument document) throws PdfRenderException {
        if (document.accessibility().children().isEmpty() == options.accessibility().isPresent()) {
            throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, -1, -1, "PDF/UA target and explicit accessibility tree must be selected together");
        }
        if (options.accessibility().isPresent()) {
            if (document.metadata().title().isBlank() || !document.extras().equals(DocumentExtras.EMPTY)) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, -1, -1, "PDF/UA requires a title and currently rejects interactive extras without object tagging"); }
            for (var page : document.pages()) { for (var command : page.commands()) { if (command instanceof DrawCommand.Text) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, -1, -1, "PDF/UA requires explicit embedded fonts or outlined text"); } } }
        }
        if (document.pages().size() > limits.maxPages()) {
            throw budget(-1, -1, "page budget exceeded");
        }
        var state = new BudgetState(document.extras());
        for (var page : document.pages()) { state.accept(page); }
    }

    /** Per-session cumulative counters; holds no DisplayPage or command references. */
    private final class BudgetState {
        private int pages;
        private long commandCount;
        private long imagePixels;
        private long textCodePoints;
        private long pathSegments;
        private final Set<String> fontIds = new HashSet<>();
        private long fontBytes;
        private long colorBytes, gradientStops;
        private final Set<String> colorProfiles = new HashSet<>();

        private BudgetState(DocumentExtras extras) throws PdfRenderException {
            fontBytes = PdfExtrasWriter.preflight(extras, limits, fontIds);
        }

        private void accept(DisplayPage page) throws PdfRenderException {
            ExecutionContext.checkpoint();
            int pageIndex = pages;
            if (pages >= limits.maxPages()) { throw budget(pageIndex, -1, "page budget exceeded"); }
            if (page.size().width() > MAX_PAGE_POINTS || page.size().height() > MAX_PAGE_POINTS) {
                throw new PdfRenderException(PdfErrorCode.INVALID_GEOMETRY, pageIndex, -1,
                        "PDF page dimensions must not exceed 14400 pt");
            }
            checkedFloat(page.size().width(), pageIndex, -1);
            checkedFloat(page.size().height(), pageIndex, -1);
            acceptCommands(page.commands(), pageIndex, 0);
            pages++;
        }

        private void acceptCommands(List<DrawCommand> commands, int pageIndex, int nesting) throws PdfRenderException {
            if (nesting > 32) { throw budget(pageIndex, -1, "nested paint depth exceeded"); }
            if (commands.size() > limits.maxCommands() - commandCount) {
                throw budget(pageIndex, -1, "command budget exceeded");
            }
            commandCount += commands.size();
            int depth = 0;
            for (int index = 0; index < commands.size(); index++) {
                ExecutionContext.checkpoint();
                DrawCommand command = commands.get(index);
                if (command instanceof DrawCommand.Save && ++depth > limits.maxStateDepth()) {
                    throw budget(pageIndex, index, "graphics state depth exceeded");
                } else if (command instanceof DrawCommand.Restore) {
                    depth--;
                } else if (command instanceof DrawCommand.Group group) {
                    if (options.archival().filter(value -> value.target() == PdfArchival.Profile.A1B).isPresent()) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, pageIndex, index, "PDF/A-1 forbids transparency groups"); }
                    acceptCommands(group.commands(), pageIndex, nesting + 1);
                } else if (command instanceof DrawCommand.Blend blend) {
                    if (blend.mode() != com.mirakyux.export4j.graphics.BlendMode.NORMAL && options.archival().filter(value -> value.target() == PdfArchival.Profile.A1B).isPresent()) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, pageIndex, index, "PDF/A-1 forbids blend modes"); }
                } else if (command instanceof DrawCommand.PaintFill fill) {
                    pathSegments = countSegments(fill.path(), pathSegments, pageIndex, index); acceptPaint(fill.paint(), pageIndex, index, nesting);
                } else if (command instanceof DrawCommand.PaintStroke stroke) {
                    pathSegments = countSegments(stroke.path(), pathSegments, pageIndex, index); acceptPaint(stroke.paint(), pageIndex, index, nesting);
                } else if (command instanceof DrawCommand.ClipPath clip) {
                    pathSegments = countSegments(clip.path(), pathSegments, pageIndex, index);
                } else if (command instanceof DrawCommand.Opacity opacity) {
                    if (options.archival().isPresent() && options.archival().orElseThrow().target() == PdfArchival.Profile.A1B
                            && (opacity.fill() != 1 || opacity.stroke() != 1)) {
                        throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, pageIndex, index,
                                "PDF/A-1 forbids paint transparency");
                    }
                } else if (command instanceof DrawCommand.Image image) {
                    if (options.archival().isPresent() && options.archival().orElseThrow().target() == PdfArchival.Profile.A1B) {
                        for (byte alpha : image.image().alpha()) { if ((alpha & 255) != 255) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, pageIndex, index, "PDF/A-1 forbids image transparency"); } }
                    }
                    long pixels = (long) image.image().width() * image.image().height();
                    if (pixels > limits.maxImagePixels() - imagePixels) {
                        throw budget(pageIndex, index, "image pixel budget exceeded");
                    }
                    imagePixels += pixels;
                } else if (command instanceof DrawCommand.GlyphText text) {
                    int count = text.run().glyphs().size();
                    if (count > limits.maxTextCodePoints() - textCodePoints) {
                        throw budget(pageIndex, index, "text code point budget exceeded");
                    }
                    textCodePoints += count;
                    acceptFont(text.run().font(), pageIndex, index);
                } else if (command instanceof DrawCommand.Text text) {
                    int count = text.text().codePointCount(0, text.text().length());
                    if (count > limits.maxTextCodePoints() - textCodePoints) {
                        throw budget(pageIndex, index, "text code point budget exceeded");
                    }
                    textCodePoints += count;
                } else if (command instanceof DrawCommand.FillPath fill) {
                    pathSegments = countSegments(fill.path(), pathSegments, pageIndex, index);
                } else if (command instanceof DrawCommand.StrokePath stroke) {
                    pathSegments = countSegments(stroke.path(), pathSegments, pageIndex, index);
                } else if (command instanceof DrawCommand.OutlineText text) {
                    if (!text.logicalText().isEmpty()) {
                        acceptFont(anchorFontData(), pageIndex, index);
                    }
                    int count = text.logicalText().codePointCount(0, text.logicalText().length());
                    if (count > limits.maxTextCodePoints() - textCodePoints) { throw budget(pageIndex, index, "text code point budget exceeded"); }
                    textCodePoints += count;
                    for (var path : text.paths()) {
                        ExecutionContext.checkpoint();
                        pathSegments = countSegments(path, pathSegments, pageIndex, index);
                    }
                }
            }
        }

        private void acceptPaint(com.mirakyux.export4j.graphics.Paint paint, int pageIndex, int index, int nesting) throws PdfRenderException {
            var paintColors = com.mirakyux.export4j.graphics.core.GraphicsResources.colors(paint);
            gradientStops += paint instanceof com.mirakyux.export4j.graphics.Paint.Solid ? 0 : paintColors.size();
            if (gradientStops > 1_000_000) { throw budget(pageIndex, index, "gradient stop budget exceeded"); }
            for (var color : paintColors) {
                var base = color instanceof com.mirakyux.export4j.graphics.SpotColor spot ? spot.alternate() : color;
                if (base instanceof com.mirakyux.export4j.graphics.IccColor icc && colorProfiles.add(icc.id())) {
                    colorBytes += icc.profile().length; if (colorBytes > 64L * 1024 * 1024) { throw budget(pageIndex, index, "ICC profile byte budget exceeded"); }
                }
            }
            if (paint instanceof com.mirakyux.export4j.graphics.Paint.Tile tile) { acceptCommands(tile.commands(), pageIndex, nesting + 1); }
            if (options.archival().isPresent()) {
                for (var color : com.mirakyux.export4j.graphics.core.GraphicsResources.colors(paint)) {
                    if (color instanceof com.mirakyux.export4j.graphics.CmykColor || color instanceof com.mirakyux.export4j.graphics.SpotColor spot && spot.alternate() instanceof com.mirakyux.export4j.graphics.CmykColor) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, pageIndex, index, "RGB archival output needs explicit ICC rather than DeviceCMYK"); }
                }
                var stops = paint instanceof com.mirakyux.export4j.graphics.Paint.Linear p ? p.stops() : paint instanceof com.mirakyux.export4j.graphics.Paint.Radial p ? p.stops() : java.util.List.<com.mirakyux.export4j.graphics.Paint.Stop>of();
                if (options.archival().orElseThrow().target() == PdfArchival.Profile.A1B && stops.stream().anyMatch(stop -> stop.opacity() != 1)) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, pageIndex, index, "PDF/A-1 forbids gradient transparency"); }
            }
        }

        private void acceptFont(FontData data, int page, int command) throws PdfRenderException {
            if (fontIds.add(data.id())) {
                if (data.byteSize() > limits.maxFontBytes() - fontBytes) {
                    throw budget(page, command, "font byte budget exceeded");
                }
                fontBytes += data.byteSize();
            }
        }
    }

    private enum WriterState { OPEN, FINISHED, FAILED, CLOSED }

    private final class PdfPageWriter implements PageWriter {
        private final Thread owner = Thread.currentThread();
        private final PDDocument pdf;
        private final DocumentMetadata metadata;
        private final OutputStream output;
        private final BudgetState budget;
        private final Map<FontFamily, PDType1Font> fonts = new EnumMap<>(FontFamily.class);
        private final Map<String, PDFont> embedded = new HashMap<>();
        private final PdfGlyphMappingCache glyphMappings = new PdfGlyphMappingCache();
        private final ImageCache images = new ImageCache();
        private final PdfFontPrograms fontPrograms = new PdfFontPrograms(fontCache, false);
        private WriterState state = WriterState.OPEN;
        private long interactionCount;
        private long interactionCodePoints;

        private PdfPageWriter(PDDocument pdf, DocumentMetadata metadata, OutputStream output, BudgetState budget) {
            this.pdf = pdf;
            this.metadata = metadata;
            this.output = output;
            this.budget = budget;
        }

        @Override
        public void accept(DisplayPage page) throws IOException {
            accept(page, List.of());
        }

        @Override
        public void accept(DisplayPage page, List<DocumentExtras.ExternalLink> links) throws IOException {
            try {
                requireOpen();
                Objects.requireNonNull(page, "page");
                var snapshot = List.copyOf(links);
                if (options.archival().isPresent() && !snapshot.isEmpty()) {
                    throw new IOException("static PDF/A output does not support page links");
                }
                ExecutionContext.checkpoint();
                int pageIndex = budget.pages;
                if (snapshot.size() > limits.maxInteractions() - interactionCount) {
                    throw budget(pageIndex, -1, "PDF interaction budget exceeded");
                }
                for (var link : snapshot) {
                    ExecutionContext.checkpoint();
                    var rect = link.bounds();
                    if (link.pageIndex() != pageIndex || rect.width() <= 0 || rect.height() <= 0
                            || rect.x() < 0 || rect.y() < 0 || rect.x() + rect.width() > Math.nextUp(page.size().width())
                            || rect.y() + rect.height() > Math.nextUp(page.size().height())) {
                        throw new PdfRenderException(PdfErrorCode.INVALID_GEOMETRY, pageIndex, -1,
                                "page link must belong to the current page and fit its bounds");
                    }
                    long points = link.destination().uri().codePointCount(0, link.destination().uri().length());
                    if (points > limits.maxInteractionCodePoints() - interactionCodePoints) {
                        throw budget(pageIndex, -1, "PDF interaction text budget exceeded");
                    }
                    interactionCodePoints += points;
                }
                interactionCount += snapshot.size();
                budget.accept(page);
                ExecutionContext.progress("PDF_PAGE", "", pageIndex, pageIndex, -1);
                renderPage(pdf, page, pageIndex, fonts, embedded, images, null, fontPrograms, glyphMappings);
                PdfExtrasWriter.write(pdf, new DocumentExtras(List.of(), List.of(), List.of(), List.of(), snapshot));
                ExecutionContext.checkpoint();
            } catch (IOException failure) {
                fail();
                if (failure instanceof PdfRenderException pdfFailure) { throw pdfFailure; }
                throw new PdfRenderException(PdfErrorCode.OUTPUT_FAILED, budget.pages - 1, -1,
                        "PDF page output failed", failure);
            } catch (RuntimeException | Error failure) {
                fail();
                throw failure;
            }
        }

        @Override
        public void finish() throws IOException {
            try {
                requireOpen();
                if (budget.pages == 0) { throw new IllegalStateException("PDF output requires at least one page"); }
                ExecutionContext.checkpoint();
                if (options.archival().isPresent()) { options.archival().orElseThrow().configure(pdf, metadata, DocumentExtras.EMPTY); }
                finishFonts(embedded);
                protect(pdf);
                save(pdf, output);
                ExecutionContext.checkpoint();
                state = WriterState.FINISHED;
            } catch (IOException failure) {
                fail();
                if (failure instanceof PdfRenderException pdfFailure) { throw pdfFailure; }
                throw new PdfRenderException(PdfErrorCode.OUTPUT_FAILED, -1, -1,
                        "PDF output failed", failure);
            } catch (RuntimeException | Error failure) {
                fail();
                throw failure;
            }
        }

        @Override
        public void close() throws IOException {
            requireOwner();
            if (state == WriterState.CLOSED) { return; }
            if (state != WriterState.FINISHED) { fontPrograms.discard(); }
            state = WriterState.CLOSED;
            try (fontPrograms) {
                try { pdf.close(); }
                catch (IOException | RuntimeException | Error failure) { fontPrograms.discard(); throw failure; }
            } catch (IOException failure) {
                throw new PdfRenderException(PdfErrorCode.OUTPUT_FAILED, -1, -1,
                        "PDF resource cleanup failed", failure);
            } finally {
                fonts.clear();
                embedded.clear();
                glyphMappings.clear();
                images.clear();
                budget.fontIds.clear();
            }
        }

        private void requireOpen() {
            requireOwner();
            if (state != WriterState.OPEN) { throw new IllegalStateException("PDF page session is terminal"); }
        }

        private void requireOwner() {
            if (Thread.currentThread() != owner) { throw new IllegalStateException("PDF page session belongs to its opening thread"); }
        }

        private void fail() {
            fontPrograms.discard();
            if (state == WriterState.OPEN) { state = WriterState.FAILED; }
        }
    }

    private long countSegments(VectorPath path, long count, int page, int index)
            throws PdfRenderException {
        if (path.segments().size() > limits.maxPathSegments() - count) {
            throw budget(page, index, "path segment budget exceeded");
        }
        return count + path.segments().size();
    }

    private FontData anchorFontData() {
        return options.archival().map(PdfArchival::anchor).orElseGet(() -> LogicalAnchor.DATA);
    }

    /** Fixed dependency resource for non-painting anchors only; never a visible-text fallback. */
    private static final class LogicalAnchor {
        private static final FontData DATA = load();
        private static FontData load() {
            try (var input = PdfBackend.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
                if (input == null) { throw new IllegalStateException("bundled PDF logical anchor font is unavailable"); }
                return TrueTypeFontLoader.load(input, 1024 * 1024).data();
            } catch (IOException failure) {
                throw new IllegalStateException("bundled PDF logical anchor font is invalid", failure);
            }
        }
    }

    private void renderPage(PDDocument pdf, DisplayPage source, int pageIndex,
            Map<FontFamily, PDType1Font> fonts, Map<String, PDFont> embedded, ImageCache images,
            PdfTagWriter tags, PdfFontPrograms programs, PdfGlyphMappingCache glyphMappings) throws IOException {
        PDPage page = new PDPage(new PDRectangle(
                checkedFloat(source.size().width(), pageIndex, -1),
                checkedFloat(source.size().height(), pageIndex, -1)));
        pdf.addPage(page);
        page.setResources(new org.apache.pdfbox.pdmodel.PDResources());
        var paintState = new PaintState();
        paintState.matrix = new java.awt.geom.AffineTransform(1, 0, 0, -1, 0, source.size().height());
        try (PDPageContentStream stream = new PDPageContentStream(pdf, page)) {
            stream.transform(new Matrix(1, 0, 0, -1, 0,
                    checkedFloat(source.size().height(), pageIndex, -1)));
            for (int index = 0; index < source.commands().size(); index++) {
                com.mirakyux.export4j.model.ExecutionContext.checkpoint();
                try {
                    boolean marked = tags != null && tags.begin(stream, pageIndex, index);
                    renderCommand(pdf, stream, source.commands().get(index),
                            fonts, embedded, images, pageIndex, index, page.getResources(), paintState, programs, glyphMappings);
                    if (marked) { stream.endMarkedContent(); }
                } catch (PdfRenderException failure) {
                    throw failure;
                } catch (IOException failure) {
                    throw new PdfRenderException(PdfErrorCode.OUTPUT_FAILED, pageIndex, index,
                            "PDF drawing operation failed", failure);
                }
            }
        }
    }

    private static final class PaintState {
        double fill = 1, stroke = 1;
        com.mirakyux.export4j.graphics.BlendMode blend = com.mirakyux.export4j.graphics.BlendMode.NORMAL;
        java.awt.geom.AffineTransform matrix = new java.awt.geom.AffineTransform();
        java.awt.geom.AffineTransform baseMatrix = new java.awt.geom.AffineTransform();
        java.awt.geom.AffineTransform patternMatrix() {
            try { var relative = baseMatrix.createInverse(); relative.concatenate(matrix); return relative; }
            catch (java.awt.geom.NoninvertibleTransformException failure) { throw new IllegalArgumentException("singular PDF form transform", failure); }
        }
        record Saved(double fill, double stroke, com.mirakyux.export4j.graphics.BlendMode blend, java.awt.geom.AffineTransform matrix) { }
        final java.util.ArrayDeque<Saved> saved = new java.util.ArrayDeque<>();
    }

    private void renderCommand(PDDocument pdf, PDPageContentStream stream, DrawCommand command,
            Map<FontFamily, PDType1Font> fonts, Map<String, PDFont> embedded, ImageCache images,
            int page, int index, org.apache.pdfbox.pdmodel.PDResources resources, PaintState paintState,
            PdfFontPrograms programs, PdfGlyphMappingCache glyphMappings) throws IOException {
        PdfPaintWriter.Renderer nested = (content, commands, nestedResources, initialMatrix) -> {
            var childState = new PaintState(); childState.matrix = new java.awt.geom.AffineTransform(initialMatrix); childState.baseMatrix = new java.awt.geom.AffineTransform(initialMatrix);
            for (var child : commands) { renderCommand(pdf, content, child, fonts, embedded, images, page, index, nestedResources, childState, programs, glyphMappings); }
        };
        switch (command) {
            case DrawCommand.OutlineText text -> {
                var properties = new org.apache.pdfbox.cos.COSDictionary();
                properties.setString(org.apache.pdfbox.cos.COSName.ACTUAL_TEXT, text.logicalText());
                stream.beginMarkedContent(org.apache.pdfbox.cos.COSName.getPDFName("Span"),
                        org.apache.pdfbox.pdmodel.documentinterchange.markedcontent.PDPropertyList.create(properties));
                if (!text.logicalText().isEmpty()) {
                    // A non-painting text anchor gives readers a selectable region for ActualText over outlines.
                    var bounds = text.logicalBounds();
                    var data = anchorFontData();
                    var anchorFont = embedded.get(data.id());
                    if (anchorFont == null) { anchorFont = loadPositionedFont(pdf, data, programs); embedded.put(data.id(), anchorFont); }
                    anchorFont = ((PdfUnicodeFont) anchorFont).fontFor('x');
                    stream.saveGraphicsState();
                    stream.beginText();
                    // A small anchor avoids tall invisible glyph boxes interleaving adjacent logical lines.
                    stream.setFont(anchorFont, 1);
                    stream.setRenderingMode(org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
                    stream.setHorizontalScaling(checkedFloat(bounds.width() * 200, page, index));
                    stream.setTextMatrix(new Matrix(1, 0, 0, -1, checkedFloat(bounds.x(), page, index), checkedFloat(bounds.y() + bounds.height() * 0.8, page, index)));
                    stream.showText("x");
                    stream.endText();
                    stream.restoreGraphicsState();
                }
                fillColor(stream, text.color());
                for (var path : text.paths()) {
                    ExecutionContext.checkpoint();
                    addPath(stream, path, page, index);
                    stream.fill();
                }
                stream.endMarkedContent();
            }
            case DrawCommand.GlyphText text -> renderGlyphs(pdf, stream, text, embedded, page, index, programs, glyphMappings);
            case DrawCommand.FillRect fill -> {
                fillColor(stream, fill.color());
                addRect(stream, fill.bounds(), page, index);
                stream.fill();
            }
            case DrawCommand.FillPath fill -> {
                fillColor(stream, fill.color());
                addPath(stream, fill.path(), page, index);
                stream.fill();
            }
            case DrawCommand.StrokePath stroke -> {
                RgbColor color = stroke.color();
                stream.setStrokingColor((float) color.red(), (float) color.green(), (float) color.blue());
                stream.setLineWidth(checkedFloat(stroke.width(), page, index));
                addPath(stream, stroke.path(), page, index);
                stream.stroke();
            }
            case DrawCommand.Text text -> {
                if (options.archival().isPresent()) { throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, page, index, "PDF/A requires explicit embedded fonts or outlined text"); }
                PDType1Font font = fonts.computeIfAbsent(text.style().family(), PdfBackend::font);
                try {
                    font.encode(text.text());
                } catch (IllegalArgumentException failure) {
                    // PDFBox's message may contain source text, so do not propagate it.
                    throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, page, index,
                            "text is not supported by the selected standard font");
                }
                float fontSize = checkedFloat(text.style().fontSize(), page, index);
                float baselineX = checkedFloat(text.baseline().x(), page, index);
                float baselineY = checkedFloat(text.baseline().y(), page, index);
                stream.beginText();
                stream.setFont(font, fontSize);
                fillColor(stream, text.style().color());
                // Undo the page Y flip for glyphs, while keeping the logical baseline position.
                stream.setTextMatrix(new Matrix(1, 0, 0, -1, baselineX, baselineY));
                stream.showText(text.text());
                stream.endText();
            }
            case DrawCommand.Image image -> {
                Rect bounds = image.bounds();
                stream.drawImage(images.get(pdf, image.image()),
                        new Matrix(checkedFloat(bounds.width(), page, index), 0, 0,
                                -checkedFloat(bounds.height(), page, index),
                                checkedFloat(bounds.x(), page, index),
                                checkedFloat(bounds.y() + bounds.height(), page, index)));
            }
            case DrawCommand.PaintFill fill -> PdfPaintWriter.paint(pdf, stream, fill.path(), fill.paint(), fill.rule(), 0, paintState.fill, paintState.blend, paintState.patternMatrix(), resources, nested);
            case DrawCommand.PaintStroke stroke -> PdfPaintWriter.paint(pdf, stream, stroke.path(), stroke.paint(), DrawCommand.FillRule.NONZERO, stroke.width(), paintState.stroke, paintState.blend, paintState.patternMatrix(), resources, nested);
            case DrawCommand.ClipPath clip -> { PdfPaintWriter.path(stream, clip.path()); if (clip.rule() == DrawCommand.FillRule.EVEN_ODD) { stream.clipEvenOdd(); } else { stream.clip(); } }
            case DrawCommand.Blend blend -> { paintState.blend = blend.mode(); PdfPaintWriter.blend(stream, blend.mode()); }
            case DrawCommand.Group group -> PdfPaintWriter.group(pdf, stream, group, paintState.fill, paintState.matrix, nested);
            case DrawCommand.Save ignored -> { stream.saveGraphicsState(); paintState.saved.push(new PaintState.Saved(paintState.fill, paintState.stroke, paintState.blend, new java.awt.geom.AffineTransform(paintState.matrix))); }
            case DrawCommand.Restore ignored -> { stream.restoreGraphicsState(); var previous = paintState.saved.pop(); paintState.fill = previous.fill(); paintState.stroke = previous.stroke(); paintState.blend = previous.blend(); paintState.matrix = previous.matrix(); }
            case DrawCommand.Opacity opacity -> {
                paintState.fill = opacity.fill(); paintState.stroke = opacity.stroke();
                var state = new org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState();
                state.setNonStrokingAlphaConstant((float) opacity.fill());
                state.setStrokingAlphaConstant((float) opacity.stroke());
                stream.setGraphicsStateParameters(state);
            }
            case DrawCommand.Transform transform -> {
                AffineTransform m = transform.matrix();
                paintState.matrix.concatenate(com.mirakyux.export4j.graphics.core.GraphicsResources.matrix(m));
                stream.transform(new Matrix(checkedFloat(m.a(), page, index),
                        checkedFloat(m.b(), page, index), checkedFloat(m.c(), page, index),
                        checkedFloat(m.d(), page, index), checkedFloat(m.e(), page, index),
                        checkedFloat(m.f(), page, index)));
            }
            case DrawCommand.Clip clip -> {
                addRect(stream, clip.bounds(), page, index);
                stream.clip();
            }
        }
    }

    private static void renderGlyphs(PDDocument pdf, PDPageContentStream stream, DrawCommand.GlyphText text,
            Map<String, PDFont> fonts, int page, int index, PdfFontPrograms programs,
            PdfGlyphMappingCache glyphMappings) throws IOException {
        GlyphRun run = text.run();
        if (run.font().cffOutlines()) {
            double cursor = text.baseline().x();
            for (var glyph : run.glyphs()) {
                ExecutionContext.checkpoint();
                PDFont cff = PdfCffFont.get(pdf, run.font(), glyph, fonts);
                stream.beginText();
                stream.setFont(cff, checkedFloat(run.fontSize(), page, index));
                fillColor(stream, text.color());
                stream.setTextMatrix(new Matrix(1, 0, 0, -1, checkedFloat(cursor, page, index), checkedFloat(text.baseline().y(), page, index)));
                stream.showText(glyph.text());
                stream.endText();
                cursor += glyph.advance();
            }
            return;
        }
        PDFont font = fonts.get(run.font().id());
        if (font == null) {
            try {
                font = loadPositionedFont(pdf, run.font(), programs);
            } catch (IOException | IllegalArgumentException failure) {
                throw new PdfRenderException(PdfErrorCode.INVALID_FONT, page, index,
                        "embedded font loading failed", failure);
            }
            fonts.put(run.font().id(), font);
        }
        float fontSize = checkedFloat(run.fontSize(), page, index);
        float baseline = checkedFloat(text.baseline().y(), page, index);
        var unicodeFont = (PdfUnicodeFont) font;
        var mappings = glyphMappings.forFont(font);
        var positioned = new java.util.ArrayList<Object>();
        var group = new StringBuilder();
        double cursor = text.baseline().x();
        PdfUnicodeFont chunkFont = null;
        for (int i = 0; i < run.glyphs().size(); i++) {
            ExecutionContext.checkpoint();
            PositionedGlyph glyph = run.glyphs().get(i);
            checkedFloat(cursor, page, index);
            var mapping = mappings == null ? null : mappings.get(glyph.codePoint());
            int glyphId;
            if (mapping == null) {
                try {
                    glyphId = unicodeFont.glyphId(glyph.codePoint());
                } catch (IllegalArgumentException failure) {
                    throw new PdfRenderException(PdfErrorCode.UNSUPPORTED_TEXT, page, index,
                            "embedded font does not support a requested glyph");
                }
            } else {
                glyphId = mapping.glyphId();
            }
            if (glyphId != glyph.glyphId()) {
                throw new PdfRenderException(PdfErrorCode.INVALID_FONT, page, index,
                        "embedded glyph mapping differs from the measured font mapping");
            }
            if (mapping == null && mappings != null) { mapping = mappings.add(glyph.codePoint(), glyphId); }
            var selectedFont = unicodeFont.fontFor(glyph.codePoint());
            if (chunkFont != selectedFont) {
                if (chunkFont != null) {
                    if (!group.isEmpty()) { positioned.add(group.toString()); group.setLength(0); }
                    renderPositionedChunk(stream, positioned);
                    positioned.clear();
                    stream.setFont(selectedFont, fontSize);
                } else {
                    stream.beginText();
                    stream.setFont(selectedFont, fontSize);
                    fillColor(stream, text.color());
                    stream.setTextMatrix(new Matrix(1, 0, 0, -1, checkedFloat(text.baseline().x(), page, index), baseline));
                }
                chunkFont = selectedFont;
            }
            cursor += glyph.advance();
            group.appendCodePoint(glyph.codePoint());
            if (i + 1 < run.glyphs().size()) {
                checkedFloat(cursor, page, index);
                // TJ advances are relative. Rounding two absolute cursors first adds origin-dependent spacing noise.
                float width = mapping == null ? unicodeFont.widthForGlyph(glyphId) : mapping.width(unicodeFont);
                float adjustment = checkedFloat(width - glyph.advance() * 1000 / fontSize, page, index);
                // Adjacent glyphs with their natural PDF advances share one string; nonzero adjustments
                // remain explicit, including values too small to survive PDFBox's number serialization.
                if (adjustment != 0) {
                    positioned.add(group.toString());
                    group.setLength(0);
                    positioned.add(adjustment);
                }
            }
        }
        if (!group.isEmpty()) { positioned.add(group.toString()); }
        if (chunkFont != null) {
            renderPositionedChunk(stream, positioned);
            stream.endText();
        }
    }

    private static void renderPositionedChunk(PDPageContentStream stream, java.util.ArrayList<Object> positioned) throws IOException {
        ExecutionContext.checkpoint();
        if (!positioned.isEmpty()) { stream.showTextWithPositioning(positioned.toArray()); }
    }

    private static void finishFonts(Map<String, PDFont> fonts) throws IOException {
        for (var font : fonts.values()) {
            ExecutionContext.checkpoint();
            if (font instanceof PdfUnicodeFont unicode) { unicode.finish(); }
        }
    }

    private static PDFont loadPositionedFont(PDDocument pdf, FontData data, PdfFontPrograms programs) throws IOException {
        int[] codePointOrder = programs == null || !programs.reusesSubsets()
                ? new int[0] : programs.subsets().codePointOrder(data);
        if (programs != null && programs.reusesSubsets()) {
            var cached = programs.subsets().create(pdf, data);
            if (cached != null) { return new PdfUnicodeFont(pdf, cached, codePointOrder); }
        }
        TrueTypeFont parsed = programs == null ? null : programs.borrow(data);
        boolean pageOwned = parsed == null;
        if (pageOwned) { parsed = PdfFontPrograms.parse(data); }
        try {
            var result = PDType0Font.load(pdf, parsed, data.subsetAllowed());
            // This PDFBox overload borrows the program. Cached programs remain session-owned.
            if (pageOwned) { pdf.registerTrueTypeFontForClosing(parsed); }
            if (programs != null && programs.reusesSubsets()) { programs.subsets().loaded(data, result); }
            return new PdfUnicodeFont(pdf, result, codePointOrder);
        } catch (IOException | RuntimeException | Error failure) {
            if (pageOwned) {
                try { parsed.close(); }
                catch (IOException | RuntimeException | Error cleanup) { failure.addSuppressed(cleanup); }
            }
            throw failure;
        }
    }

    /** Bounded, document-confined content reuse; no raw image or decoded pixel array is retained by this index.
     * The PDF document already owns the resulting objects. Draw budgets remain per occurrence.
     */
    private static final class ImageCache {
        private static final int MAX_ENTRIES = 256;
        private final LinkedHashMap<String, PDImageXObject> entries = new LinkedHashMap<>(16, 0.75f, true);
        private final PdfImagePrograms programs;

        private ImageCache() { this(null); }
        private ImageCache(PdfImagePrograms programs) { this.programs = programs; }

        PDImageXObject get(PDDocument pdf, RgbImage source) throws IOException {
            ExecutionContext.checkpoint();
            String key = source.id();
            var existing = entries.get(key);
            if (existing != null) { return existing; }
            var created = programs == null ? null : programs.create(pdf, key);
            if (created == null) {
                var encoded = source.encodedSource();
                if (encoded.isPresent()) {
                    created = programs == null ? PdfJpegSource.create(pdf, encoded.orElseThrow())
                            : programs.createJpeg(pdf, encoded.orElseThrow());
                }
            }
            if (created == null) {
                var raster = toBufferedImage(source);
                try { created = LosslessFactory.createFromImage(pdf, raster); }
                finally { raster.flush(); }
                if (programs != null) { programs.remember(key, created); }
            }
            ExecutionContext.checkpoint();
            if (entries.size() == MAX_ENTRIES) { entries.pollFirstEntry(); }
            entries.put(key, created);
            return created;
        }

        void clear() { entries.clear(); }
    }

    private static void fillColor(PDPageContentStream stream, RgbColor color) throws IOException {
        stream.setNonStrokingColor((float) color.red(), (float) color.green(), (float) color.blue());
    }

    private static void addRect(PDPageContentStream stream, Rect rect, int page, int index)
            throws IOException {
        stream.addRect(checkedFloat(rect.x(), page, index), checkedFloat(rect.y(), page, index),
                checkedFloat(rect.width(), page, index), checkedFloat(rect.height(), page, index));
    }

    private static void addPath(PDPageContentStream stream, VectorPath path, int page, int index)
            throws IOException {
        if (addRectanglePath(stream, path, page, index)) { return; }
        for (VectorPath.Segment segment : path.segments()) {
            ExecutionContext.checkpoint();
            switch (segment) {
                case VectorPath.MoveTo move -> stream.moveTo(
                        x(move.point(), page, index), y(move.point(), page, index));
                case VectorPath.LineTo line -> stream.lineTo(
                        x(line.point(), page, index), y(line.point(), page, index));
                case VectorPath.CurveTo curve -> stream.curveTo(
                        x(curve.control1(), page, index), y(curve.control1(), page, index),
                        x(curve.control2(), page, index), y(curve.control2(), page, index),
                        x(curve.end(), page, index), y(curve.end(), page, index));
                case VectorPath.Close ignored -> stream.closePath();
            }
        }
    }

    /** Keeps the original start, edge order and winding; vertical-first and compound paths stay explicit. */
    private static boolean addRectanglePath(PDPageContentStream stream, VectorPath path, int page, int index)
            throws IOException {
        var segments = path.segments();
        if (segments.size() != 5 || !(segments.get(0) instanceof VectorPath.MoveTo first)
                || !(segments.get(1) instanceof VectorPath.LineTo second)
                || !(segments.get(2) instanceof VectorPath.LineTo third)
                || !(segments.get(3) instanceof VectorPath.LineTo fourth)
                || !(segments.get(4) instanceof VectorPath.Close)
                || first.point().y() != second.point().y() || second.point().x() != third.point().x()
                || third.point().y() != fourth.point().y() || fourth.point().x() != first.point().x()) {
            return false;
        }
        ExecutionContext.checkpoint();
        float x0 = x(first.point(), page, index), y0 = y(first.point(), page, index);
        ExecutionContext.checkpoint();
        float x1 = x(second.point(), page, index), y1 = y(second.point(), page, index);
        ExecutionContext.checkpoint();
        float x2 = x(third.point(), page, index), y2 = y(third.point(), page, index);
        ExecutionContext.checkpoint();
        float x3 = x(fourth.point(), page, index), y3 = y(fourth.point(), page, index);
        ExecutionContext.checkpoint();
        float width = x1 - x0, height = y2 - y0;
        if (Float.isFinite(width) && Float.isFinite(height) && width != 0 && height != 0) {
            var buffer = new byte[32];
            if (sameSerializedEndpoint(x0, width, x1, buffer) && sameSerializedEndpoint(y0, height, y2, buffer)) {
                stream.addRect(x0, y0, width, height);
                return true;
            }
        }
        stream.moveTo(x0, y0);
        stream.lineTo(x1, y1);
        stream.lineTo(x2, y2);
        stream.lineTo(x3, y3);
        stream.closePath();
        return true;
    }

    private static boolean sameSerializedEndpoint(float start, float extent, float end, byte[] buffer) {
        long from = scaledOperand(start, buffer), distance = scaledOperand(extent, buffer), to = scaledOperand(end, buffer);
        if (from == Long.MIN_VALUE || distance == Long.MIN_VALUE || to == Long.MIN_VALUE
                || (distance > 0 && from > Long.MAX_VALUE - distance)
                || (distance < 0 && from < Long.MIN_VALUE - distance)) {
            return false;
        }
        return from + distance == to;
    }

    /** PDPageContentStream uses five fractional digits; retain its exact decimal endpoints, not just float equality. */
    private static long scaledOperand(float value, byte[] buffer) {
        // Only ordinary page coordinates enter this optional optimization. Larger values keep the
        // original path, including PDFBox's own formatter/fallback behavior for those operands.
        if (!Float.isFinite(value) || Math.abs(value) >= 1e9f) { return Long.MIN_VALUE; }
        int length = NumberFormatUtil.formatFloatFast(value, 5, buffer);
        if (length <= 0) { return Long.MIN_VALUE; }
        boolean negative = buffer[0] == '-';
        int fractional = -1;
        long scaled = 0;
        for (int at = negative ? 1 : 0; at < length; at++) {
            byte digit = buffer[at];
            if (digit == '.' && fractional == -1) { fractional = 0; continue; }
            if (digit < '0' || digit > '9' || (fractional >= 0 && ++fractional > 5)
                    || scaled > (Long.MAX_VALUE - (digit - '0')) / 10) {
                return Long.MIN_VALUE;
            }
            scaled = scaled * 10 + digit - '0';
        }
        for (int at = Math.max(0, fractional); at < 5; at++) {
            if (scaled > Long.MAX_VALUE / 10) { return Long.MIN_VALUE; }
            scaled *= 10;
        }
        return negative ? -scaled : scaled;
    }

    private static float x(Point point, int page, int index) throws PdfRenderException {
        return checkedFloat(point.x(), page, index);
    }

    private static float y(Point point, int page, int index) throws PdfRenderException {
        return checkedFloat(point.y(), page, index);
    }

    static float checkedFloat(double value, int page, int index) throws PdfRenderException {
        float result = (float) value;
        if (!Float.isFinite(result) || (value != 0 && result == 0)) {
            throw new PdfRenderException(PdfErrorCode.INVALID_GEOMETRY, page, index,
                    "geometry cannot be represented at PDF numeric precision");
        }
        return result;
    }

    private static PdfRenderException budget(int page, int index, String message) {
        return new PdfRenderException(PdfErrorCode.BUDGET_EXCEEDED, page, index, message);
    }

    private static PDType1Font font(FontFamily family) {
        return new PDType1Font(switch (family) {
            case SANS_SERIF -> Standard14Fonts.FontName.HELVETICA;
            case SERIF -> Standard14Fonts.FontName.TIMES_ROMAN;
            case MONOSPACE -> Standard14Fonts.FontName.COURIER;
        });
    }

    private static BufferedImage toBufferedImage(RgbImage image) {
        byte[] alpha = image.alpha();
        BufferedImage result = new BufferedImage(image.width(), image.height(),
                alpha.length == 0 ? BufferedImage.TYPE_INT_RGB : BufferedImage.TYPE_INT_ARGB);
        byte[] pixels = image.pixels();
        int offset = 0;
        for (int y = 0; y < image.height(); y++) {
            ExecutionContext.checkpoint();
            for (int x = 0; x < image.width(); x++) {
                int rgb = (Byte.toUnsignedInt(pixels[offset]) << 16)
                        | (Byte.toUnsignedInt(pixels[offset + 1]) << 8)
                        | Byte.toUnsignedInt(pixels[offset + 2]);
                int opacity = alpha.length == 0 ? 255 : Byte.toUnsignedInt(alpha[y * image.width() + x]);
                result.setRGB(x, y, opacity << 24 | rgb);
                offset += 3;
            }
        }
        return result;
    }

    private static final class BorrowedOutputStream extends FilterOutputStream {
        private BorrowedOutputStream(OutputStream output) {
            super(output);
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            out.write(bytes, offset, length);
        }

        @Override
        public void close() {
            // Ownership remains with the caller; even an exceptional PDF save cannot close it.
        }
    }
}
