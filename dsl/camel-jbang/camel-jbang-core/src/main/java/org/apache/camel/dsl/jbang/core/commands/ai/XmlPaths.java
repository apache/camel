/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.camel.dsl.jbang.core.commands.ai;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import org.xml.sax.InputSource;

/**
 * Where an XPath finds nothing in a sample XML document, said in terms of the document (CAMEL-28604). An XPath that
 * finds nothing gives no error, but empty text or no nodes, and the model guessed again. The most common cause is a
 * namespace: {@code /order/id} finds nothing in {@code <order xmlns="urn:acme:order">}, because a name without a prefix
 * in an XPath is in no namespace, and a SOAP body is always in one. The note then gives the XPath that reads it in the
 * evaluation, with {@code local-name()}, and the one for a route, with prefixes and the {@code namespace} option of the
 * xpath. Else it names the child elements and attributes of the element where the path stopped, where else an element
 * of that name is, and a name written another way.
 * <p>
 * Only for a location path that can be read from the text: {@code /order/item[2]/sku}, {@code /o:order/@id},
 * {@code /order/id/text()}, {@code /*[local-name()='order']}, also one that starts with {@code //}, such as
 * {@code //s:item/s:available}, and one in {@code string()} or {@code normalize-space()}. A predicate, {@code //} after
 * the start, an axis, another function or an operator is no such path, and gives no note.
 * <p>
 * A relative path, such as {@code @sku} or {@code s:available}, starts at the document, above the root element, and
 * finds nothing in it; in a split that splits with XPath each part is such a document, with the node as its root
 * element (CAMEL-28886). When the root element has what the path reads, the note says so and gives the path from the
 * root element, also for the relative paths in {@code concat(...)}.
 */
final class XmlPaths {

    private static final int MAX_NAMES = 20;
    private static final int MAX_PLACES = 3;
    private static final int MAX_VISITS = 10_000;

    private static final Pattern NAME = Pattern.compile("(?:([A-Za-z_][\\w.-]*):)?([A-Za-z_][\\w.-]*)(?:\\[(\\d{1,6})])?");
    private static final Pattern LOCAL_NAME
            = Pattern.compile("\\*\\[local-name\\(\\)\\s*=\\s*(['\"])([A-Za-z_][\\w.-]*)\\1](?:\\[(\\d{1,6})])?");
    private static final Pattern ATTRIBUTE = Pattern.compile("@(?:[A-Za-z_][\\w.-]*:)?([A-Za-z_][\\w.-]*)");
    private static final Pattern UNBOUND_PREFIX = Pattern.compile("Prefix must resolve to a namespace: ([\\w.-]+)");
    // a function that gives the text of the nodes of a path: the path finds nothing when the text is empty
    private static final Pattern TEXT_OF = Pattern.compile("(?:string|normalize-space)\\((.+)\\)");
    private static final Pattern CONCAT = Pattern.compile("concat\\s*\\((.+)\\)", Pattern.DOTALL);

    /**
     * An element step: its prefix (null for none), local name, whether in any namespace, position (0 for any), and
     * whether it is written as * (any element), as the root element of a relative path that is read from there.
     */
    private record Step(String prefix, String name, boolean anyNamespace, int position, boolean any) {
        Step(String prefix, String name, boolean anyNamespace, int position) {
            this(prefix, name, anyNamespace, position, false);
        }
    }

    /**
     * The location path: its element steps, the attribute or text() it ends with, whether its first step is any element
     * of the document ({@code //}) instead of the root element, and whether it is relative (no / at the start): it then
     * starts at the document, above the root element.
     */
    private record Path(List<Step> steps, String attribute, boolean text, boolean descendant, boolean relative) {
    }

    /** A relative path that reads from the root element: the path from there, and what that path still misses. */
    private record RelativeFix(String path, String missing) {
    }

    private static final String RELATIVE_NOTE = "a relative path starts at the document, not at the root element ";
    private static final String SPLIT_NOTE = " (the same in a split, where each part is its own document)";

    private XmlPaths() {
    }

    /**
     * What the document has where the XPath finds nothing, or null when it finds something there, or is no path this
     * can follow.
     *
     * @param  expression the XPath
     * @param  xml        the document as text
     * @param  error      the error of the evaluation, or null
     * @param  namespaces the prefixes the evaluation binds (its namespace option), or null for none
     * @return            the note, or null
     */
    static String missing(String expression, String xml, String error, Map<String, String> namespaces) {
        Map<String, String> bound = namespaces != null ? namespaces : Map.of();
        String text = expression != null ? unwrap(expression.strip()) : null;
        Path path = text != null ? path(text) : null;
        if (path == null || xml == null || !xml.strip().startsWith("<")) {
            return null;
        }
        Document doc = parse(xml);
        if (doc == null) {
            return null;
        }
        RelativeFix fix = relativeFix(text, path, doc, error, bound);
        if (fix != null) {
            String whole = expression.strip();
            int at = whole.indexOf(text);
            String fixed = whole.substring(0, at) + fix.path() + whole.substring(at + text.length());
            return RELATIVE_NOTE + doc.getDocumentElement().getLocalName() + ": " + fixed
                   + (fix.missing() == null ? " reads it" : " starts at the root element") + SPLIT_NOTE
                   + (fix.missing() == null ? "" : "; " + fix.missing());
        }
        return path.steps().isEmpty() ? null : missing(path, doc, error, bound);
    }

    /**
     * The relative paths in {@code concat(...)} that start at the document and find nothing, while the root element has
     * them (CAMEL-28886): concat gives the rest, which looks half right ({@code Stock : }). In a split each part is a
     * document of its own, with the node as its root element, so {@code @sku} is empty there, and a path from the root
     * element reads it.
     *
     * @param  expression the XPath
     * @param  xml        the document as text
     * @param  namespaces the prefixes the evaluation binds (its namespace option), or null for none
     * @return            the note, or null
     */
    static String relativeInConcat(String expression, String xml, Map<String, String> namespaces) {
        String text = expression != null ? expression.strip() : "";
        Matcher m = CONCAT.matcher(text);
        if (!m.matches() || xml == null || !xml.strip().startsWith("<")) {
            return null;
        }
        List<String> args = arguments(m.group(1));
        Document doc = args != null ? parse(xml) : null;
        if (doc == null) {
            return null;
        }
        Map<String, String> bound = namespaces != null ? namespaces : Map.of();
        List<String> relative = new ArrayList<>();
        List<String> fixedArgs = new ArrayList<>();
        String missing = null;
        for (String arg : args) {
            String a = arg.strip();
            String inner = unwrap(a);
            Path path = a.startsWith("'") || a.startsWith("\"") ? null : path(inner);
            RelativeFix fix = path != null ? relativeFix(inner, path, doc, null, bound) : null;
            if (fix == null) {
                fixedArgs.add(a);
                continue;
            }
            relative.add(a);
            int at = a.indexOf(inner);
            fixedArgs.add(a.substring(0, at) + fix.path() + a.substring(at + inner.length()));
            if (missing == null) {
                missing = fix.missing();
            }
        }
        if (relative.isEmpty()) {
            return null;
        }
        boolean one = relative.size() == 1;
        return "the relative path" + (one ? " " : "s ") + String.join(", ", relative) + " in concat(...) "
               + (one ? "starts" : "start") + " at the document, not at the root element "
               + doc.getDocumentElement().getLocalName() + ", and " + (one ? "gives" : "give") + " empty text: "
               + "concat(" + String.join(", ", fixedArgs) + ")" + (missing == null
                       ? " reads " + (one ? "it" : "them")
                       : " starts at the root element")
               + SPLIT_NOTE + (missing == null ? "" : "; " + missing);
    }

    /**
     * For a relative path that finds nothing from the document, but whose first step (or attribute) the root element
     * has: the path from the root element, and what that path still misses (such as a namespace). Null otherwise.
     */
    private static RelativeFix relativeFix(
            String text, Path path, Document doc, String error, Map<String, String> bound) {
        Element root = doc.getDocumentElement();
        if (!path.relative() || root == null) {
            return null;
        }
        if (path.steps().isEmpty()) {
            if (path.attribute() == null || !hasAttribute(root, path.attribute())) {
                return null;
            }
        } else {
            String first = path.steps().get(0).name();
            if (first.equals(root.getLocalName())
                    || children(root).stream().noneMatch(c -> first.equals(c.getLocalName()))) {
                // it starts with the root element, so it reads from the document; or the root element does not have it
                return null;
            }
        }
        List<Step> steps = new ArrayList<>();
        steps.add(new Step(null, root.getLocalName(), true, 0, true));
        steps.addAll(path.steps());
        Path fromRoot = new Path(steps, path.attribute(), path.text(), false, false);
        String rest = text.startsWith("./") ? text.substring(2) : text;
        return new RelativeFix("/*/" + rest, missing(fromRoot, doc, error, bound));
    }

    /** The arguments of a function, split on the commas outside quotes and brackets, else null. */
    private static List<String> arguments(String text) {
        List<String> answer = new ArrayList<>();
        int depth = 0;
        char quote = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
            } else if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '(' || c == '[') {
                depth++;
            } else if (c == ')' || c == ']') {
                if (--depth < 0) {
                    // concat(...) = concat(...) is no one call
                    return null;
                }
            } else if (c == ',' && depth == 0) {
                answer.add(text.substring(start, i));
                start = i + 1;
            }
        }
        if (quote != 0 || depth != 0) {
            return null;
        }
        answer.add(text.substring(start));
        return answer;
    }

    private static String missing(Path path, Document doc, String error, Map<String, String> bound) {
        Matcher unbound = UNBOUND_PREFIX.matcher(error != null ? error : "");
        List<Element> found = new ArrayList<>();
        Node at = doc;
        boolean outsideNamespace = false;
        for (Step step : path.steps()) {
            Element element;
            if (found.isEmpty() && path.descendant()) {
                // //item: the first element item anywhere in the document; //item[2]: the first that is the second
                // item of its parent
                List<Element> named = new ArrayList<>();
                descendants(doc.getDocumentElement(), step, named, new int[] { 0 });
                if (named.isEmpty()) {
                    return step.position() > 0 && anywhere(doc, step.name())
                            ? "no element has " + step.position() + " child elements " + step.name() + ", so //"
                              + step.name() + "[" + step.position() + "] finds nothing"
                            : noElementAnywhere(doc, step.name());
                }
                element = named.get(0);
            } else {
                List<Element> named = new ArrayList<>();
                for (Element child : children(at)) {
                    if (step.name().equals(child.getLocalName())) {
                        named.add(child);
                    }
                }
                if (named.isEmpty()) {
                    return noElement(doc, found, step.name(), at);
                }
                if (step.position() > named.size()) {
                    return "there " + (named.size() == 1 ? "is 1 element " : "are " + named.size() + " elements ")
                           + step.name() + " in " + (found.isEmpty() ? "the document" : render(found))
                           + ", so it has no " + step.name() + "[" + step.position() + "]";
                }
                element = named.get(Math.max(step.position(), 1) - 1);
            }
            if (!step.anyNamespace() && step.prefix() == null && element.getNamespaceURI() != null) {
                outsideNamespace = true;
            }
            String uri = step.prefix() != null ? bound.get(step.prefix()) : null;
            if (uri != null && !uri.equals(element.getNamespaceURI())) {
                List<Element> to = new ArrayList<>(found);
                to.add(element);
                return "the prefix " + step.prefix() + " is bound to " + uri + ", but the element " + render(to)
                       + (element.getNamespaceURI() != null
                               ? " is in the namespace " + element.getNamespaceURI()
                               : " is in no namespace, so its step has no prefix: " + step.name());
            }
            found.add(element);
            at = element;
        }
        Element last = found.isEmpty() ? null : found.get(found.size() - 1);
        if (last != null && path.attribute() != null && !hasAttribute(last, path.attribute())) {
            return noAttribute(last, found, path.attribute());
        }
        if (outsideNamespace || unbound.find() && !bound.containsKey(unbound.group(1))) {
            return namespaceNote(path, found, outsideNamespace, bound);
        }
        if (last != null && path.text() && ownText(last).isBlank() && !children(last).isEmpty()) {
            return "the element " + render(found) + " has no text of its own; its child elements are "
                   + childNames(last);
        }
        return null;
    }

    /** The steps of a location path, else null. */
    private static Path path(String text) {
        boolean descendant = text.startsWith("//");
        boolean relative = !text.startsWith("/");
        String rest = descendant ? text.substring(2)
                : text.startsWith("/") ? text.substring(1) : text.startsWith("./") ? text.substring(2) : text;
        if (rest.contains("//") || rest.contains("::") || rest.contains("|") || rest.contains(" ")) {
            return null;
        }
        List<String> parts = split(rest);
        if (parts == null || parts.isEmpty()) {
            return null;
        }
        List<Step> steps = new ArrayList<>();
        String attribute = null;
        boolean textNode = false;
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);
            boolean lastPart = i == parts.size() - 1;
            Matcher m;
            if (lastPart && "text()".equals(part)) {
                textNode = true;
            } else if (lastPart && (m = ATTRIBUTE.matcher(part)).matches()) {
                attribute = m.group(1);
            } else if ((m = LOCAL_NAME.matcher(part)).matches()) {
                steps.add(new Step(null, m.group(2), true, m.group(3) != null ? Integer.parseInt(m.group(3)) : 0));
            } else if ((m = NAME.matcher(part)).matches()) {
                steps.add(new Step(m.group(1), m.group(2), false, m.group(3) != null ? Integer.parseInt(m.group(3)) : 0));
            } else {
                return null;
            }
        }
        // a relative path of only an attribute, such as @sku, reads the attribute of the document, which has none
        return steps.isEmpty() && !(relative && attribute != null)
                ? null : new Path(steps, attribute, textNode, descendant, relative);
    }

    /** The path in string() or normalize-space(), which give empty text when it finds nothing, else the XPath. */
    private static String unwrap(String expression) {
        Matcher m = TEXT_OF.matcher(expression);
        return m.matches() ? m.group(1).strip() : expression;
    }

    /** The steps of a path, split on / outside brackets, else null. */
    private static List<String> split(String text) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
            } else if (c == '/' && depth == 0) {
                if (i == start) {
                    return null;
                }
                parts.add(text.substring(start, i));
                start = i + 1;
            }
        }
        if (start >= text.length() || depth != 0) {
            return null;
        }
        parts.add(text.substring(start));
        return parts;
    }

    /** The document, parsed without its DTD or external entities, else null. */
    static Document parse(String xml) {
        try {
            DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
            dbf.setNamespaceAware(true);
            dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            dbf.setXIncludeAware(false);
            dbf.setExpandEntityReferences(false);
            DocumentBuilder builder = dbf.newDocumentBuilder();
            builder.setErrorHandler(null);
            return builder.parse(new InputSource(new StringReader(xml.strip())));
        } catch (Exception e) {
            // no XML: no note
            return null;
        }
    }

    /** The text of the element itself, without that of its child elements. */
    private static String ownText(Element element) {
        StringBuilder sb = new StringBuilder();
        NodeList list = element.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            Node n = list.item(i);
            if (n.getNodeType() == Node.TEXT_NODE || n.getNodeType() == Node.CDATA_SECTION_NODE) {
                sb.append(n.getNodeValue());
            }
        }
        return sb.toString();
    }

    private static List<Element> children(Node node) {
        List<Element> answer = new ArrayList<>();
        NodeList list = node.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i) instanceof Element e) {
                answer.add(e);
            }
        }
        return answer;
    }

    /** What to say when an element has no child element of the name. */
    private static String noElement(Document doc, List<Element> found, String name, Node at) {
        StringBuilder sb = new StringBuilder();
        if (found.isEmpty()) {
            Element root = doc.getDocumentElement();
            sb.append("the document has no element ").append(name).append(" at the top: its root element is ")
                    .append(root.getLocalName());
        } else {
            Element parent = (Element) at;
            List<Element> children = children(parent);
            sb.append("the element ").append(render(found)).append(" has no child element ").append(name).append("; ")
                    .append(children.isEmpty() ? "it has no child elements" : "its child elements are " + childNames(parent));
            String attributes = attributeNames(parent);
            if (!attributes.isEmpty()) {
                sb.append(", and its attributes are ").append(attributes);
            }
            if (hasAttribute(parent, name)) {
                sb.append("; ").append(name).append(" is an attribute: ").append(render(found)).append("/@").append(name);
            }
        }
        Set<String> places = new LinkedHashSet<>();
        search(doc.getDocumentElement(), name, places, new int[] { 0 });
        if (!places.isEmpty()) {
            sb.append("; an element ").append(name).append(places.size() == 1 ? " is at " : " is at each of ")
                    .append(String.join(", ", places));
            return sb.toString();
        }
        Set<String> names = new LinkedHashSet<>();
        allNames(doc.getDocumentElement(), names, new int[] { 0 });
        String close = DocumentPaths.closeName(names, name);
        if (close != null) {
            sb.append("; did you mean ").append(close).append('?');
        }
        return sb.append("; no element ").append(name).append(" is anywhere in the document").toString();
    }

    /** What to say when no element of the document has the name of the first step of a path that starts with //. */
    private static String noElementAnywhere(Document doc, String name) {
        Set<String> names = new LinkedHashSet<>();
        allNames(doc.getDocumentElement(), names, new int[] { 0 });
        String close = DocumentPaths.closeName(names, name);
        return "no element " + name + " is anywhere in the document" + (close != null ? "; did you mean " + close + "?" : "");
    }

    /** Whether the document has an element of the name. */
    private static boolean anywhere(Document doc, String name) {
        Set<String> places = new LinkedHashSet<>();
        search(doc.getDocumentElement(), name, places, new int[] { 0 });
        return !places.isEmpty();
    }

    /**
     * Collects the elements of the document that the first step of a path that starts with // finds, in document order:
     * those of its name, at its position among the elements of that name of their parent when it has one.
     */
    private static void descendants(Element element, Step step, List<Element> answer, int[] visits) {
        if (!answer.isEmpty() || ++visits[0] > MAX_VISITS) {
            return;
        }
        if (step.name().equals(element.getLocalName())
                && (step.position() == 0 || positionAmongSiblings(element) == step.position())) {
            answer.add(element);
            return;
        }
        for (Element child : children(element)) {
            descendants(child, step, answer, visits);
        }
    }

    /** The position of the element among the elements of its name of its parent, from 1. */
    private static int positionAmongSiblings(Element element) {
        int position = 1;
        for (Node n = element.getPreviousSibling(); n != null; n = n.getPreviousSibling()) {
            if (n instanceof Element e && element.getLocalName().equals(e.getLocalName())) {
                position++;
            }
        }
        return position;
    }

    private static String noAttribute(Element element, List<Element> found, String name) {
        String attributes = attributeNames(element);
        StringBuilder sb = new StringBuilder("the element ").append(render(found)).append(" has no attribute ")
                .append(name).append("; ")
                .append(attributes.isEmpty() ? "it has no attributes" : "its attributes are " + attributes);
        for (Element child : children(element)) {
            if (name.equals(child.getLocalName())) {
                List<Element> to = new ArrayList<>(found);
                to.add(child);
                return sb.append("; ").append(name).append(" is a child element: ").append(render(to)).toString();
            }
        }
        return sb.toString();
    }

    /**
     * The path is in the document, but its elements are in a namespace that its names without a prefix do not match, or
     * the evaluation binds no prefix: the XPath that reads it in the evaluation, and the one of a route. A prefix the
     * evaluation binds to the namespace is used, else that of the document, else one made up.
     */
    private static String namespaceNote(
            Path path, List<Element> found, boolean outsideNamespace, Map<String, String> bound) {
        Map<String, String> bindings = new LinkedHashMap<>();
        StringBuilder route = new StringBuilder();
        // the steps without a prefix whose element is in a namespace, when other steps have one
        List<String> unprefixed = new ArrayList<>();
        boolean prefixed = path.steps().stream().anyMatch(s -> s.prefix() != null);
        for (int i = 0; i < found.size(); i++) {
            Element e = found.get(i);
            Step step = path.steps().get(i);
            route.append(start(found, i));
            if (step.any()) {
                route.append('*');
                continue;
            }
            String uri = e.getNamespaceURI();
            if (uri != null && !step.anyNamespace()) {
                if (step.prefix() == null && prefixed && !unprefixed.contains(step.name())) {
                    unprefixed.add(step.name());
                }
                String prefix = step.prefix() != null ? step.prefix() : prefixFor(e, uri, bindings, bound);
                bindings.putIfAbsent(prefix, uri);
                route.append(prefix).append(':');
            } else if (step.anyNamespace()) {
                route.append("*[local-name()='").append(step.name()).append("']");
                appendPosition(route, step);
                continue;
            }
            route.append(step.name());
            appendPosition(route, step);
        }
        String end = path.attribute() != null ? "/@" + path.attribute() : path.text() ? "/text()" : "";
        StringBuilder here = new StringBuilder();
        for (int i = 0; i < found.size(); i++) {
            here.append(start(found, i)).append(path.steps().get(i).any() ? "*" : step(found.get(i)));
            appendPosition(here, path.steps().get(i));
        }
        String namespaces = bindings.entrySet().stream().map(b -> b.getKey() + "=" + b.getValue())
                .reduce((a, b) -> a + ", " + b).orElse("");
        String yaml = bindings.entrySet().stream().map(b -> "{key: " + b.getKey() + ", value: " + b.getValue() + "}")
                .reduce((a, b) -> a + ", " + b).orElse("");
        String json = bindings.entrySet().stream().map(b -> "\"" + b.getKey() + "\": \"" + b.getValue() + "\"")
                .reduce((a, b) -> a + ", " + b).orElse("");
        String why = outsideNamespace && !unprefixed.isEmpty()
                // //s:item/available: the prefix is on the first step only (local-model benchmark, q4s, Dec 2026)
                ? "the step" + (unprefixed.size() == 1 ? " " : "s ") + String.join(", ", unprefixed)
                  + (unprefixed.size() == 1 ? " has" : " have") + " no prefix, but "
                  + (unprefixed.size() == 1 ? "its element is" : "their elements are") + " in a namespace ("
                  + namespaces + ") as well, and a name without a prefix in an XPath is in no namespace, so it finds"
                  + " nothing: every step of the path needs a prefix"
                : outsideNamespace
                        ? "the elements of this path are in a namespace (" + namespaces + "), and a name without a"
                          + " prefix in an XPath is in no namespace, so it finds nothing"
                : "its prefixes are not bound; the elements of this path are in "
                  + (bindings.size() == 1 ? "the namespace " : "the namespaces ") + namespaces;
        return why + "; " + route + end + " with options {\"namespace\": {" + json + "}} reads it, as a route does"
               + " with the namespace option of the xpath: namespace: [" + yaml + "]; or " + here + end
               + ", which needs no namespaces";
    }

    private static void appendPosition(StringBuilder sb, Step step) {
        if (step.position() > 0) {
            sb.append('[').append(step.position()).append(']');
        }
    }

    /**
     * The prefix the evaluation binds to the namespace, else that of the element when it has one, else one made up for
     * its namespace (ns, ns2, ...).
     */
    private static String prefixFor(Element e, String uri, Map<String, String> bindings, Map<String, String> bound) {
        for (Map.Entry<String, String> b : bindings.entrySet()) {
            if (b.getValue().equals(uri)) {
                return b.getKey();
            }
        }
        for (Map.Entry<String, String> b : bound.entrySet()) {
            if (b.getValue().equals(uri) && !bindings.containsKey(b.getKey())) {
                return b.getKey();
            }
        }
        if (e.getPrefix() != null && !bindings.containsKey(e.getPrefix())) {
            return e.getPrefix();
        }
        String prefix = "ns";
        for (int n = 2; bindings.containsKey(prefix); n++) {
            prefix = "ns" + n;
        }
        return prefix;
    }

    /** Collects where the document has an element of the name, as XPaths that read it in the evaluation. */
    private static void search(Element element, String name, Set<String> places, int[] visits) {
        if (places.size() >= MAX_PLACES || ++visits[0] > MAX_VISITS) {
            return;
        }
        if (name.equals(element.getLocalName())) {
            places.add(render(ancestors(element)));
        }
        for (Element child : children(element)) {
            search(child, name, places, visits);
        }
    }

    private static void allNames(Element element, Set<String> names, int[] visits) {
        if (++visits[0] > MAX_VISITS) {
            return;
        }
        names.add(element.getLocalName());
        for (Element child : children(element)) {
            allNames(child, names, visits);
        }
    }

    private static List<Element> ancestors(Element element) {
        List<Element> answer = new ArrayList<>();
        for (Node n = element; n instanceof Element e; n = n.getParentNode()) {
            answer.add(0, e);
        }
        return answer;
    }

    /** The XPath of the elements, as the evaluation reads it: with local-name() for an element in a namespace. */
    private static String render(List<Element> elements) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < elements.size(); i++) {
            sb.append(start(elements, i)).append(step(elements.get(i)));
        }
        return sb.toString();
    }

    /**
     * The / before the element at the index of the elements of a path, or // before the first when it is not the root
     * element: a path that starts with // found it.
     */
    private static String start(List<Element> elements, int index) {
        return index == 0 && !(elements.get(0).getParentNode() instanceof Document) ? "//" : "/";
    }

    private static String step(Element e) {
        return e.getNamespaceURI() == null ? e.getLocalName() : "*[local-name()='" + e.getLocalName() + "']";
    }

    private static String childNames(Element element) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Element child : children(element)) {
            counts.merge(child.getLocalName(), 1, Integer::sum);
        }
        String names = counts.entrySet().stream().limit(MAX_NAMES)
                .map(c -> c.getValue() > 1 ? c.getKey() + " (" + c.getValue() + ")" : c.getKey())
                .reduce((a, b) -> a + ", " + b).orElse("");
        return counts.size() > MAX_NAMES ? names + " and " + (counts.size() - MAX_NAMES) + " more" : names;
    }

    private static String attributeNames(Element element) {
        List<String> names = new ArrayList<>();
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr a = (Attr) attributes.item(i);
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(a.getNamespaceURI())) {
                names.add("@" + (a.getLocalName() != null ? a.getLocalName() : a.getName()));
            }
        }
        return String.join(", ", names);
    }

    private static boolean hasAttribute(Element element, String name) {
        NamedNodeMap attributes = element.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr a = (Attr) attributes.item(i);
            String local = a.getLocalName() != null ? a.getLocalName() : a.getName();
            if (name.equals(local) && !XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(a.getNamespaceURI())) {
                return true;
            }
        }
        return false;
    }
}
