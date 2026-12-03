// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.adapter.web;

import com.mirakyux.export4j.model.ExecutionContext;
import com.mirakyux.export4j.model.InlineImage;
import com.mirakyux.export4j.model.processing.ProcessingException;
import com.mirakyux.export4j.model.processing.ProcessingIssue;
import com.mirakyux.export4j.model.processing.ProcessingPolicy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.jsoup.parser.ParseErrorList;

final class ImportSupport {
    private static final Pattern IGNORED_HTML_END_TAG = Pattern.compile(
            "Unexpected EndTag token \\[</(span|del|sub|sup)>] when in state \\[InBody]");
    private static final ProcessingPolicy.Rule MISSING_IMAGE_RULE =
            new ProcessingPolicy.Rule(ProcessingPolicy.Action.WARN, ProcessingPolicy.Treatment.DEGRADE);
    private ImportSupport() { }
    static final class LimitExceeded extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        LimitExceeded(String message) { super(message); }
    }
    static final class UnavailableTreatment extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        UnavailableTreatment(ImportFeature feature) { super("import treatment unavailable: " + feature); }
    }
    static final class State {
        final ImportLimits limits;
        final ProcessingPolicy policy;
        final String format;
        final ContentImportContext content;
        final InlineImage missingImagePlaceholder;
        private final int maxIssues;
        final List<ProcessingIssue> issues = new ArrayList<>();
        long work;
        long text;
        long tableSlots;
        int blocks;
        State(ImportLimits limits, ProcessingPolicy policy, String format) {
            this(limits, policy, format, null, null, limits.maxIssues());
        }
        State(ImportLimits limits, ProcessingPolicy policy, String format, ContentImportContext content,
                InlineImage missingImagePlaceholder, int maxIssues) {
            this.limits = limits; this.policy = policy; this.format = format; this.content = content;
            this.missingImagePlaceholder = missingImagePlaceholder; this.maxIssues = maxIssues;
        }
        void work(long count) {
            ExecutionContext.checkpoint();
            if (count > limits.maxWork() - work) { throw new LimitExceeded("import work budget exceeded"); }
            if (content != null) { content.budget.work(count); }
            work += count;
        }
        void text(int count) {
            textUnits(count);
            if (content != null) { content.object(count); }
        }
        private void textUnits(int count) {
            work(count); text += count;
            if (text > limits.maxTextUtf16()) { throw new LimitExceeded("import text budget exceeded"); }
            if (content != null) { content.budget.text(count); }
        }
        void text(String value) { textUnits(value.length()); if (content != null) { content.codePoints(value); } }
        void slots(long count) {
            if (count < 0 || count > limits.maxTableSlots() - tableSlots) { throw new LimitExceeded("import table slot budget exceeded"); }
            if (content != null) { content.budget.slots(count); content.node(); }
            tableSlots += count;
        }
        void row() { if (content != null) { content.row(); } }
        String id() {
            work(1);
            if (++blocks > limits.maxNodes()) { throw new LimitExceeded("import block budget exceeded"); }
            if (content != null) { return content.id(blocks); }
            return format.toLowerCase(java.util.Locale.ROOT) + "-" + blocks;
        }
        ProcessingPolicy.Treatment unsupported(ImportFeature feature, ProcessingIssue.Location location, String reason,
                List<String> effects, ProcessingPolicy.Treatment... allowed) {
            return unsupported(feature, location, reason, effects, rule(feature), allowed);
        }
        ProcessingPolicy.Rule rule(ImportFeature feature) { return policy.resolve(format, feature, "IMPORT"); }
        void invalidHtmlRepair(ProcessingIssue.Location location) {
            var strict = ProcessingPolicy.STRICT.resolve(format, ImportFeature.HTML_REPAIR, "IMPORT");
            unsupported(ImportFeature.HTML_REPAIR, location, "HTML parser repaired invalid input syntax", List.of(), strict);
        }
        boolean hasSourceElement(ProcessingIssue.Location location, String tag) {
            var mapped = sourceLocation(location);
            var source = content.source;
            int start = mapped.startUtf16();
            int end = mapped.endUtf16();
            String opening = "<" + tag;
            String closing = "</" + tag + ">";
            if (start < 0 || end - start < opening.length() + closing.length() + 1
                    || !source.regionMatches(true, start, opening, 0, opening.length())
                    || !source.regionMatches(true, end - closing.length(), closing, 0, closing.length())) {
                return false;
            }
            char afterTag = source.charAt(start + opening.length());
            return afterTag == '>' || Character.isWhitespace(afterTag);
        }
        int htmlRepairLimit() { return Math.min(maxIssues, 64); }
        void htmlRepairs(String parsedSource, ParseErrorList errors, Set<Integer> consumedClosingTags) {
            if (errors.size() > htmlRepairLimit()) { throw new LimitExceeded("HTML parser repair budget exceeded"); }
            for (var error : errors) {
                work(1);
                var match = IGNORED_HTML_END_TAG.matcher(error.getErrorMessage());
                // InBody can report a generic end tag while closing an element out of order.
                // Only accept an unmatched tag that did not close any tracked element.
                if (!match.matches() || consumedClosingTags.contains(error.getPosition())) {
                    invalidHtmlRepair(noLocation());
                    continue;
                }
                String token = "</" + match.group(1) + ">";
                int end = error.getPosition();
                int start = end - token.length();
                var location = noLocation();
                if (start >= 0 && end <= parsedSource.length() && parsedSource.regionMatches(true, start, token, 0, token.length())) {
                    location = location.range(start, end);
                    var mapped = sourceLocation(location);
                    String original = content.source;
                    if (mapped.startUtf16() >= 0 && mapped.endUtf16() - mapped.startUtf16() == token.length()
                            && original.regionMatches(true, mapped.startUtf16(), token, 0, token.length())) {
                        unsupported(ImportFeature.HTML_REPAIR, location, "HTML parser ignored an unmatched end tag",
                                List.of("UNMATCHED_END_TAG_IGNORED"), ProcessingPolicy.Treatment.DEGRADE);
                        continue;
                    }
                }
                invalidHtmlRepair(location);
            }
        }
        private static ProcessingIssue.Location noLocation() {
            return new ProcessingIssue.Location("", "BODY", "", List.of(), -1, -1);
        }
        ProcessingPolicy.Treatment missingImage(ProcessingIssue.Location location) {
            ImportFeature feature = ImportFeature.IMAGE_RESOURCE;
            var rule = missingImagePlaceholder == null ? rule(feature) : policy.resolve(format, feature, "IMPORT", MISSING_IMAGE_RULE);
            String effect = switch (rule.treatment()) {
                case DEGRADE -> missingImagePlaceholder == null ? "IMAGE_REPLACED_WITH_ALT_TEXT" : "IMAGE_REPLACED_WITH_PLACEHOLDER";
                case DISCARD -> "IMAGE_REMOVED";
                default -> "";
            };
            return unsupported(feature, location, "image is not explicitly registered", effect.isEmpty() ? List.of() : List.of(effect),
                    rule, ProcessingPolicy.Treatment.DEGRADE, ProcessingPolicy.Treatment.DISCARD);
        }
        private ProcessingPolicy.Treatment unsupported(ImportFeature feature, ProcessingIssue.Location location, String reason,
                List<String> effects, ProcessingPolicy.Rule rule, ProcessingPolicy.Treatment... allowed) {
            ExecutionContext.checkpoint();
            var issue = new ProcessingIssue("IMPORT", format, "MODEL", feature.name(), "IMPORT", sourceLocation(location),
                    reason, rule.action(), rule.treatment(), effects);
            if (rule.action() == ProcessingPolicy.Action.ERROR) { throw new ProcessingException(issue); }
            if (!List.of(allowed).contains(rule.treatment())) { throw new UnavailableTreatment(feature); }
            if (issues.size() >= maxIssues) { throw new LimitExceeded("import issue budget exceeded"); }
            issues.add(issue); return rule.treatment();
        }
        private ProcessingIssue.Location sourceLocation(ProcessingIssue.Location location) {
            if (content == null || location.startUtf16() < 0) { return location; }
            var range = content.originalRange(location.startUtf16(), location.endUtf16());
            return location.range(range[0], range[1]);
        }
    }
    static void imageDestination(String value) {
        String normalized = value.stripLeading().toLowerCase(Locale.ROOT);
        if (normalized.startsWith("javascript:") || normalized.startsWith("vbscript:")
                || value.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("invalid or executable image resource key");
        }
    }
    static void input(String source, State state) {
        if (source.length() > state.limits.maxInputUtf16()) { throw new IllegalArgumentException("import input budget exceeded"); }
        state.work(source.length()); int line = 0;
        for (int index = 0; index < source.length(); index++) {
            if ((index & 1023) == 0) { ExecutionContext.checkpoint(); }
            char value = source.charAt(index);
            if (value == '\r' || value == '\n') { line = 0; }
            else if (++line > state.limits.maxLineUtf16()) { throw new IllegalArgumentException("import line budget exceeded"); }
            if (value == 0) { throw new IllegalArgumentException("NUL is not accepted in import input"); }
            if (Character.isHighSurrogate(value)) {
                if (++index >= source.length() || !Character.isLowSurrogate(source.charAt(index))) { throw new IllegalArgumentException("invalid Unicode import input"); }
                if (++line > state.limits.maxLineUtf16()) { throw new IllegalArgumentException("import line budget exceeded"); }
            } else if (Character.isLowSurrogate(value)) { throw new IllegalArgumentException("invalid Unicode import input"); }
        }
    }
}
