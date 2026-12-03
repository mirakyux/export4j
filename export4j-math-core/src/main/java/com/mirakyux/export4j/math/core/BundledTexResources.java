// SPDX-License-Identifier: Apache-2.0
package com.mirakyux.export4j.math.core;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.scilab.forge.jlatexmath.TeXFormula;
import org.w3c.dom.Element;
import org.xml.sax.SAXException;

/** Read the data packaged with the pinned renderer, independently of its mutable command registry. */
final class BundledTexResources {
    private BundledTexResources() { }

    static Set<String> symbols() {
        var result = new HashSet<String>();
        for (var entry : elements("TeXSymbols.xml", "Symbol")) {
            result.add(entry.getAttribute("name"));
        }
        return Set.copyOf(result);
    }

    static List<String> fonts() {
        var result = new ArrayList<String>();
        for (var entry : elements("DefaultTeXFont.xml", "Metrics")) {
            String metrics = entry.getAttribute("include");
            String font = elements(metrics, "Font").getFirst().getAttribute("name");
            result.add(metrics.substring(0, metrics.lastIndexOf('/') + 1) + font);
        }
        return result.stream().distinct().toList();
    }

    /** Keep single math atoms. A font mapping that needs a TeX expression or a
     * combining accent is not a literal-symbol alias. */
    static Map<Character, String> unicodeAtoms() {
        var result = new HashMap<Character, String>();
        for (var entry : elements("TeXFormulaSettings.xml", "Map")) {
            String literal = entry.getAttribute("char");
            if (literal.length() != 1 || literal.charAt(0) <= 127) { continue; }
            String name = entry.getAttribute("symbol");
            if (entry.hasAttribute("formula")) {
                String formula = entry.getAttribute("formula");
                if (!formula.startsWith("\\")) { continue; }
                name = formula.substring(1);
            }
            if (name.matches("[A-Za-z]+")) { result.putIfAbsent(literal.charAt(0), name); }
        }
        return Map.copyOf(result);
    }

    private static List<Element> elements(String name, String tag) {
        try (var input = TeXFormula.class.getResourceAsStream(name)) {
            if (input == null) { throw new IllegalStateException("Missing bundled TeX resource: " + name); }
            var factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            var nodes = factory.newDocumentBuilder().parse(input).getElementsByTagName(tag);
            var result = new ArrayList<Element>(nodes.getLength());
            for (int i = 0; i < nodes.getLength(); i++) { result.add((Element) nodes.item(i)); }
            return result;
        } catch (IOException | ParserConfigurationException | SAXException failure) {
            throw new IllegalStateException("Cannot read bundled TeX resource: " + name, failure);
        }
    }
}
