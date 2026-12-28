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
package org.apache.camel.language.datasonnet;

import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.Text;

import org.xml.sax.InputSource;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.RuntimeExpressionException;
import org.apache.camel.component.dataweave.DataWeaveConversionException;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.skyscreamer.jsonassert.JSONAssert;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Runs the DataWeave snippets in {@code dataweave-corpus/corpus.txt} through the DataWeave to DataSonnet conversion of
 * the datasonnet language and checks the output against what DataWeave produces.
 * <p>
 * Every snippet must either produce the same output as DataWeave, or (when marked {@code @unsupported}) fail at
 * conversion. A conversion that succeeds but produces a different output, or fails when the message is processed, is
 * never acceptable: the route would start and silently misbehave. When DataWeave itself fails on the input
 * ({@code @exp FAIL}), so must the converted script.
 */
class DataWeaveCorpusTest extends CamelTestSupport {

    // DataWeave formats numbers and dates in the default locale; the corpus has the output of an English locale
    private static Locale defaultLocale;

    @BeforeAll
    static void englishLocale() {
        defaultLocale = Locale.getDefault();
        Locale.setDefault(Locale.ENGLISH);
    }

    @AfterAll
    static void restoreLocale() {
        Locale.setDefault(defaultLocale);
    }

    private static final String JSON = "application/json";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Pattern LONG_INTEGER = Pattern.compile("(?<![\\d.])\\d{16,}(?![\\d.])");

    record Entry(String id, String title, Map<String, String> directives, String script) {
        String directive(String name, String defaultValue) {
            return directives.getOrDefault(name, defaultValue);
        }

        @Override
        public String toString() {
            return id + " " + title;
        }
    }

    static Stream<Arguments> corpus() throws IOException {
        String defaultBody = resource("dataweave-corpus/default.json");
        List<Arguments> answer = new ArrayList<>();
        String id = null;
        String title = null;
        Map<String, String> directives = new LinkedHashMap<>();
        StringBuilder script = new StringBuilder();
        for (String line : resource("dataweave-corpus/corpus.txt").split("\n", -1)) {
            if (id == null && line.startsWith("#")) {
                continue;
            }
            if (line.startsWith("=== ")) {
                if (id != null) {
                    answer.add(Arguments.of(new Entry(id, title, directives, script.toString().strip())));
                }
                String header = line.substring(4);
                int space = header.indexOf(' ');
                id = space > 0 ? header.substring(0, space) : header;
                title = space > 0 ? header.substring(space + 1) : "";
                directives = new LinkedHashMap<>();
                directives.put("in", defaultBody);
                script = new StringBuilder();
            } else if (line.startsWith("@") && script.isEmpty()) {
                int space = line.indexOf(' ');
                directives.put(line.substring(1, space > 0 ? space : line.length()),
                        space > 0 ? line.substring(space + 1) : "");
            } else if (id != null) {
                script.append(line).append('\n');
            }
        }
        if (id != null) {
            answer.add(Arguments.of(new Entry(id, title, directives, script.toString().strip())));
        }
        return answer.stream();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("corpus")
    void testCorpus(Entry entry) throws Exception {
        Properties properties = new Properties();
        properties.put("my.prop", "x");
        context.getPropertiesComponent().setOverrideProperties(properties);

        String script = entry.script();
        if (!script.startsWith("%dw")) {
            // a header ends with --- on a line of its own
            boolean header = script.lines().anyMatch("---"::equals);
            script = (header ? "%dw 2.0\n" : "%dw 2.0\noutput application/json\n---\n") + script;
        }
        String expected = entry.directive("exp", "?");
        String unsupported = entry.directives().get("unsupported");
        String dataWeave = script;

        if ("PARSE-ERROR".equals(expected) || unsupported != null) {
            assertThrows(DataWeaveConversionException.class, () -> createExpression(entry, dataWeave),
                    unsupported != null
                            ? "Marked @unsupported (" + unsupported + ") but converted: remove the marker if it now works"
                            : "Invalid DataWeave must fail at conversion");
            return;
        }

        Expression expression = createExpression(entry, dataWeave);
        Exchange exchange = new DefaultExchange(context);
        String body = entry.directive("in", null);
        if (!JSON.equals(entry.directive("inType", JSON))) {
            body = body.replace("\\n", "\n");
        }
        exchange.getMessage().setBody(body);
        readMap(entry.directives().get("headers")).forEach(exchange.getMessage()::setHeader);
        readMap(entry.directives().get("vars")).forEach(exchange::setVariable);

        if ("FAIL".equals(expected)) {
            assertThrows(RuntimeExpressionException.class, () -> expression.evaluate(exchange, String.class),
                    "DataWeave fails, so this must fail too");
            return;
        }
        String actual;
        try {
            actual = expression.evaluate(exchange, String.class);
        } catch (Exception e) {
            fail("Converted without error but fails when evaluated: " + e.getMessage(), e);
            return;
        }
        if (exchange.getException() != null) {
            fail("Converted without error but fails when evaluated: " + exchange.getException().getMessage(),
                    exchange.getException());
        }
        if ("?".equals(expected)) {
            return;
        }
        if (entry.directive("outType", JSON).endsWith("xml")) {
            assertEquals(canonicalXml(expected), canonicalXml(actual), actual);
        } else {
            JSONAssert.assertEquals("{\"v\":" + expected + "}", "{\"v\":" + actual + "}", true);
            assertEquals(longIntegers(expected), longIntegers(actual));
        }
    }

    // JSONAssert compares numbers as double, which does not have all the digits of these
    private static List<String> longIntegers(String json) {
        return LONG_INTEGER.matcher(json).results().map(MatchResult::group).toList();
    }

    // An XML document without its formatting: whether it has an XML declaration, and its elements with their namespace,
    // attributes (in order of name, without the namespace declarations, which can be on another element) and text
    private static String canonicalXml(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        String document = xml.strip();
        StringBuilder sb = new StringBuilder(document.startsWith("<?xml") ? "<?xml?>" : "");
        canonicalXml(factory.newDocumentBuilder().parse(new InputSource(new StringReader(document))).getDocumentElement(),
                sb);
        return sb.toString();
    }

    private static void canonicalXml(Element element, StringBuilder sb) {
        sb.append('<').append(element.getTagName());
        if (element.getNamespaceURI() != null) {
            sb.append(" {").append(element.getNamespaceURI()).append('}');
        }
        Map<String, String> attributes = new TreeMap<>();
        NamedNodeMap map = element.getAttributes();
        for (int i = 0; i < map.getLength(); i++) {
            Node attribute = map.item(i);
            if (!XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(attribute.getNamespaceURI())) {
                attributes.put(attribute.getNodeName(), attribute.getNodeValue());
            }
        }
        attributes.forEach((name, value) -> sb.append(' ').append(name).append("=\"").append(value).append('"'));
        sb.append('>');
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element e) {
                canonicalXml(e, sb);
            } else if (child instanceof Text text && !text.getData().isBlank()) {
                sb.append(text.getData().strip());
            }
        }
        sb.append("</").append(element.getTagName()).append('>');
    }

    private Expression createExpression(Entry entry, String dataWeave) {
        return context.resolveLanguage("datasonnet").createExpression(dataWeave,
                new Object[] {
                        String.class, null, entry.directive("inType", JSON), entry.directive("outType", JSON) });
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readMap(String json) throws IOException {
        return json == null ? Map.of() : MAPPER.readValue(json, Map.class);
    }

    private static String resource(String path) throws IOException {
        try (InputStream is = DataWeaveCorpusTest.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) {
                throw new IOException("Resource not found: " + path);
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
