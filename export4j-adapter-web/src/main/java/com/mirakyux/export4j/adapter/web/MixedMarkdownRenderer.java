// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.adapter.web;

import java.util.ArrayList;
import java.util.List;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Node;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.renderer.html.CoreHtmlNodeRenderer;
import org.commonmark.renderer.html.HtmlRenderer;

/** Internal CommonMark-to-supported-HTML bridge. Every emitted core node retains its original
 * source interval; raw HTML is validated later without removing unknown attributes or CSS. */
final class MixedMarkdownRenderer {
    record RawLine(int htmlEnd, int sourceEnd) { }
    record Range(int start, int end, int sourceStart, int sourceEnd, List<RawLine> rawLines) {
        int sourceOffset(int offset, ContentBudget budget) {
            for (var line : rawLines) {
                budget.work(1);
                if (offset <= line.htmlEnd()) { return line.sourceEnd() - (line.htmlEnd() - offset); }
            }
            throw new IllegalArgumentException("HTML source offset outside raw node");
        }
    }
    record Result(String html, List<Range> ranges) { }

    private MixedMarkdownRenderer() { }

    static Result render(Node tree, String source, ContentBudget budget, boolean literalTables) {
        if (literalTables) { literalTables(tree, source, budget); }
        var output = new StringBuilder();
        var ranges = new ArrayList<Range>();
        Appendable bounded = new Appendable() {
            @Override public Appendable append(CharSequence value) { return append(value, 0, value.length()); }
            @Override public Appendable append(CharSequence value, int start, int end) {
                budget.work(end - start); output.append(value, start, end); return this;
            }
            @Override public Appendable append(char value) { budget.work(1); output.append(value); return this; }
        };
        var builder = HtmlRenderer.builder().escapeHtml(false)
                .extensions(List.of(TablesExtension.create(), StrikethroughExtension.create()))
                .nodeRendererFactory(context -> new CoreHtmlNodeRenderer(context) {
                    @Override public void render(Node node) {
                        int start = output.length();
                        super.render(node);
                        int first = Integer.MAX_VALUE, last = -1;
                        for (var span : node.getSourceSpans()) {
                            first = Math.min(first, span.getInputIndex());
                            last = Math.max(last, span.getInputIndex() + span.getLength());
                        }
                        if (last < 0 || start == output.length()) { return; }
                        String raw = switch (node) {
                            case HtmlBlock block -> block.getLiteral();
                            case HtmlInline inline -> inline.getLiteral();
                            default -> "";
                        };
                        var exact = rawRange(node, raw, output, start, source, first, last, budget);
                        if (exact != null) { ranges.add(exact); }
                        if (exact == null || exact.start() != start || exact.end() != output.length()) {
                            ranges.add(new Range(start, output.length(), first, last, List.of()));
                        }
                    }
                });
        var renderer = builder.build();
        renderer.render(tree, bounded);
        return new Result(output.toString(), List.copyOf(ranges));
    }

    private static Range rawRange(Node node, String raw, StringBuilder output, int start,
            String source, int sourceStart, int sourceEnd, ContentBudget budget) {
        if (raw.isEmpty()) { return null; }
        budget.work(output.length() - start);
        int htmlStart = output.indexOf(raw, start);
        if (htmlStart < 0) { return null; }
        var lines = new ArrayList<RawLine>();
        int cursor = 0;
        // CommonMark joins source lines with LF. Confirm each span against the emitted literal
        // so CRLF and removed Markdown indentation do not shift ranges within raw HTML.
        for (var span : node.getSourceSpans()) {
            if (!lines.isEmpty()) {
                if (cursor >= raw.length() || raw.charAt(cursor++) != '\n') { return null; }
            }
            budget.work(1L + span.getLength());
            if (!raw.regionMatches(cursor, source, span.getInputIndex(), span.getLength())) { return null; }
            cursor += span.getLength();
            lines.add(new RawLine(htmlStart + cursor, span.getInputIndex() + span.getLength()));
        }
        if (cursor != raw.length() || lines.isEmpty()) { return null; }
        return new Range(htmlStart, htmlStart + cursor, sourceStart, sourceEnd, List.copyOf(lines));
    }
    private static void literalTables(Node tree, String source, ContentBudget budget) {
        var pending = new java.util.ArrayDeque<Node>(); pending.push(tree);
        while (!pending.isEmpty()) {
            var node = pending.pop(); budget.work(1);
            if (node instanceof TableBlock) {
                int first = Integer.MAX_VALUE, last = -1;
                for (var span : node.getSourceSpans()) {
                    first = Math.min(first, span.getInputIndex()); last = Math.max(last, span.getInputIndex() + span.getLength());
                }
                if (last < 0) { throw new IllegalArgumentException("Markdown table source range unavailable"); }
                String literal = source.substring(first, last); budget.work(literal.length());
                var replacement = new HtmlBlock(); replacement.setSourceSpans(node.getSourceSpans());
                replacement.setLiteral("<p style=\"white-space:pre-wrap\">" + literal.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") + "</p>");
                node.insertBefore(replacement); node.unlink();
            } else {
                for (var child = node.getLastChild(); child != null; child = child.getPrevious()) { pending.push(child); }
            }
        }
    }
}
