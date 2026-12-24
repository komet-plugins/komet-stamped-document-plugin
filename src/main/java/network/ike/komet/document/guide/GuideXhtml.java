/*
 * Copyright © 2026 Knowledge Graphlet / IKE Network
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package network.ike.komet.document.guide;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the XHTML that the AsciiDoc engine writes and writes the page files that HL7's
 * publisher reads.
 *
 * <p>A page file is one {@code div} in the XHTML namespace. The publisher copies it into
 * a page that a browser later reads as HTML, so the text written here is well-formed XML
 * that an HTML reader also reads the same way: an element that HTML has no end tag for
 * is closed in its start tag, and every other element has an end tag, even when empty.
 */
final class GuideXhtml {

    /** The namespace of XHTML. */
    static final String NS = "http://www.w3.org/1999/xhtml";

    /** The elements that HTML writes with no end tag. */
    private static final Set<String> NO_END_TAG = Set.of("area", "base", "br", "col", "embed", "hr",
            "img", "input", "link", "meta", "param", "source", "track", "wbr");

    /** Named characters of HTML that XML does not know, as the numbers XML does know. */
    private static final Map<String, Integer> NAMED = Map.ofEntries(
            Map.entry("nbsp", 160), Map.entry("copy", 169), Map.entry("reg", 174), Map.entry("trade", 8482),
            Map.entry("mdash", 8212), Map.entry("ndash", 8211), Map.entry("hellip", 8230),
            Map.entry("lsquo", 8216), Map.entry("rsquo", 8217), Map.entry("ldquo", 8220), Map.entry("rdquo", 8221),
            Map.entry("larr", 8592), Map.entry("rarr", 8594), Map.entry("harr", 8596),
            Map.entry("le", 8804), Map.entry("ge", 8805), Map.entry("ne", 8800), Map.entry("times", 215),
            Map.entry("deg", 176), Map.entry("plusmn", 177), Map.entry("micro", 181), Map.entry("sect", 167),
            Map.entry("middot", 183), Map.entry("bull", 8226), Map.entry("check", 10003));

    private static final Pattern ENTITY = Pattern.compile("&([A-Za-z][A-Za-z0-9]*);");

    private GuideXhtml() {
    }

    /**
     * Parses the engine's text, which is a run of elements with no single root, as the
     * children of one {@code div}.
     *
     * @param text     the engine's XHTML
     * @param messages receives a line for each named character that XML does not know
     * @return the document whose root is the {@code div}
     * @throws Exception when the text is not well-formed
     */
    static Document parse(String text, Consumer<String> messages) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        String whole = "<div xmlns=\"" + NS + "\">" + numbered(text, messages) + "</div>";
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(whole)));
    }

    private static String numbered(String text, Consumer<String> messages) {
        Matcher matcher = ENTITY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String name = matcher.group(1);
            String with;
            if (Set.of("amp", "lt", "gt", "quot", "apos").contains(name)) {
                with = matcher.group();
            } else if (NAMED.containsKey(name)) {
                with = "&#" + NAMED.get(name) + ";";
            } else {
                messages.accept("the named character &" + name + "; is not one the export knows; it is written as text");
                with = "&amp;" + name + ";";
            }
            matcher.appendReplacement(out, Matcher.quoteReplacement(with));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Writes one page file: the element as the root, in the XHTML namespace.
     *
     * @param root the element
     * @return the text of the file
     */
    static String write(Element root) {
        StringBuilder out = new StringBuilder();
        write(root, out, true);
        return out.append('\n').toString();
    }

    private static void write(Node node, StringBuilder out, boolean root) {
        switch (node.getNodeType()) {
            case Node.ELEMENT_NODE -> {
                Element element = (Element) node;
                String name = name(element);
                out.append('<').append(name);
                if (root) {
                    out.append(" xmlns=\"").append(NS).append('"');
                }
                NamedNodeMap attributes = element.getAttributes();
                for (int i = 0; i < attributes.getLength(); i++) {
                    Node attribute = attributes.item(i);
                    if (!attribute.getNodeName().startsWith("xmlns")) {
                        out.append(' ').append(attribute.getNodeName()).append("=\"")
                                .append(escape(attribute.getNodeValue(), true)).append('"');
                    }
                }
                if (!element.hasChildNodes() && NO_END_TAG.contains(name)) {
                    out.append("/>");
                } else {
                    out.append('>');
                    for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
                        write(child, out, false);
                    }
                    out.append("</").append(name).append('>');
                }
            }
            case Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> out.append(escape(node.getNodeValue(), false));
            default -> {
                // A comment or a processing instruction is the engine's own; a page has none.
            }
        }
    }

    private static String escape(String text, boolean attribute) {
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append(attribute ? "&quot;" : "\"");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    /**
     * The name of an element without a prefix.
     *
     * @param element the element
     * @return its name
     */
    static String name(Element element) {
        return element.getLocalName() == null ? element.getTagName() : element.getLocalName();
    }

    /**
     * Whether an element has a class among its classes.
     *
     * @param element the element
     * @param name    the class
     * @return whether it has it
     */
    static boolean hasClass(Element element, String name) {
        for (String each : element.getAttribute("class").split("\\s+")) {
            if (each.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Gives an element a class it does not have yet.
     *
     * @param element the element
     * @param name    the class
     */
    static void addClass(Element element, String name) {
        if (!hasClass(element, name)) {
            String now = element.getAttribute("class").trim();
            element.setAttribute("class", now.isEmpty() ? name : now + " " + name);
        }
    }

    /**
     * Every element under a root, the root first, in the order of the text.
     *
     * @param root the root
     * @return the elements
     */
    static List<Element> elements(Element root) {
        List<Element> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Element element, List<Element> out) {
        out.add(element);
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element each) {
                collect(each, out);
            }
        }
    }

    /**
     * The children of a node as a list that stays as it is while the node changes.
     *
     * @param parent the node
     * @return its children
     */
    static List<Node> children(Node parent) {
        List<Node> out = new ArrayList<>();
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            out.add(child);
        }
        return out;
    }

    /**
     * Makes an element of XHTML.
     *
     * @param document the document it is for
     * @param name     its name
     * @return the element
     */
    static Element element(Document document, String name) {
        return document.createElementNS(NS, name);
    }

    /**
     * Makes an element of XHTML with text in it.
     *
     * @param document the document it is for
     * @param name     its name
     * @param text     its text
     * @return the element
     */
    static Element element(Document document, String name, String text) {
        Element element = element(document, name);
        element.setTextContent(text);
        return element;
    }

    /**
     * The text of an element with runs of white space as one space.
     *
     * @param element the element
     * @return its text
     */
    static String text(Element element) {
        return element.getTextContent().replaceAll("\\s+", " ").trim();
    }
}
