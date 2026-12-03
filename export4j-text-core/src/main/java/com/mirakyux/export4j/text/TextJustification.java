// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.text;

import java.awt.font.TextHitInfo;
import java.awt.font.TextLayout;
import java.util.List;
import java.util.function.IntToDoubleFunction;

/** Precomputed horizontal expansion for physical-font outlines. Immutable and thread-safe.
 * Positions and available width are points relative to a shaped line; glyph shapes are never scaled.
 */
public final class TextJustification {
    private final List<Double> gaps;
    private final double step;

    private TextJustification(List<Double> gaps, double step) { this.gaps = gaps; this.step = step; }

    /** Computes visual gap positions from logical UTF-16 text. Only call for soft-wrapped lines.
     * Lines without eligible gaps retain their original advance. Text must match the supplied JDK layout.
     */
    public static TextJustification of(String text, TextLayout layout, double available) {
        if (text.length() != layout.getCharacterCount() || !Double.isFinite(available) || available < 0) {
            throw new IllegalArgumentException("invalid justification source or width");
        }
        return of(text, layout.getAdvance(), available, boundary -> layout.getCaretInfo(TextHitInfo.trailing(boundary - 1))[0]);
    }

    static TextJustification of(String text, double advance, double available, IntToDoubleFunction caretX) {
        var gaps = LineBreakRules.expansionBoundaries(text).stream()
                .map(boundary -> caretX.applyAsDouble(boundary))
                .filter(x -> x > 0 && x < advance).sorted().distinct().toList();
        return new TextJustification(gaps, gaps.isEmpty() ? 0 : Math.max(0, available - advance) / gaps.size());
    }

    /** Extra displacement at a visual glyph/object origin, in points. */
    public double shift(double x) {
        int low = 0; int high = gaps.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (gaps.get(middle) <= x + 0.00001) { low = middle + 1; } else { high = middle; }
        }
        return low * step;
    }

    public double expansion() { return gaps.size() * step; }
}
