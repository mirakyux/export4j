// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.math.docx;

import com.mirakyux.export4j.math.api.MathException;
import com.mirakyux.export4j.math.api.MathOptions;

import com.mirakyux.export4j.adapter.docx.DocxMath;
import com.mirakyux.export4j.model.ExecutionContext;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Offline parser for the explicitly supported semantic TeX subset. No macro expansion occurs. */
final class TexToDocx {
    private static final Map<String, String> SYMBOLS = loadSymbols();
    private static final Set<String> FUNCTIONS = Set.of("sin", "cos", "tan", "cot", "sec", "csc",
            "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "coth", "log", "ln", "lg", "exp",
            "arg", "deg", "det", "dim", "gcd", "hom", "ker", "Pr");
    private static final Map<String, String> LIMIT_FUNCTIONS = Map.of(
            "lim", "lim", "limsup", "lim sup", "liminf", "lim inf", "min", "min", "max", "max",
            "inf", "inf", "sup", "sup");
    private static final Map<String, DocxMath.Operator> OPERATORS = Map.of(
            "sum", DocxMath.Operator.SUM, "prod", DocxMath.Operator.PRODUCT, "int", DocxMath.Operator.INTEGRAL,
            "iint", DocxMath.Operator.DOUBLE_INTEGRAL, "oint", DocxMath.Operator.CONTOUR_INTEGRAL);
    private static final Map<String, String> ACCENTS = Map.of(
            "hat", "\u0302", "tilde", "\u0303", "bar", "\u0304", "breve", "\u0306", "dot", "\u0307",
            "ddot", "\u0308", "check", "\u030c", "acute", "\u0301", "grave", "\u0300", "vec", "\u20d7");
    private static final Set<String> MATRICES = Set.of("matrix", "pmatrix", "bmatrix", "Bmatrix", "vmatrix", "Vmatrix", "cases");
    private static final Set<String> OPERAND_COMMANDS = Set.of("left", "sqrt", "frac", "begin", "mathrm", "mathit", "mathbf",
            "text", "textrm", "textit", "textbf", "overline", "underline", "infty", "partial", "nabla", "ell", "hbar");
    private static final DocxMath EMPTY = new DocxMath.Sequence(List.of());
    private enum Stop { END, GROUP, DEGREE, RIGHT, CELL, PARENTHESES, BRACKETS }
    private final String source;
    private final MathOptions options;
    private int index;
    private int commands;
    private int cells;

    private TexToDocx(String source, MathOptions options) {
        this.source = source;
        this.options = options;
    }

    private static Map<String, String> loadSymbols() {
        var input = TexToDocx.class.getResourceAsStream("tex-symbols.tsv");
        if (input == null) { throw new IllegalStateException("Missing DOCX TeX symbol data"); }
        var symbols = new HashMap<String, String>();
        try (var reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.US_ASCII))) {
            for (String row; (row = reader.readLine()) != null;) {
                if (row.startsWith("#")) { continue; }
                int tab = row.indexOf('\t');
                int codePoint = Integer.parseInt(row, tab + 1, row.length(), 16);
                symbols.put(row.substring(0, tab), Character.toString(codePoint));
            }
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed reading DOCX TeX symbol data", failure);
        }
        // Preserve established aliases and glyph choices.
        symbols.putAll(Map.of("varsigma", "ς", "Upsilon", "Υ", "in", "∈", "neq", "≠",
                "to", "→", "ldots", "…", "dots", "…", "quad", "\u2003", "qquad", "\u2003\u2003"));
        return Map.copyOf(symbols);
    }

    static DocxMath parse(String tex, MathOptions options) {
        Objects.requireNonNull(tex, "tex");
        Objects.requireNonNull(options, "options");
        ExecutionContext.checkpoint();
        if (tex.length() > options.maxSourceLength()) { throw limit(); }
        if (tex.isBlank()) { throw invalid(); }
        validateSource(tex, options);
        var parser = new TexToDocx(tex, options);
        return parser.sequence(Stop.END, 0, null);
    }

    /** The depth counts every recursive argument, including unbraced command arguments. */
    private DocxMath sequence(Stop stop, int depth, DocxMath.Style style) {
        var elements = new ArrayList<DocxMath>();
        while (true) {
            space();
            if (index == source.length()) {
                if (stop != Stop.END) { throw invalid(); }
                return pack(elements);
            }
            char value = source.charAt(index);
            if (closingFence(value, stop)) {
                index++;
                return pack(elements);
            }
            if (stop == Stop.RIGHT && commandAt("right") || stop == Stop.CELL && matrixBoundary()) {
                return pack(elements);
            }
            if (value == '}') { throw invalid(); }
            elements.add(term(depth + 1, style, stop));
        }
    }

    private DocxMath term(int depth, DocxMath.Style style, Stop stop) {
        String command = peekWord();
        int first = source.codePointAt(index);
        var operator = first == '\\' ? OPERATORS.get(command) : DocxMath.Operator.fromCodePoint(first).orElse(null);
        var base = first == '^' || first == '_' ? EMPTY : atom(depth, style, stop);
        return scripts(base, command, operator, depth, style, stop);
    }

    private DocxMath scripts(DocxMath base, String command, DocxMath.Operator operator,
            int depth, DocxMath.Style style, Stop stop) {
        boolean limitFunction = LIMIT_FUNCTIONS.containsKey(command);
        DocxMath lower = null;
        DocxMath upper = null;
        int primes = 0;
        DocxMath.LimitLocation location = null;
        while (true) {
            space();
            if (index == source.length()) { break; }
            char script = source.charAt(index);
            if (script == '\'') {
                index++;
                primes++;
            } else if (script == '^') {
                index++;
                if (upper != null || primes != 0) { throw invalid(); }
                upper = atom(depth, style, stop);
            } else if (script == '_') {
                index++;
                if (lower != null) { throw invalid(); }
                lower = atom(depth, style, stop);
            } else if ((operator != null || limitFunction) && (commandAt("limits") || commandAt("nolimits"))) {
                if (location != null) { throw invalid(); }
                index++;
                location = readCommand().equals("limits") ? DocxMath.LimitLocation.UNDER_OVER : DocxMath.LimitLocation.SUB_SUP;
            } else {
                break;
            }
        }
        if (primes != 0) { upper = withPrimes(upper, primes); }
        if (operator != null) {
            if (location == null) { location = operatorLocation(operator); }
            return nary(operator, lower, upper, operand(depth + 1, style, stop), location);
        }
        if (limitFunction && (location == DocxMath.LimitLocation.UNDER_OVER || location == null && options.display())) {
            if (lower != null) { base = new DocxMath.LowerLimit(base, lower); }
            if (upper != null) { base = new DocxMath.UpperLimit(base, upper); }
        } else {
            if (lower != null && upper != null) { base = new DocxMath.SubSuperscript(base, lower, upper); }
            else if (lower != null) { base = new DocxMath.Subscript(base, lower); }
            else if (upper != null) { base = new DocxMath.Superscript(base, upper); }
        }
        if (limitFunction || FUNCTIONS.contains(command)) {
            var argument = operand(depth + 1, style, stop);
            if (argument != EMPTY) { return new DocxMath.Function(base, argument); }
        }
        return base;
    }

    private static DocxMath withPrimes(DocxMath upper, int count) {
        var prime = new DocxMath.Run("′", DocxMath.Style.PLAIN);
        var primes = Collections.<DocxMath>nCopies(count, prime);
        if (upper == null) { return pack(primes); }
        var elements = new ArrayList<>(upper instanceof DocxMath.Sequence sequence ? sequence.elements() : List.of(upper));
        elements.addAll(primes);
        return new DocxMath.Sequence(elements);
    }

    private DocxMath.LimitLocation operatorLocation(DocxMath.Operator operator) {
        return options.display() && (operator == DocxMath.Operator.SUM || operator == DocxMath.Operator.PRODUCT)
                ? DocxMath.LimitLocation.UNDER_OVER : DocxMath.LimitLocation.SUB_SUP;
    }

    private DocxMath.Nary nary(DocxMath.Operator operator, DocxMath lower, DocxMath upper, DocxMath operand,
            DocxMath.LimitLocation location) {
        return new DocxMath.Nary(operator, Optional.ofNullable(lower), Optional.ofNullable(upper), operand, location, options.display());
    }

    /** A single TeX atom with scripts is the implicit operand. Delimited groups are one atom. */
    private DocxMath operand(int depth, DocxMath.Style style, Stop stop) {
        space();
        if (index == source.length()) { return EMPTY; }
        int first = source.codePointAt(index);
        if ((first == '(' || first == '[') && hasClosingFence((char) first)) {
            var fence = ordinaryFence((char) first, depth, style);
            return scripts(fence, "", null, depth, style, stop);
        }
        if (first == '{' || Character.isLetterOrDigit(first) || first == '\\' && operandCommand(peekWord())
                || DocxMath.Operator.fromCodePoint(first).isPresent()) {
            return term(depth, style, stop);
        }
        return EMPTY;
    }

    private static boolean operandCommand(String command) {
        String symbol = SYMBOLS.get(command);
        return OPERAND_COMMANDS.contains(command) || FUNCTIONS.contains(command) || LIMIT_FUNCTIONS.containsKey(command)
                || OPERATORS.containsKey(command) || ACCENTS.containsKey(command)
                || symbol != null && Character.isLetterOrDigit(symbol.codePointAt(0));
    }

    private DocxMath ordinaryFence(char first, int depth, DocxMath.Style style) {
        if (depth > options.maxDepth()) { throw limit(); }
        index++;
        var nested = first == '(' ? Stop.PARENTHESES : Stop.BRACKETS;
        var content = sequence(nested, depth, style);
        return new DocxMath.Delimiter(Character.toString(first), first == '(' ? ")" : "]", "|",
                List.of(content), false, DocxMath.DelimiterShape.MATCH);
    }

    private static boolean closingFence(char value, Stop stop) {
        return stop == Stop.GROUP && value == '}' || stop == Stop.PARENTHESES && value == ')'
                || (stop == Stop.DEGREE || stop == Stop.BRACKETS) && value == ']';
    }

    private boolean hasClosingFence(char first) {
        char last = first == '(' ? ')' : ']';
        int depth = 1;
        int braces = 0;
        for (int offset = index + 1; offset < source.length(); offset++) {
            ExecutionContext.checkpoint();
            char token = source.charAt(offset);
            if (token == '\\') { offset++; }
            else if (token == '{') { braces++; }
            else if (token == '}') { if (braces-- == 0) { return false; } }
            else if (braces == 0 && token == first) { depth++; }
            else if (braces == 0 && token == last && --depth == 0) { return true; }
        }
        return false;
    }

    private DocxMath atom(int depth, DocxMath.Style style, Stop stop) {
        ExecutionContext.checkpoint();
        if (depth > options.maxDepth()) { throw limit(); }
        space();
        if (index == source.length() || stop == Stop.RIGHT && commandAt("right")
                || stop == Stop.CELL && matrixBoundary()) { throw invalid(); }
        char leading = source.charAt(index);
        if ((stop == Stop.PARENTHESES || stop == Stop.BRACKETS) && (leading == '(' || leading == '[')
                && hasClosingFence(leading)) {
            return ordinaryFence(leading, depth, style);
        }
        int value = source.codePointAt(index);
        index += Character.charCount(value);
        if (value == '{') { return sequence(Stop.GROUP, depth, style); }
        if (value == '}' || value == '^' || value == '_' || value <= Character.MAX_VALUE && closingFence((char) value, stop)) {
            throw invalid();
        }
        if (value == '&' || value == '$' || value == '%' || value == '#' || value == '~'
                || value == '\'' || value == '`' || value == '"' || value == '\ufffc') {
            throw unsupported();
        }
        if (value != '\\') {
            var operator = DocxMath.Operator.fromCodePoint(value).orElse(null);
            if (operator != null) { return nary(operator, null, null, EMPTY, operatorLocation(operator)); }
            return run(Character.toString(value), style, variable(value, true));
        }
        String command = readCommand();
        if (!asciiLetter(command.charAt(0))) {
            return switch (command) {
                case "{", "}", "%", "_", "#", "$", "&" -> run(command, style, false);
                case "," -> run("\u2009", style, false);
                case ":" -> run("\u2005", style, false);
                case ";" -> run("\u2004", style, false);
                case " " -> run(" ", style, false);
                case "|" -> run("‖", style, false);
                default -> throw unsupported();
            };
        }
        return switch (command) {
            case "frac" -> new DocxMath.Fraction(atom(depth + 1, style, stop), atom(depth + 1, style, stop));
            case "sqrt" -> {
                space();
                Optional<DocxMath> degree = Optional.empty();
                if (index < source.length() && source.charAt(index) == '[') {
                    index++;
                    degree = Optional.of(sequence(Stop.DEGREE, depth, style));
                }
                yield new DocxMath.Radical(atom(depth + 1, style, stop), degree);
            }
            case "left" -> delimited(depth, style);
            case "begin" -> matrix(depth, style);
            case "right", "end" -> throw invalid();
            case "overline" -> new DocxMath.Bar(atom(depth + 1, style, stop), DocxMath.BarPosition.ABOVE);
            case "underline" -> new DocxMath.Bar(atom(depth + 1, style, stop), DocxMath.BarPosition.BELOW);
            case "mathrm" -> atom(depth + 1, DocxMath.Style.PLAIN, stop);
            case "mathit" -> atom(depth + 1, DocxMath.Style.ITALIC, stop);
            case "mathbf" -> atom(depth + 1, DocxMath.Style.BOLD, stop);
            case "text", "textrm", "textit", "textbf" -> text(command, depth);
            default -> {
                var operator = OPERATORS.get(command);
                if (operator != null) { yield nary(operator, null, null, EMPTY, operatorLocation(operator)); }
                if (FUNCTIONS.contains(command)) { yield run(command, DocxMath.Style.PLAIN, false); }
                String limitName = LIMIT_FUNCTIONS.get(command);
                if (limitName != null) { yield run(limitName, DocxMath.Style.PLAIN, false); }
                String accent = ACCENTS.get(command);
                if (accent != null) { yield new DocxMath.Accent(atom(depth + 1, style, stop), accent); }
                String symbol = SYMBOLS.get(command);
                if (symbol != null) { yield run(symbol, style, variable(symbol.codePointAt(0), false)); }
                throw unsupported();
            }
        };
    }

    private DocxMath delimited(int depth, DocxMath.Style style) {
        String opening = delimiter();
        var content = sequence(Stop.RIGHT, depth, style);
        index++;
        readCommand(); // sequence stops at the matching right command.
        return new DocxMath.Delimiter(opening, delimiter(), content);
    }

    private String delimiter() {
        space();
        if (index == source.length()) { throw invalid(); }
        char token = source.charAt(index++);
        if ("()[]|".indexOf(token) >= 0) { return String.valueOf(token); }
        if (token == '.') { return ""; }
        if (token != '\\') { throw unsupported(); }
        return switch (readCommand()) {
            case "{", "lbrace" -> "{";
            case "}", "rbrace" -> "}";
            case "vert", "lvert", "rvert" -> "|";
            case "|", "Vert", "lVert", "rVert" -> "‖";
            case "langle" -> "⟨";
            case "rangle" -> "⟩";
            case "lfloor" -> "⌊";
            case "rfloor" -> "⌋";
            case "lceil" -> "⌈";
            case "rceil" -> "⌉";
            default -> throw unsupported();
        };
    }

    private DocxMath matrix(int depth, DocxMath.Style style) {
        String environment = environmentName();
        if (!MATRICES.contains(environment)) { throw unsupported(); }
        boolean cases = environment.equals("cases");
        var rows = new ArrayList<List<DocxMath>>();
        var row = new ArrayList<DocxMath>();
        int width = -1;
        while (true) {
            if (++cells > 64) { throw limit(); }
            row.add(sequence(Stop.CELL, depth, style));
            if (source.charAt(index) == '&') {
                index++;
                continue;
            }
            if (width < 0) { width = row.size(); }
            if (width != row.size() || cases && width != 2) { throw invalid(); }
            rows.add(row);
            if (!source.startsWith("\\\\", index)) { break; }
            index++;
            readCommand();
            space();
            if (commandAt("end")) { break; }
            if (index < source.length() && source.charAt(index) == '[') { throw unsupported(); }
            row = new ArrayList<>();
        }
        index++;
        if (!readCommand().equals("end") || !environmentName().equals(environment)) { throw invalid(); }
        var columns = Collections.nCopies(width, cases ? DocxMath.ColumnAlignment.LEFT : DocxMath.ColumnAlignment.CENTER);
        var content = new DocxMath.Matrix(rows, columns, DocxMath.BaseAlignment.CENTER);
        return switch (environment) {
            case "pmatrix" -> new DocxMath.Delimiter("(", ")", content);
            case "bmatrix" -> new DocxMath.Delimiter("[", "]", content);
            case "Bmatrix" -> new DocxMath.Delimiter("{", "}", content);
            case "vmatrix" -> new DocxMath.Delimiter("|", "|", content);
            case "Vmatrix" -> new DocxMath.Delimiter("‖", "‖", content);
            case "cases" -> new DocxMath.Delimiter("{", "", content);
            default -> content;
        };
    }

    private boolean matrixBoundary() {
        return source.charAt(index) == '&' || source.startsWith("\\\\", index) || commandAt("end");
    }

    private String environmentName() {
        space();
        if (index == source.length() || source.charAt(index++) != '{') { throw invalid(); }
        int start = index;
        while (index < source.length() && asciiLetter(source.charAt(index))) { index++; }
        if (index == start || index == source.length() || source.charAt(index++) != '}') { throw invalid(); }
        return source.substring(start, index - 1);
    }

    private String peekWord() {
        if (source.charAt(index) != '\\') { return ""; }
        int start = index + 1;
        int end = start;
        while (end < source.length() && asciiLetter(source.charAt(end))) { end++; }
        return source.substring(start, end);
    }

    private boolean commandAt(String name) {
        int end = index + name.length() + 1;
        return source.startsWith("\\" + name, index) && (end == source.length() || !asciiLetter(source.charAt(end)));
    }

    private String readCommand() {
        if (++commands > options.maxCommands()) { throw limit(); }
        if (index == source.length()) { throw invalid(); }
        int start = index;
        while (index < source.length() && asciiLetter(source.charAt(index))) { index++; }
        if (index == start) { index++; }
        return source.substring(start, index);
    }

    /** A text group preserves whitespace and explicit literal escapes, never expands commands. */
    private DocxMath text(String command, int depth) {
        space();
        if (index == source.length() || source.charAt(index++) != '{') { throw invalid(); }
        if (depth + 1 > options.maxDepth()) { throw limit(); }
        var text = new StringBuilder();
        while (index < source.length()) {
            ExecutionContext.checkpoint();
            int value = source.codePointAt(index);
            index += Character.charCount(value);
            if (value == '}') {
                var style = switch (command) {
                    case "textbf" -> DocxMath.Style.BOLD;
                    case "textit" -> DocxMath.Style.ITALIC;
                    default -> DocxMath.Style.NORMAL_TEXT;
                };
                return new DocxMath.Run(text.toString(), style);
            }
            if (value == '{' || value == '$' || value == '%' || value == '#' || value == '~'
                    || value == '&' || value == '_' || value == '^' || value == '\ufffc') {
                throw unsupported();
            }
            if (value == '\\') {
                if (++commands > options.maxCommands()) { throw limit(); }
                if (index == source.length()) { throw invalid(); }
                char escaped = source.charAt(index++);
                if ("{}%_#$& ".indexOf(escaped) < 0) { throw unsupported(); }
                text.append(escaped);
            } else {
                if (Character.isISOControl(value)) { throw unsupported(); }
                text.appendCodePoint(value);
            }
        }
        throw invalid();
    }

    private void space() {
        while (index < source.length() && Character.isWhitespace(source.charAt(index))) {
            ExecutionContext.checkpoint();
            index++;
        }
    }

    private static DocxMath run(String text, DocxMath.Style style, boolean letter) {
        return new DocxMath.Run(text, style == null ? letter ? DocxMath.Style.ITALIC : DocxMath.Style.PLAIN : style);
    }

    private static boolean variable(int codePoint, boolean literal) {
        if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.GREEK) {
            return Character.isLowerCase(codePoint);
        }
        return literal && Character.isLetter(codePoint);
    }

    private static DocxMath pack(List<DocxMath> values) {
        return values.size() == 1 ? values.getFirst() : new DocxMath.Sequence(values);
    }

    /** Apply lexical budgets to the complete input before any unsupported construct can stop parsing. */
    private static void validateSource(String tex, MathOptions options) {
        int commands = 0;
        int braces = 0;
        boolean escaped = false;
        boolean malformed = false;
        for (int index = 0; index < tex.length();) {
            ExecutionContext.checkpoint();
            int value = tex.codePointAt(index);
            if (value >= 0xd800 && value <= 0xdfff || value == 0xfffe || value == 0xffff
                    || Character.isISOControl(value) && value != '\t' && value != '\r' && value != '\n') {
                malformed = true;
            }
            if (escaped) {
                escaped = false;
            } else if (value == '\\') {
                if (++commands > options.maxCommands()) { throw limit(); }
                escaped = true;
            } else if (value == '{') {
                if (++braces > options.maxDepth()) { throw limit(); }
            } else if (value == '}') {
                if (braces == 0) { malformed = true; }
                else { braces--; }
            }
            index += Character.charCount(value);
        }
        if (malformed || braces != 0 || escaped) { throw invalid(); }
    }

    private static boolean asciiLetter(char value) {
        return value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    private static MathException invalid() { return new MathException(MathException.Reason.INVALID_SYNTAX); }
    private static MathException unsupported() { return new MathException(MathException.Reason.UNSUPPORTED_SYNTAX); }
    private static MathException limit() { return new MathException(MathException.Reason.LIMIT_EXCEEDED); }
}
