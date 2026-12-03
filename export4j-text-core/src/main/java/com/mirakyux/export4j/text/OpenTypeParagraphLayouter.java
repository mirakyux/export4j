// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.text;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.font.GraphicAttribute;
import com.mirakyux.export4j.model.InlineImage;
import com.mirakyux.export4j.model.InlineField;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextHitInfo;
import java.awt.font.TextMeasurer;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.text.AttributedString;
import java.text.Bidi;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.NavigableSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.IntToDoubleFunction;
import com.mirakyux.export4j.font.MissingGlyphPolicy;
import com.mirakyux.export4j.font.FontData;
import com.mirakyux.export4j.font.FontFace;
import com.mirakyux.export4j.font.FontGroup;

/** Shared JDK shaping for semantic text. No system fallback, backend objects or live font handles escape. */
final class OpenTypeParagraphLayouter {
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final ExplicitPhysicalFontCache PHYSICAL_FONTS = new ExplicitPhysicalFontCache(32, 64L * 1024 * 1024);
    private final TextLayoutLimits limits;

    OpenTypeParagraphLayouter(TextLayoutLimits limits) { this.limits = limits; }

    private static Font physical(FontData data, double size) {
        return PHYSICAL_FONTS.get(data).deriveFont((float) size)
                .deriveFont(Map.of(TextAttribute.KERNING, TextAttribute.KERNING_ON, TextAttribute.LIGATURES, TextAttribute.LIGATURES_ON));
    }

    static double minimumLineHeight(FontGroup group, double size) {
        double ascent = 0; double descent = 0;
        for (var face : group.fonts()) {
            var metrics = physical(face.data(), size).getLineMetrics("Ag", FRC);
            ascent = Math.max(ascent, Math.max(face.metrics().ascent() * size, metrics.getAscent()));
            descent = Math.max(descent, Math.max(face.metrics().descent() * size, metrics.getDescent()));
        }
        return Math.nextUp(ascent + descent);
    }

    static boolean required(String text) {
        return text.codePoints().anyMatch(cp -> {
            int type = Character.getType(cp);
            return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK || type == Character.FORMAT
                    || switch (Character.UnicodeScript.of(cp)) {
                        case LATIN, HAN, GREEK, CYRILLIC, HIRAGANA, KATAKANA, HANGUL, BOPOMOFO, COMMON -> false;
                        default -> true;
                    };
        });
    }

    private record Range(int start, int end, Font font, StyledSpan style, InlineImage image, InlineField field, InlineGraphic graphic) {
        Range(int start, int end, Font font, StyledSpan style) { this(start, end, font, style, null, null, null); }
    }
    private static final class ObjectGraphic extends GraphicAttribute {
        private final double width;
        private final float ascent;
        private final float descent;

        ObjectGraphic(double width, double ascent, double descent) {
            super(ROMAN_BASELINE);
            this.width = width;
            this.ascent = (float) ascent;
            this.descent = (float) descent;
        }
        @Override public float getAscent() { return ascent; }
        @Override public float getDescent() { return descent; }
        @Override public float getAdvance() { return (float) width; }
        @Override public void draw(Graphics2D graphics, float x, float y) { /* Measurement only. */ }
    }

    private record Prepared(String value, List<Integer> source, List<Range> ranges,
            NavigableSet<Integer> boundaries) { }

    ParagraphLayout layout(List<StyledSpan> spans, double width, ParagraphStyle style, double ascent,
            Map<Integer, InlineImage> images, Map<Integer, InlineField> fields, Map<Integer, InlineGraphic> graphics,
            java.util.function.IntToDoubleFunction lineWidths, boolean nativeInlineText) {
        String source = spans.stream().map(StyledSpan::text).collect(java.util.stream.Collectors.joining());
        List<TextDiagnostic> diagnostics = new ArrayList<>();
        Map<String, Font> fonts = new HashMap<>();
        Map<Font, FontFace> fontFaces = new IdentityHashMap<>();
        double descent = 0;
        for (var span : spans) {
            for (var face : span.fonts()) {
                Font font = fonts.computeIfAbsent(face.data().id() + ":" + span.fontSize(), ignored -> physical(face.data(), span.fontSize()));
                fontFaces.putIfAbsent(font, face);
                var metrics = font.getLineMetrics("Ag", FRC);
                ascent = Math.max(ascent, metrics.getAscent() - span.baselineShift());
                descent = Math.max(descent, Math.max(face.metrics().descent() * span.fontSize(), metrics.getDescent()) + span.baselineShift());
            }
        }
        if (images.size() > 1024 || images.keySet().stream().anyMatch(index -> index < 0 || index >= source.length() || source.charAt(index) != '\ufffc')) {
            throw new IllegalArgumentException("invalid inline image markers");
        }
        if (fields.size() > 1024 || fields.keySet().stream().anyMatch(index -> index < 0 || index >= source.length()
                || source.charAt(index) != '\ufffc' || images.containsKey(index))) {
            throw new IllegalArgumentException("invalid inline field markers");
        }
        if (graphics.size() > 1024 || graphics.keySet().stream().anyMatch(index -> index < 0 || index >= source.length()
                || source.charAt(index) != '\ufffc' || images.containsKey(index) || fields.containsKey(index))) {
            throw new IllegalArgumentException("invalid inline graphic markers");
        }
        for (var graphic : graphics.values()) {
            ascent = Math.max(ascent, graphic.ascent());
            descent = Math.max(descent, graphic.descent());
        }
        for (var image : images.values()) {
            ascent = Math.max(ascent, image.height() - image.baselineShift());
            descent = Math.max(descent, image.baselineShift());
        }
        if (ascent + descent > Math.nextUp(style.lineHeight())) { throw failure(TextLayoutException.Code.LINE_HEIGHT_TOO_SMALL, 0); }
        List<TextLine> lines = new ArrayList<>();
        long segments = 0;
        for (int start = 0;;) {
            int end = start;
            while (end < source.length() && source.charAt(end) != '\n' && source.charAt(end) != '\r') { end++; }
            var prepared = prepare(source, start, end, spans, fonts, diagnostics, images, fields, graphics);
            String value = prepared.value();
            if (value.isEmpty()) {
                lines.add(new TextLine(start, end, 0, lines.size() * style.lineHeight() + ascent, 0, List.of()));
            } else {
                var attributed = new AttributedString(value);
                var objects = new TreeMap<Integer, ObjectGraphic>();
                for (var range : prepared.ranges()) {
                    if (range.font() != null) {
                        attributed.addAttribute(TextAttribute.FONT, range.font(), range.start(), range.end());
                        continue;
                    }
                    ObjectGraphic object;
                    if (range.graphic() != null) {
                        var graphic = range.graphic();
                        object = new ObjectGraphic(graphic.width(), graphic.ascent(), graphic.descent());
                    } else if (range.field() != null) {
                        var field = range.field();
                        double shift = field.style().baselineShift();
                        object = new ObjectGraphic(field.width(), Math.max(0, field.style().fontSize() - shift), Math.max(0, shift));
                    } else {
                        var image = range.image();
                        object = new ObjectGraphic(image.width(), Math.max(0, image.height() - image.baselineShift()), Math.max(0, image.baselineShift()));
                    }
                    objects.put(range.start(), object);
                    attributed.addAttribute(TextAttribute.CHAR_REPLACEMENT, object, range.start(), range.end());
                }
                var breakEstimator = new TextMeasurer(attributed.getIterator(), FRC);
                // GraphicAttribute only exposes float advances. Keep the JDK estimate for speed,
                // but measure text with zero-width object markers and place the model widths in double.
                for (var entry : objects.entrySet()) {
                    var object = entry.getValue();
                    attributed.addAttribute(TextAttribute.CHAR_REPLACEMENT, new ObjectGraphic(0, object.ascent, object.descent),
                            entry.getKey(), entry.getKey() + 1);
                }
                var measurer = objects.isEmpty() ? breakEstimator : new TextMeasurer(attributed.getIterator(), FRC);
                var natural = BreakIterator.getLineInstance(Locale.ROOT);
                natural.setText(value);
                var boundaries = prepared.boundaries();
                var paragraphBidi = new Bidi(value, Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT);
                char[] chars = value.toCharArray();
                retainShapingBoundaries(prepared, paragraphBidi, chars);
                for (int position = 0; position < value.length();) {
                    com.mirakyux.export4j.model.ExecutionContext.checkpoint();
                    if (lines.size() >= limits.maxLines()) { throw failure(TextLayoutException.Code.BUDGET_EXCEEDED, prepared.source().get(position)); }
                    double indent = lines.isEmpty() ? style.firstLineIndent() : style.subsequentLineIndent();
                    double available = lineWidths.applyAsDouble(lines.size()) - indent;
                    if (available > Float.MAX_VALUE) { throw new IllegalArgumentException("line width exceeds shaping range"); }
                    // Verify TextMeasurer's estimate against its actual line advance. Atomic graphics can
                    // make the estimate reject a line at its own previously measured auto-column width.
                    int fit = breakEstimator.getLineBreakIndex(position, (float) available);
                    fit = boundaries.floor(fit);
                    while (fit > position && measuredAdvance(measurer, objects, position, fit) > Math.nextUp(available)) {
                        fit = boundaries.lower(fit);
                    }
                    while (fit < value.length()) {
                        int next = boundaries.higher(fit);
                        if (measuredAdvance(measurer, objects, position, next) > Math.nextUp(available)) { break; }
                        fit = next;
                    }
                    int limit = fit;
                    if (fit < value.length()) {
                        int legal = natural.isBoundary(fit) ? fit : natural.preceding(fit);
                        while (legal > position && !boundaries.contains(legal)) { legal = natural.preceding(legal); }
                        if (legal > position) { limit = legal; }
                        while (limit > position && !LineBreakRules.allowed(source, prepared.source().get(limit), style.lineBreakPolicy())) {
                            limit = boundaries.lower(limit);
                        }
                    }
                    if (limit <= position) { throw failure(TextLayoutException.Code.GLYPH_TOO_WIDE, prepared.source().get(position)); }
                    int consumed = limit;
                    if (limit < value.length()) {
                        while (consumed < value.length() && value.charAt(consumed) == ' ') { consumed++; }
                        while (limit > position && value.charAt(limit - 1) == ' ') { limit--; }
                    }
                    List<TextOutline> ink = new ArrayList<>();
                    List<ImageBox> imageBoxes = new ArrayList<>();
                    List<FieldBox> fieldBoxes = new ArrayList<>();
                    List<GlyphRunBox> glyphRunBoxes = new ArrayList<>();
                    boolean nativeLine = nativeInlineText;
                    double advance = 0;
                    if (limit > position) {
                        var line = measurer.getLayout(position, limit);
                        if (line.getAscent() + line.getDescent() > Math.nextUp(style.lineHeight())) {
                            throw failure(TextLayoutException.Code.LINE_HEIGHT_TOO_SMALL, prepared.source().get(position));
                        }
                        var bidi = paragraphBidi.createLineBidi(position, limit);
                        nativeLine &= bidi.isLeftToRight();
                        List<Range> pieces = new ArrayList<>();
                        for (int run = 0; run < bidi.getRunCount(); run++) {
                            int from = position + bidi.getRunStart(run);
                            int to = position + bidi.getRunLimit(run);
                            for (var range : prepared.ranges()) {
                                int a = Math.max(from, range.start());
                                int b = Math.min(to, range.end());
                                if (a < b) {
                                    pieces.add(new Range(a, b, range.font(), range.style(), range.image(), range.field(), range.graphic()));
                                }
                            }
                        }
                        pieces.sort(Comparator.comparingInt(Range::start));
                        var lineObjects = objects.subMap(position, limit);
                        advance = line.getAdvance() + lineObjects.values().stream().mapToDouble(object -> object.width).sum();
                        var objectOffset = visualObjectOffsets(pieces, bidi, position, lineObjects);
                        var expansion = style.alignment() == TextAlignment.JUSTIFY && consumed < value.length()
                                ? TextJustification.of(value.substring(position, limit), advance, available, boundary ->
                                        line.getCaretInfo(TextHitInfo.trailing(boundary - 1))[0] + objectOffset.applyAsDouble(boundary - 1)) : null;
                        if (expansion != null) { advance += expansion.expansion(); }
                        for (int pieceIndex = 0; pieceIndex < pieces.size();) {
                            var piece = pieces.get(pieceIndex++);
                            int a = piece.start() - position;
                            int b = piece.end() - position;
                            if (piece.graphic() != null) {
                                double x = line.getLogicalHighlightShape(a, b).getBounds2D().getMinX() + objectOffset.applyAsDouble(a);
                                if (expansion != null) { x += expansion.shift(x); }
                                var graphicInk = piece.graphic().ink();
                                var paths = new ArrayList<TextOutline.Segment>();
                                for (var segment : graphicInk.segments()) {
                                    var coordinates = new ArrayList<>(segment.coordinates());
                                    for (int i = 0; i < coordinates.size(); i += 2) { coordinates.set(i, coordinates.get(i) + x); }
                                    paths.add(new TextOutline.Segment(segment.operation(), coordinates));
                                }
                                segments += paths.size();
                                if (segments > 2_000_000) { throw failure(TextLayoutException.Code.BUDGET_EXCEEDED, prepared.source().get(piece.start())); }
                                ink.add(new TextOutline(graphicInk.logicalText(), paths, graphicInk.rgb(), graphicInk.sourceLength()));
                                continue;
                            }
                            if (piece.field() != null) {
                                double x = line.getLogicalHighlightShape(a, b).getBounds2D().getMinX() + objectOffset.applyAsDouble(a);
                                if (expansion != null) { x += expansion.shift(x); }
                                fieldBoxes.add(new FieldBox(prepared.source().get(piece.start()), piece.field(), Math.max(0, x), ink.size()));
                                ink.add(new TextOutline("\ufffc", List.of(), piece.style().rgb()));
                                continue;
                            }
                            if (piece.image() != null) {
                                double x = line.getLogicalHighlightShape(a, b).getBounds2D().getMinX() + objectOffset.applyAsDouble(a);
                                if (expansion != null) { x += expansion.shift(x); }
                                imageBoxes.add(new ImageBox(prepared.source().get(piece.start()), piece.image(), Math.max(0, x)));
                                ink.add(new TextOutline("\ufffc", List.of(), piece.style().rgb()));
                                continue;
                            }
                            int level = bidi.getLevelAt(a);
                            int lastPiece = pieceIndex;
                            while (lastPiece < pieces.size()) {
                                var next = pieces.get(lastPiece);
                                var previous = pieces.get(lastPiece - 1);
                                if (previous.end() != next.start() || next.font() != piece.font()
                                        || bidi.getLevelAt(next.start() - position) != level) { break; }
                                lastPiece++;
                            }
                            b = pieces.get(lastPiece - 1).end() - position;
                            var runPieces = pieces.subList(pieceIndex - 1, lastPiece);
                            int flags = (level & 1) != 0 ? Font.LAYOUT_RIGHT_TO_LEFT : Font.LAYOUT_LEFT_TO_RIGHT;
                            var vector = piece.font().layoutGlyphVector(FRC, chars, piece.start(), pieces.get(lastPiece - 1).end(), flags);
                            double x = line.getLogicalHighlightShape(a, b).getBounds2D().getMinX() + objectOffset.applyAsDouble(a);
                            if (nativeLine) {
                                var mapped = directlyMappedRuns(source, prepared, runPieces, vector, x, expansion,
                                        fontFaces.get(piece.font()));
                                if (mapped == null) { nativeLine = false; }
                                else { glyphRunBoxes.addAll(mapped); }
                            }
                            List<List<TextOutline.Segment>> runInk = new ArrayList<>();
                            for (int index = 0; index < runPieces.size(); index++) { runInk.add(new ArrayList<>()); }
                            for (int glyph = 0; glyph < vector.getNumGlyphs(); glyph++) {
                                int owner = pieceAt(runPieces, piece.start() + vector.getGlyphCharIndex(glyph));
                                var glyphStyle = runPieces.get(owner).style();
                                double shift = expansion == null ? 0 : expansion.shift(x + vector.getGlyphPosition(glyph).getX());
                                var transform = AffineTransform.getTranslateInstance(x + shift, glyphStyle.baselineShift());
                                runInk.get(owner).addAll(paths(transform.createTransformedShape(vector.getGlyphOutline(glyph))));
                            }
                            for (int index = 0; index < runPieces.size(); index++) {
                                var styledPiece = runPieces.get(index);
                                var paths = runInk.get(index);
                                var pieceStyle = styledPiece.style();
                                if (pieceStyle.underline() || pieceStyle.strikeThrough()) {
                                    int first = styledPiece.start() - position;
                                    int last = styledPiece.end() - position - 1;
                                    // A logical selection can include a neighboring BiDi run's caret.
                                    // Decorate only the two visual edges belonging to this piece.
                                    double from = line.getCaretInfo(TextHitInfo.leading(first))[0] + objectOffset.applyAsDouble(first);
                                    double to = line.getCaretInfo(TextHitInfo.trailing(last))[0] + objectOffset.applyAsDouble(last);
                                    if (expansion != null) { from += expansion.shift(from); to += expansion.shift(to); }
                                    double left = Math.min(from, to);
                                    double extent = Math.abs(to - from);
                                    double thickness = Math.max(.3, pieceStyle.fontSize() / 18);
                                    if (pieceStyle.underline()) {
                                        paths.addAll(paths(new Rectangle2D.Double(left, pieceStyle.baselineShift() + pieceStyle.fontSize() * .1, extent, thickness)));
                                    }
                                    if (pieceStyle.strikeThrough()) {
                                        paths.addAll(paths(new Rectangle2D.Double(left, pieceStyle.baselineShift() - pieceStyle.fontSize() * .3, extent, thickness)));
                                    }
                                }
                                segments += paths.size();
                                if (segments > 2_000_000) { throw failure(TextLayoutException.Code.BUDGET_EXCEEDED, prepared.source().get(styledPiece.start())); }
                                ink.add(new TextOutline(source.substring(prepared.source().get(styledPiece.start()), prepared.source().get(styledPiece.end())), paths, styledPiece.style().rgb()));
                            }
                            pieceIndex = lastPiece;
                        }
                    }
                    double offset = indent + switch (style.alignment()) {
                        case LEFT, JUSTIFY -> 0; case CENTER -> Math.max(0, available - advance) / 2; case RIGHT -> Math.max(0, available - advance);
                    };
                    lines.add(new TextLine(prepared.source().get(position), prepared.source().get(consumed), offset,
                            lines.size() * style.lineHeight() + ascent, advance, List.of(), ink, imageBoxes, fieldBoxes,
                            nativeLine ? glyphRunBoxes : List.of()));
                    position = consumed;
                }
            }
            if (lines.size() > limits.maxLines()) { throw failure(TextLayoutException.Code.BUDGET_EXCEEDED, end); }
            if (end == source.length()) { break; }
            start = end + (source.charAt(end) == '\r' && end + 1 < source.length() && source.charAt(end + 1) == '\n' ? 2 : 1);
        }
        return new ParagraphLayout(width, lines.size() * style.lineHeight(), lines, diagnostics);
    }

    private static double measuredAdvance(TextMeasurer measurer, NavigableMap<Integer, ObjectGraphic> objects, int start, int end) {
        double text = measurer.getAdvanceBetween(start, end);
        if (objects.isEmpty()) { return text; }
        return text + objects.subMap(start, end).values().stream().mapToDouble(object -> object.width).sum();
    }

    /** For each logical piece, restore the widths of the inline objects to its visual left. */
    private static IntToDoubleFunction visualObjectOffsets(List<Range> pieces, Bidi bidi, int start, Map<Integer, ObjectGraphic> objects) {
        if (objects.isEmpty()) { return index -> 0; }
        var visual = pieces.toArray(Range[]::new);
        var levels = new byte[visual.length];
        for (int i = 0; i < visual.length; i++) { levels[i] = (byte) bidi.getLevelAt(visual[i].start() - start); }
        Bidi.reorderVisually(levels, 0, visual, 0, visual.length);
        var offsets = new double[bidi.getLength()];
        double width = 0;
        for (var piece : visual) {
            Arrays.fill(offsets, piece.start() - start, piece.end() - start, width);
            var object = objects.get(piece.start());
            if (object != null) { width += object.width; }
        }
        return index -> offsets[index];
    }

    /** Reuses the already shaped vector only when its visible glyphs have a one-to-one scalar mapping.
     * Null keeps the whole line on its existing outline path; no measurements or breaks are changed.
     */
    private static List<GlyphRunBox> directlyMappedRuns(String source, Prepared prepared, List<Range> pieces,
            java.awt.font.GlyphVector vector, double x, TextJustification expansion, FontFace face) {
        if (face == null || face.data().cffOutlines() || !Double.isFinite(x) || x < 0) { return null; }
        int start = pieces.getFirst().start();
        int end = pieces.getLast().end();
        String value = prepared.value().substring(start, end);
        if (required(value) || vector.getNumGlyphs() != value.codePointCount(0, value.length())
                || !source.substring(prepared.source().get(start), prepared.source().get(end)).equals(value)
                || pieces.stream().anyMatch(piece -> piece.style().underline() || piece.style().strikeThrough())) {
            return null;
        }
        List<List<PositionedGlyph>> glyphs = new ArrayList<>();
        for (int index = 0; index < pieces.size(); index++) { glyphs.add(new ArrayList<>()); }
        double[] origins = new double[pieces.size()];
        int cursor = start;
        for (int glyph = 0; glyph < vector.getNumGlyphs(); glyph++) {
            if ((glyph & 1023) == 0) { com.mirakyux.export4j.model.ExecutionContext.checkpoint(); }
            if (vector.getGlyphCharIndex(glyph) != cursor - start || vector.getGlyphTransform(glyph) != null) { return null; }
            int cp = prepared.value().codePointAt(cursor);
            int gid = vector.getGlyphCode(glyph);
            var mapping = face.glyph(cp);
            if (gid <= 0 || gid > 65_535 || mapping.isEmpty() || mapping.get().glyphId() != gid) { return null; }
            var position = vector.getGlyphPosition(glyph);
            var next = vector.getGlyphPosition(glyph + 1);
            if (position.getY() != 0 || next.getY() != 0) { return null; }
            double from = x + position.getX();
            double to = x + next.getX();
            if (expansion != null) { from += expansion.shift(from); to += expansion.shift(to); }
            if (!Double.isFinite(from) || !Double.isFinite(to) || from < 0 || to < from) { return null; }
            int owner = pieceAt(pieces, cursor);
            if (glyphs.get(owner).isEmpty()) { origins[owner] = from; }
            glyphs.get(owner).add(new PositionedGlyph(cp, gid, to - from));
            cursor += Character.charCount(cp);
        }
        if (cursor != end) { return null; }
        List<GlyphRunBox> result = new ArrayList<>();
        for (int index = 0; index < pieces.size(); index++) {
            var piece = pieces.get(index);
            if (glyphs.get(index).isEmpty()) { return null; }
            var style = piece.style();
            var run = new GlyphRun(face.data(), style.fontSize(), glyphs.get(index), style.rgb(),
                    style.baselineShift(), false, false);
            result.add(new GlyphRunBox(prepared.source().get(piece.start()), prepared.source().get(piece.end()), origins[index], run));
        }
        return result;
    }

    private static Prepared prepare(String source, int base, int limit, List<StyledSpan> spans,
            Map<String, Font> fonts, List<TextDiagnostic> diagnostics, Map<Integer, InlineImage> images,
            Map<Integer, InlineField> fields, Map<Integer, InlineGraphic> graphics) {
        var originalBoundaries = TextClusters.boundaries(source.substring(base, limit)).iterator();
        List<Integer> mapping = new ArrayList<>();
        List<Range> ranges = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        NavigableSet<Integer> boundaries = new TreeSet<>();
        boundaries.add(0);
        int spanIndex = 0;
        int spanBase = 0;
        int work = 0;
        for (int start = originalBoundaries.next(); originalBoundaries.hasNext();) {
            int end = originalBoundaries.next();
            while (spanBase + spans.get(spanIndex).text().length() <= base + start && spanIndex + 1 < spans.size()) {
                spanBase += spans.get(spanIndex++).text().length();
            }
            var span = spans.get(spanIndex);
            int covered = spanBase + span.text().length();
            for (int next = spanIndex + 1; base + end > covered; next++) {
                if (!sameStyle(span, spans.get(next))) { throw failure(TextLayoutException.Code.INVALID_TEXT, base + start); }
                covered += spans.get(next).text().length();
            }
            if (images.containsKey(base + start) || fields.containsKey(base + start) || graphics.containsKey(base + start)) {
                if (end != start + 1) { throw failure(TextLayoutException.Code.INVALID_TEXT, base + start); }
                var field = fields.get(base + start);
                if (field != null && (field.style().fontSize() != span.fontSize() || field.style().rgb() != span.rgb()
                        || field.style().baselineShift() != span.baselineShift() || field.style().underline() != span.underline()
                        || field.style().strikeThrough() != span.strikeThrough())) {
                    throw failure(TextLayoutException.Code.INVALID_TEXT, base + start);
                }
                mapping.add(base + start);
                ranges.add(new Range(value.length(), value.length() + 1, null, span, images.get(base + start), fields.get(base + start), graphics.get(base + start)));
                value.append('\ufffc');
                boundaries.add(value.length());
                start = end;
                continue;
            }
            StringBuilder cluster = new StringBuilder();
            var replaced = new HashSet<Integer>();
            for (int cursor = base + start; cursor < base + end;) {
                if ((work++ & 1023) == 0) { com.mirakyux.export4j.model.ExecutionContext.checkpoint(); }
                int original = source.codePointAt(cursor);
                int cp = original;
                if (cp >= 0xd800 && cp <= 0xdfff || Character.isISOControl(cp)
                        || Character.getType(cp) == Character.LINE_SEPARATOR || Character.getType(cp) == Character.PARAGRAPH_SEPARATOR) {
                    throw failure(TextLayoutException.Code.INVALID_TEXT, cursor);
                }
                if (!isFormat(cp) && span.fonts().stream().noneMatch(f -> f.glyph(original).isPresent())) {
                    if (span.fontGroup().missingGlyphPolicy() == MissingGlyphPolicy.ERROR) { throw failure(TextLayoutException.Code.MISSING_GLYPH, cursor); }
                    cp = span.fontGroup().placeholderCodePoint();
                    replaced.add(cursor);
                }
                for (int i = 0; i < Character.charCount(cp); i++) { mapping.add(cursor); }
                cluster.appendCodePoint(cp);
                cursor += Character.charCount(original);
            }
            int selected = -1;
            Font physical = null;
            for (int index = 0; index < span.fonts().size(); index++) {
                var data = span.fonts().get(index).data();
                String key = data.id() + ":" + span.fontSize();
                Font candidate = fonts.get(key);
                if (candidate == null) {
                    candidate = physical(data, span.fontSize());
                    fonts.put(key, candidate);
                }
                Font font = candidate;
                if (covers(font, cluster)) { selected = index; physical = candidate; break; }
            }
            if (selected < 0) { throw failure(TextLayoutException.Code.MISSING_GLYPH, base + start); }
            String id = span.fonts().get(selected).data().id();
            for (int cursor = base + start; cursor < base + end;) {
                if ((work++ & 1023) == 0) { com.mirakyux.export4j.model.ExecutionContext.checkpoint(); }
                int cp = source.codePointAt(cursor);
                if (replaced.contains(cursor)) {
                    diagnostics.add(new TextDiagnostic(TextDiagnostic.Code.MISSING_GLYPH_REPLACED, cursor, cursor + Character.charCount(cp), id, cp, span.fontGroup().placeholderCodePoint()));
                } else if (selected > 0 && !isFormat(cp)) {
                    diagnostics.add(new TextDiagnostic(TextDiagnostic.Code.FONT_FALLBACK, cursor, cursor + Character.charCount(cp), id));
                }
                cursor += Character.charCount(cp);
            }
            int from = value.length();
            value.append(cluster);
            boundaries.add(value.length());
            start = end;
            if (!ranges.isEmpty()) {
                var previous = ranges.getLast();
                if (previous.image() == null && previous.font() == physical && previous.style() == span) {
                    ranges.set(ranges.size() - 1, new Range(previous.start(), value.length(), physical, span));
                    continue;
                }
            }
            ranges.add(new Range(from, value.length(), physical, span));
        }
        mapping.add(limit);
        return new Prepared(value.toString(), mapping, ranges, boundaries);
    }

    private static boolean covers(Font font, StringBuilder cluster) {
        int work = 0;
        for (int cursor = 0; cursor < cluster.length();) {
            if ((++work & 1023) == 0) { com.mirakyux.export4j.model.ExecutionContext.checkpoint(); }
            int cp = cluster.codePointAt(cursor);
            if (!isFormat(cp) && !font.canDisplay(cp)) { return false; }
            cursor += Character.charCount(cp);
        }
        return true;
    }

    private static boolean sameStyle(StyledSpan first, StyledSpan second) {
        return first.fontGroup().equals(second.fontGroup()) && first.fontSize() == second.fontSize()
                && first.rgb() == second.rgb() && first.baselineShift() == second.baselineShift()
                && first.underline() == second.underline() && first.strikeThrough() == second.strikeThrough();
    }

    private static int pieceAt(List<Range> pieces, int position) {
        int low = 0; int high = pieces.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (pieces.get(middle).end() <= position) { low = middle + 1; } else { high = middle; }
        }
        return low;
    }

    private static void retainShapingBoundaries(Prepared prepared, Bidi bidi, char[] chars) {
        for (int run = 0; run < bidi.getRunCount(); run++) {
            com.mirakyux.export4j.model.ExecutionContext.checkpoint();
            List<Range> pieces = new ArrayList<>();
            for (var range : prepared.ranges()) {
                int start = Math.max(bidi.getRunStart(run), range.start());
                int end = Math.min(bidi.getRunLimit(run), range.end());
                if (start < end) { pieces.add(new Range(start, end, range.font(), range.style(), range.image(), range.field(), range.graphic())); }
            }
            for (int index = 0; index < pieces.size();) {
                var first = pieces.get(index++);
                if (first.font() == null) { continue; }
                int last = index;
                while (last < pieces.size() && pieces.get(last - 1).end() == pieces.get(last).start()
                        && first.font() == pieces.get(last).font()) { last++; }
                int end = pieces.get(last - 1).end();
                int flags = (bidi.getRunLevel(run) & 1) == 0 ? Font.LAYOUT_LEFT_TO_RIGHT : Font.LAYOUT_RIGHT_TO_LEFT;
                var vector = first.font().layoutGlyphVector(FRC, chars, first.start(), end, flags);
                var clusters = shapingBoundaries(vector, first.start(), end, prepared.value());
                prepared.boundaries().subSet(first.start(), false, end, false).retainAll(clusters);
                validateShapingStyles(clusters, pieces.subList(index - 1, last), prepared.source());
                index = last;
            }
        }
    }

    private static NavigableSet<Integer> shapingBoundaries(java.awt.font.GlyphVector vector,
            int start, int end, String value) {
        var clusters = new TreeSet<Integer>();
        var consumed = new ArrayList<Integer>();
        clusters.add(start);
        clusters.add(end);
        for (int glyph = 0; glyph < vector.getNumGlyphs(); glyph++) {
            int index = start + vector.getGlyphCharIndex(glyph);
            clusters.add(index);
            // Some JDK shapers retain a zero-advance part of a ligature (for example Arabic
            // lam/alef), rather than omitting its char index. Its ink may remain nonempty.
            int cp = value.codePointAt(index);
            if (index > start && !isFormat(cp) && !Character.isWhitespace(cp)
                    && vector.getGlyphPosition(glyph).equals(vector.getGlyphPosition(glyph + 1))) {
                consumed.add(index);
            }
        }
        clusters.removeAll(consumed);
        return clusters;
    }

    private static void validateShapingStyles(NavigableSet<Integer> clusters, List<Range> pieces,
            List<Integer> source) {
        for (int boundary : clusters) {
            if (boundary == pieces.getLast().end()) { break; }
            int end = clusters.higher(boundary);
            int first = pieceAt(pieces, boundary);
            int last = pieceAt(pieces, end - 1);
            for (int index = first + 1; index <= last; index++) {
                if (!sameStyle(pieces.get(first).style(), pieces.get(index).style())) {
                    throw failure(TextLayoutException.Code.INVALID_TEXT, source.get(boundary));
                }
            }
        }
    }

    private static boolean isFormat(int cp) { return Character.getType(cp) == Character.FORMAT; }

    private static TextLayoutException failure(TextLayoutException.Code code, int source) {
        return new TextLayoutException(code, source, "OpenType paragraph failed: " + code);
    }

    private static List<TextOutline.Segment> paths(Shape shape) {
        List<TextOutline.Segment> result = new ArrayList<>();
        double[] c = new double[6];
        double x = 0;
        double y = 0;
        for (var it = shape.getPathIterator(null); !it.isDone(); it.next()) {
            switch (it.currentSegment(c)) {
                case PathIterator.SEG_MOVETO -> { result.add(new TextOutline.Segment(TextOutline.Operation.MOVE, List.of(c[0], c[1]))); x = c[0]; y = c[1]; }
                case PathIterator.SEG_LINETO -> { result.add(new TextOutline.Segment(TextOutline.Operation.LINE, List.of(c[0], c[1]))); x = c[0]; y = c[1]; }
                case PathIterator.SEG_QUADTO -> { result.add(new TextOutline.Segment(TextOutline.Operation.CURVE, List.of(x + (c[0] - x) * 2 / 3, y + (c[1] - y) * 2 / 3, c[2] + (c[0] - c[2]) * 2 / 3, c[3] + (c[1] - c[3]) * 2 / 3, c[2], c[3]))); x = c[2]; y = c[3]; }
                case PathIterator.SEG_CUBICTO -> { result.add(new TextOutline.Segment(TextOutline.Operation.CURVE, List.of(c[0], c[1], c[2], c[3], c[4], c[5]))); x = c[4]; y = c[5]; }
                case PathIterator.SEG_CLOSE -> result.add(new TextOutline.Segment(TextOutline.Operation.CLOSE, List.of()));
                default -> throw new IllegalArgumentException("unsupported outline");
            }
            if (result.size() > 2_000_000) { throw failure(TextLayoutException.Code.BUDGET_EXCEEDED, 0); }
        }
        return result;
    }
}
