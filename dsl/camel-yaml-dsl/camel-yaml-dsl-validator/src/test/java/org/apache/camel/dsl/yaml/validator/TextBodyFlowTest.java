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
package org.apache.camel.dsl.yaml.validator;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.DataFormatModel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-24844: a Groovy or simple field read on a body that is still text - the file as loaded, the output of a
 * marshal, or what a direct: route returns - is reported with the unmarshal step that parses it.
 */
public class TextBodyFlowTest {

    private static YamlValidator validator;

    @BeforeAll
    public static void setup() throws Exception {
        validator = new YamlValidator();
        validator.init();
    }

    @Test
    public void testTheRoutesOfAFileThatPassesTheSchema() throws Exception {
        // CAMEL-26295: what an editor checks while typing, the routes, and only once the YAML passes the schema
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: file:outbox
                """;
        assertThat(validator.validateRoutes(yaml)).singleElement()
                .satisfies(e -> assertThat(e.getMessage()).contains("to: file needs the body as text"));
        // not the schema: a misspelled key, YAML that does not parse, or no YAML at all
        assertThat(validator.validateRoutes(yaml.replace("steps:", "stepz:"))).isEmpty();
        assertThat(validator.validateRoutes(yaml + "  - : [")).isEmpty();
        assertThat(validator.validateRoutes("")).isEmpty();
        assertThat(validator.validate(yaml.replace("steps:", "stepz:"))).isNotEmpty();
    }

    @Test
    public void testMarshalInsteadOfUnmarshal() {
        // what the benchmark wrote: the file is loaded, then marshalled, then read with Groovy
        String yaml = """
                - route:
                    id: lookup
                    from:
                      uri: direct
                      parameters:
                        name: lookup
                      steps:
                        - setBody:
                            expression:
                              constant:
                                expression: resource:file:stock.json
                        - marshal:
                            json:
                              library: Jackson
                        - setHeader:
                            name: sku
                            expression:
                              simple: ${header.sku}
                        - setBody:
                            expression:
                              groovy: body.find { it.sku == headers.sku }
                """;
        List<String> lines = lines(yaml);
        assertThat(lines).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 20: ");
            assertThat(m).contains("groovy reads fields of the body (body.find { ... })");
            assertThat(m).contains("marshal: json writes data as text");
            assertThat(m).contains("unmarshal: json is the step, not marshal");
        });
    }

    @Test
    public void testTheCalledRouteReturnsText() {
        String yaml = """
                - route:
                    id: lookup
                    from:
                      uri: direct:lookup
                      steps:
                        - setBody:
                            expression:
                              constant:
                                expression: resource:file:stock.json
                - route:
                    id: getStock
                    from:
                      uri: direct:getStock
                      steps:
                        - to:
                            uri: direct:lookup
                        - setHeader:
                            name: item
                            expression:
                              groovy: body.find { it.sku == headers.sku }
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 18: ");
            assertThat(m).contains("route getStock: groovy reads fields of the body");
            assertThat(m).contains("to: direct:lookup returns it as text");
            assertThat(m).contains("add unmarshal: json before this step");
        });
    }

    @Test
    public void testSimpleKeyOnACsvFile() {
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      parameters:
                        include: ".*\\\\.csv"
                      steps:
                        - choice:
                            when:
                              - simple: "${body[status]} == 'NEW'"
                                steps:
                                  - to: mock:new
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("simple reads a field of the body (${body[status]})");
            assertThat(m).contains("the body here is the file as it was read (a GenericFile), not parsed data");
            assertThat(m).contains("add unmarshal: csv");
        });
    }

    @Test
    public void testTheFormatFromTheFileExtension() {
        // the extension maps to a content type as MimeTypeHelper knows it: .tsv is tab-separated values, read with csv
        assertThat(TextBodyFlow.formatOf("resource:file:orders.tsv")).isEqualTo("csv");
        assertThat(TextBodyFlow.formatOf("orders.yml")).isEqualTo("yaml");
        assertThat(TextBodyFlow.formatOf("catalog.xml")).isEqualTo("jacksonXml");
        assertThat(TextBodyFlow.formatOf("events.ics")).isEqualTo("ical");
        assertThat(TextBodyFlow.formatOf("notes.txt")).isNull();
        assertThat(TextBodyFlow.formatOf("{\"sku\": \"A1\"}")).isEqualTo("json");
    }

    @Test
    public void testAnUnclosedKeyIsStillReported() {
        assertThat(TextBodyFlow.groovyRead("body['sku", java.util.Set.of())).isEqualTo("body['");
        assertThat(TextBodyFlow.groovyRead("body['sku']", java.util.Set.of())).isEqualTo("body['sku']");
        assertThat(TextBodyFlow.simpleRead("${body[sku", java.util.Set.of())).isEqualTo("${body[s");
    }

    @Test
    public void testUnknownFormatNamesTheChoices() {
        String yaml = """
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - setBody:
                            constant: "sku=A1"
                        - setBody:
                            groovy: "body.sku"
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m).contains("the data format of the payload (json, jacksonXml, csv, ...)"));
    }

    @Test
    public void testUnmarshalFirstIsFine() {
        String yaml = """
                - route:
                    from:
                      uri: direct:lookup
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                        - setBody:
                            groovy: body.find { it.sku == headers.sku }
                        - setHeader:
                            name: found
                            simple: ${body[sku]}
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testTextOperationsAreFine() {
        // jsonpath reads JSON text; length, toUpperCase, a regex find and an index all work on text
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - setHeader:
                            name: sku
                            jsonpath: $.sku
                        - setHeader:
                            name: size
                            groovy: body.length() + body.toUpperCase().size() + body.find(/A\\d/).size()
                        - setHeader:
                            name: first
                            simple: ${body[0]} ${body.length()}
                        - log: ${body}
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testTheFileItselfIsReadable() {
        // the file consumer's body is a GenericFile: its own properties are not fields of the content
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - setBody:
                            simple: ${body.file}
                - route:
                    from:
                      uri: file:outbox
                      steps:
                        - log: ${body.fileName} has ${body.fileLength} bytes
                        - setHeader:
                            name: name
                            groovy: body.fileNameOnly
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testUnknownBodySaysNothing() {
        // a consumer of its own, a bean, an unknown route, or a choice that may set the body: nothing is certain
        String yaml = """
                - route:
                    from:
                      uri: platform-http:/orders
                      steps:
                        - setBody:
                            groovy: body.find { it.sku == 'A1' }
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - bean:
                            ref: parser
                        - setBody:
                            groovy: body.items
                - route:
                    from:
                      uri: direct:b
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - to: direct:elsewhere
                        - setBody:
                            groovy: body.items
                - route:
                    from:
                      uri: direct:c
                      steps:
                        - setBody:
                            simple: ${header.payload}
                        - setBody:
                            groovy: body.items
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    /**
     * The q4h night of the local-model benchmark (qwen4, Dec 2026), route-batch-file step 2: write each line of the CSV
     * file that cannot be read to rejects/, as it is in the file. The onException wrote the parsed row (a Map), as
     * ${body} or as a variable set after the unmarshal, and the file endpoint cannot write it.
     */
    @Test
    public void testOnExceptionWritesTheParsedDataOfTheSplit() throws Exception {
        String route = """
                - route:
                    id: settlement
                    from:
                      uri: file:inbox
                      steps:
                        - split:
                            tokenize:
                              token: "\\n"
                            streaming: true
                            steps:
                              - unmarshal:
                                  csv:
                                    useMaps: true
                              - setVariable:
                                  name: line
                                  simple: ${body}
                              - setVariable:
                                  name: amount
                                  simple:
                                    expression: ${body[0][amount]}
                                    resultType: java.math.BigDecimal
                """;
        String body = """
                - onException:
                    exception:
                      - java.lang.NumberFormatException
                    continued:
                      constant: "true"
                    steps:
                      - setBody:
                          simple: ${body}
                      - to:
                          uri: file:rejects
                          parameters:
                            fileExist: Append
                """ + route;
        assertThat(validator.validateRoutes(body)).singleElement().satisfies(e -> {
            assertThat(e.getInstanceLocation().toString()).contains("onException");
            assertThat(e.getMessage())
                    .contains("to: file needs the body as text, bytes, a stream or a file, but the body here is parsed data")
                    .contains("the steps of an onException get the message as it is where the error happened"
                              + " (unmarshal: csv turns the text into a List of its rows, also of one line)")
                    .endsWith(TextBodyFlow.ORIGINAL_BODY);
        });

        // the variable was set after the unmarshal: it holds the parsed data too
        String variable = body.replace("simple: ${body}\n      - to:",
                "simple: ${variable.line}\n      - to:");
        assertThat(variable).contains("${variable.line}");
        assertThat(validator.validateRoutes(variable)).singleElement()
                .satisfies(e -> assertThat(e.getMessage()).contains("to: file needs the body as text"));

        // with useOriginalBody the steps get the line; a template or a marshal writes text; a resultType converts it
        assertThat(validator.validateRoutes(body.replace("    continued:", "    useOriginalBody: true\n    continued:")))
                .isEmpty();
        assertThat(validator.validateRoutes(body.replace("simple: ${body}\n", "simple: \"${body[0][paymentId]},rejected\"\n")))
                .isEmpty();
        assertThat(validator.validateRoutes(body.replace("- setBody:\n          simple: ${body}\n",
                "- marshal:\n          csv: {}\n"))).isEmpty();
        // a resultType of String makes Java's text of the Map, which the file can write, but it is not the line
        assertThat(validator.validateRoutes(body.replace("simple: ${body}\n      - to:",
                "simple:\n            expression: ${body}\n            resultType: java.lang.String\n      - to:")))
                .singleElement().satisfies(e -> assertThat(e.getMessage())
                        .startsWith("setBody with simple ${body} and resultType java.lang.String makes Java's text of"
                                    + " parsed data (a Map or a List), such as {orderId=ORD-1, status=paid}, not csv text")
                        .contains("marshal: csv writes the data as csv text")
                        .endsWith(TextBodyFlow.ORIGINAL_BODY));
        // a file without parsed data: nothing to say about the onException
        assertThat(validator.validateRoutes(body.replace("""
                              - unmarshal:
                                  csv:
                                    useMaps: true
                """, ""))).isEmpty();
    }

    /**
     * The q4h night of the local-model benchmark (qwen4, Dec 2026), route-batch-file step 1: each line of a CSV file,
     * split by lines, is unmarshalled with csv. The unmarshal makes a List of rows also of one line, and
     * skipHeaderRecord skips the one row of each line.
     */
    @Test
    public void testCsvLinesOfASplit() throws Exception {
        String yaml = """
                - route:
                    id: settlement
                    from:
                      uri: file:inbox
                      steps:
                        - split:
                            tokenize:
                              token: "\\n"
                            streaming: true
                            steps:
                              - unmarshal:
                                  csv:
                                    header: "paymentId,orderId,customer,amount,currency"
                                    skipHeaderRecord: true
                                    useMaps: true
                              - setBody:
                                  simple: ${body[0]}
                              - log:
                                  message: "Payment ${body[paymentId]}"
                """;
        assertThat(validator.validateRoutes(yaml)).singleElement().satisfies(e -> {
            assertThat(e.getInstanceLocation().toString()).endsWith("/split/steps/0/unmarshal");
            assertThat(e.getMessage()).startsWith("unmarshal: csv with skipHeaderRecord: true skips the first record of"
                                                  + " each unmarshal, and in this split each unmarshal gets one line")
                    .endsWith("with skipFirst: true on the tokenize of the split, and leave out skipHeaderRecord");
        });
        String noSkip = yaml.replaceAll("\\n\\s*skipHeaderRecord: true", "");
        assertThat(noSkip).doesNotContain("skipHeaderRecord");
        assertThat(validator.validateRoutes(noSkip)).isEmpty();

        // the List of one row: a field of it, or a conversion to a Map
        assertThat(validator.validateRoutes(noSkip.replace("""
                              - setBody:
                                  simple: ${body[0]}
                """, ""))).singleElement().satisfies(e -> assertThat(e.getMessage())
                .startsWith("route settlement: the log message reads a field of the body (${body[paymentId]}), but the"
                            + " body here is a List of rows, not one row")
                .contains("${body[0][paymentId]} reads the first row"));
        assertThat(validator.validateRoutes(noSkip.replace("""
                              - setBody:
                                  simple: ${body[0]}
                """, """
                              - convertBodyTo:
                                  type: java.util.Map
                """))).singleElement().satisfies(e -> assertThat(e.getMessage())
                .contains("convertBodyTo a Map, but the body here is a List")
                .endsWith("setBody with simple ${body[0]} makes its first element the body"));

        // the whole file unmarshalled at once, then split: skipHeaderRecord skips the header once
        assertThat(validator.validateRoutes("""
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            csv:
                              skipHeaderRecord: true
                              useMaps: true
                        - split:
                            simple: ${body}
                            steps:
                              - log:
                                  message: "Payment ${body[paymentId]}"
                """)).isEmpty();
    }

    /**
     * The q4h night of the local-model benchmark (qwen4, Dec 2026), route-batch-file step 3: the lines are counted in a
     * variable in the steps of the split and logged after it, where the variable is as it was before the split.
     */
    @Test
    public void testAVariableOfTheSplitPartsReadAfterTheSplit() throws Exception {
        String yaml = """
                - route:
                    id: settlement
                    from:
                      uri: file:inbox
                      steps:
                        - setVariable:
                            name: lineCount
                            constant: "0"
                        - split:
                            tokenize:
                              token: "\\n"
                            streaming: true
                            steps:
                              - setVariable:
                                  name: lineCount
                                  simple: ${exchangeProperty.CamelSplitIndex}
                              - log:
                                  message: "Line ${variable.lineCount}"
                        - log:
                            message: "Settlement ${file:name} done: ${variable.lineCount} lines"
                """;
        assertThat(validator.validateRoutes(yaml)).singleElement().satisfies(e -> {
            assertThat(e.getInstanceLocation().toString()).endsWith("/route/from/steps/2/log");
            assertThat(e.getMessage()).startsWith("route settlement: ${variable.lineCount} is read after the split, but"
                                                  + " the variable lineCount is set in the steps of the split")
                    .contains("${exchangeProperty.CamelSplitComplete}", "aggregationStrategy");
        });
        // with an aggregationStrategy the split hands its result on; a variable set again after the split; and the
        // log in the split on the last part, as the split page shows
        assertThat(validator.validateRoutes(yaml.replace("    streaming: true\n",
                "    streaming: true\n                    aggregationStrategy: \"#myStrategy\"\n"))).isEmpty();
        assertThat(validator.validateRoutes(yaml.replace("""
                        - log:
                            message: "Settlement ${file:name} done: ${variable.lineCount} lines"
                """, """
                        - setVariable:
                            name: lineCount
                            simple: ${header.total}
                        - log:
                            message: "Settlement ${file:name} done: ${variable.lineCount} lines"
                """))).isEmpty();
        assertThat(validator.validateRoutes(yaml.replace("""
                        - log:
                            message: "Settlement ${file:name} done: ${variable.lineCount} lines"
                """, ""))).isEmpty();
    }

    /**
     * The q4i night (qwen4, Dec 2026), route-batch-file step 3, after the check above: the lines counted in an exchange
     * property in the steps of the split ("done: 1 lines"), and CamelSplitSize read after the split, also as a header
     * ("done: lines").
     */
    @Test
    public void testCountingInTheSplitPartsAndTheSplitPropertiesAfterTheSplit() throws Exception {
        String counter = """
                - route:
                    id: settlement
                    from:
                      uri: file:inbox
                      steps:
                        - setProperty:
                            name: lines
                            constant: "0"
                        - split:
                            tokenize:
                              token: "\\n"
                            streaming: true
                            steps:
                              - setProperty:
                                  name: lines
                                  simple: ${exchangeProperty.lines}++
                              - filter:
                                  simple: ${exchangeProperty.CamelSplitComplete}
                                  steps:
                                    - log:
                                        message: "Settlement ${file:name} done: ${exchangeProperty.lines} lines"
                """;
        assertThat(validator.validateRoutes(counter)).singleElement().satisfies(e -> {
            assertThat(e.getInstanceLocation().toString()).endsWith("/steps/1/split/steps/0/setProperty");
            assertThat(e.getMessage()).startsWith("route settlement: the exchange property lines is set from its own value"
                                                  + " in the steps of the split")
                    .contains("every part starts from the value lines had before the split",
                            "${exchangeProperty.CamelSplitIndex}", "${exchangeProperty.CamelSplitSize}");
        });
        // the same in a variable, read after the split: one report, of the count
        String variable = counter.replace("setProperty", "setVariable").replace("exchangeProperty.lines", "variable.lines")
                .replace("""
                                      - filter:
                                          simple: ${exchangeProperty.CamelSplitComplete}
                                          steps:
                                            - log:
                                                message: "Settlement ${file:name} done: ${variable.lines} lines"
                        """, "") + """
                                - log:
                                    message: "done: ${variable.lines} lines"
                        """;
        assertThat(validator.validateRoutes(variable)).singleElement()
                .satisfies(e -> assertThat(e.getMessage()).contains("the variable lines is set from its own value"));
        // a copy of the value to itself is no count
        assertThat(validator.validateRoutes(counter.replace("simple: ${exchangeProperty.lines}++",
                "simple: ${exchangeProperty.lines}"))).isEmpty();
        // a count of the part itself: it is set in the part first, or counts in a loop of the part
        assertThat(validator.validateRoutes(counter.replace("""
                              - setProperty:
                                  name: lines
                                  simple: ${exchangeProperty.lines}++
                """, """
                              - setProperty:
                                  name: lines
                                  constant: "0"
                              - setProperty:
                                  name: lines
                                  simple: ${exchangeProperty.lines}++
                """))).isEmpty();
        assertThat(validator.validateRoutes(counter.replace("""
                              - setProperty:
                                  name: lines
                                  simple: ${exchangeProperty.lines}++
                """, """
                              - loop:
                                  constant: "3"
                                  steps:
                                    - setProperty:
                                        name: lines
                                        simple: ${exchangeProperty.lines}++
                """))).isEmpty();

        String size = """
                - route:
                    id: settlement
                    from:
                      uri: file:inbox
                      steps:
                        - split:
                            tokenize:
                              token: "\\n"
                            streaming: true
                            steps:
                              - log:
                                  message: "Line ${exchangeProperty.CamelSplitIndex}"
                        - log:
                            message: "Settlement ${file:name} done: ${exchangeProperty.CamelSplitSize} lines"
                """;
        assertThat(validator.validateRoutes(size)).singleElement().satisfies(e -> {
            assertThat(e.getInstanceLocation().toString()).endsWith("/route/from/steps/1/log");
            assertThat(e.getMessage()).startsWith("route settlement: CamelSplitSize is read after the split, but the split"
                                                  + " sets the exchange property CamelSplitSize on its parts only")
                    .contains("${exchangeProperty.CamelSplitComplete}");
        });
        // also as a header, which falls back to the exchange property: it works in the split, not after it
        assertThat(validator.validateRoutes(size.replace("exchangeProperty.CamelSplitSize", "header.CamelSplitSize")))
                .singleElement().satisfies(e -> {
                    assertThat(e.getInstanceLocation().toString()).endsWith("/route/from/steps/1/log");
                    assertThat(e.getMessage()).startsWith("route settlement: CamelSplitSize is read after the split");
                });
        assertThat(validator.validateRoutes(size.replace("exchangeProperty.CamelSplitIndex", "header.CamelSplitIndex")
                .replace("""
                                - log:
                                    message: "Settlement ${file:name} done: ${exchangeProperty.CamelSplitSize} lines"
                        """, ""))).isEmpty();
        // the right way: on the last part, in the split
        assertThat(validator.validateRoutes(size.replace("""
                              - log:
                                  message: "Line ${exchangeProperty.CamelSplitIndex}"
                        - log:
                            message: "Settlement ${file:name} done: ${exchangeProperty.CamelSplitSize} lines"
                """, """
                              - filter:
                                  simple: ${exchangeProperty.CamelSplitComplete}
                                  steps:
                                    - log:
                                        message: "Settlement ${file:name} done: ${exchangeProperty.CamelSplitSize} lines"
                """))).isEmpty();
        // a later split sets its own
        assertThat(validator.validateRoutes(size.replace("""
                        - log:
                            message: "Settlement ${file:name} done: ${exchangeProperty.CamelSplitSize} lines"
                """, """
                        - split:
                            simple: ${body}
                            steps:
                              - log:
                                  message: "Part ${exchangeProperty.CamelSplitIndex} of ${exchangeProperty.CamelSplitSize}"
                """))).isEmpty();
    }

    @Test
    public void testJavaTextOfParsedData() throws Exception {
        // a conversion to String of a Map is Java's text of it, not JSON
        String yaml = """
                - route:
                    id: archive
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - setBody:
                            simple:
                              expression: ${body}
                              resultType: String
                        - to:
                            uri: file:archive
                """;
        assertThat(validator.validateRoutes(yaml)).singleElement().satisfies(e -> {
            assertThat(e.getInstanceLocation().toString()).endsWith("/1/setBody");
            assertThat(e.getMessage()).startsWith("route archive: setBody with simple ${body} and resultType String makes"
                                                  + " Java's text of parsed data")
                    .contains("not json text - unmarshal: json turns the text into data: marshal: json writes the data"
                              + " as json text");
        });
        assertThat(validator.validateRoutes(yaml.replace("""
                        - setBody:
                            simple:
                              expression: ${body}
                              resultType: String
                """, """
                        - convertBodyTo:
                            type: java.lang.String
                """))).singleElement()
                .satisfies(e -> assertThat(e.getMessage()).contains("convertBodyTo java.lang.String makes Java's text"));
        // text read from the data is what was meant
        assertThat(validator.validateRoutes(yaml.replace("expression: ${body}", "expression: ${body[orderId]}")))
                .isEmpty();
    }

    @Test
    public void testParsedDataWrittenToAFile() {
        // the order is unmarshalled to read its fields, and then written as it is: a Map is not file content
        String yaml = """
                - route:
                    id: archive
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                        - to:
                            uri: file:archive
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 12: ");
            assertThat(m).contains("route archive: to: file needs the body as text, bytes, a stream or a file");
            assertThat(m).contains("the body here is parsed data (a Map or a List), not text");
            assertThat(m).contains("unmarshal: json turns the text into data: add marshal: json before this step");
        });
    }

    @Test
    public void testValidateKeepsTheBody() {
        // validate checks the body and leaves it as it is
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - validate:
                            simple: ${body[orderId]} != null
                        - convertHeaderTo:
                            name: CamelFileLength
                            type: java.lang.Long
                        - to: file:valid
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testParsedDataSentWithPost() {
        // a message with a body is sent as a POST, and the http producer cannot make a request body of a Map
        String yaml = """
                - route:
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json:
                              library: Jackson
                        - to:
                            uri: http://localhost:8080/orders
                            parameters:
                              throwExceptionOnFailure: false
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 9: ");
            assertThat(m).contains("to: http sends the body as the request (a message with a body is sent as a POST)");
            assertThat(m).contains("add marshal: json before this step, or set httpMethod: GET when the call sends no body");
        });
    }

    @Test
    public void testSplitElementsSentWithPost() {
        // what the benchmark wrote: each order line is a Map whose fields are read, and toD meant a GET lookup
        String yaml = """
                - route:
                    id: check-stock
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - split:
                            simple: "${body[lines]}"
                            steps:
                              - setHeader:
                                  name: sku
                                  simple: "${body[sku]}"
                              - toD:
                                  uri: "http://localhost:8080/stock/${header.sku}"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("route check-stock: toD: http sends the body as the request");
            assertThat(m).contains("unmarshal: json turns the text into data, and split ${body[lines]} gives its"
                                   + " elements as data");
            assertThat(m).contains("or set httpMethod: GET when the call sends no body");
        });
    }

    @Test
    public void testSplitElementsNotReadAsDataSayNothing() {
        // nothing in the split reads a field of the element, which may be text as well
        String yaml = """
                - route:
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - split:
                            simple: "${body[skus]}"
                            steps:
                              - setHeader:
                                  name: sku
                                  simple: "${body}"
                              - to: http://localhost:8080/reserve
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testHttpCallsThatSendNoBodyAreFine() {
        // a query string or httpMethod: GET makes the call a GET; a CamelHttpMethod header can, and so can the
        // request of an HTTP consumer, whose headers the producer sees
        String yaml = """
                - route:
                    from:
                      uri: file:a
                      steps:
                        - unmarshal:
                            json: {}
                        - to: http://localhost:8080/stock?sku=A1
                        - to:
                            uri: http://localhost:8080/stock
                            parameters:
                              httpMethod: GET
                - route:
                    from:
                      uri: file:b
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: http://localhost:8080/stock
                            parameters:
                              sku: A1
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                        - setHeader:
                            name: CamelHttpMethod
                            constant: GET
                        - to: http://localhost:8080/stock
                - route:
                    from:
                      uri: direct:c
                      steps:
                        - unmarshal:
                            json: {}
                        - to: http://localhost:8080/stock
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testParsedDataAsTheReply() {
        // what the benchmark wrote: the stock is looked up in the parsed file, and the Map found is the reply
        String yaml = """
                - route:
                    id: stock
                    from:
                      uri: platform-http:/stock
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                        - setBody:
                            groovy: body.find { it.sku == headers.sku }
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 11: ");
            assertThat(m).contains("route stock: the body at the end of the route is the reply to the HTTP request");
            assertThat(m).contains("unmarshal: json turns the text into data, and groovy body.find { ... } keeps it as data");
            assertThat(m).contains("add marshal: json as the last step");
        });
    }

    @Test
    public void testTheCalledRouteReturnsData() {
        String yaml = """
                - route:
                    from:
                      uri: direct:lookup
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                - route:
                    id: stock
                    from:
                      uri: platform-http:/stock
                      steps:
                        - to: direct:lookup
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 14: ");
            assertThat(m).contains("to: direct:lookup returns it as data (unmarshal: json turns the text into data)");
        });
    }

    @Test
    public void testDataMadeTextAgainIsFine() {
        String yaml = """
                - route:
                    from:
                      uri: platform-http:/stock
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                        - setBody:
                            groovy: body.find { it.sku == headers.sku }
                        - marshal:
                            json: {}
                - route:
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            csv: {}
                        - setBody:
                            simple: "${body.size()} rows"
                        - to: file:report
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testWhatIsNotCertainlyDataSaysNothing() {
        // a field of the element picked, an object of a class, an iterator, a bean: the body may be text, or not data
        String yaml = """
                - route:
                    from:
                      uri: platform-http:/qty
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                        - setBody:
                            groovy: body.find { it.sku == headers.sku }?.qty
                - route:
                    from:
                      uri: platform-http:/order
                      steps:
                        - unmarshal:
                            json:
                              unmarshalType: com.example.Order
                - route:
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            csv:
                              lazyLoad: true
                        - to: file:out
                - route:
                    from:
                      uri: platform-http:/total
                      steps:
                        - unmarshal:
                            json: {}
                        - bean:
                            ref: totals
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testGroovyCallsThatKeepData() {
        assertThat(TextBodyFlow.keepsData(groovy("body.findAll { it.qty > 0 }"))).isEqualTo("body.findAll { ... }");
        assertThat(TextBodyFlow.keepsData(groovy("body.find { line -> line.sku == headers.sku }")))
                .isEqualTo("body.find { ... }");
        assertThat(TextBodyFlow.keepsData(groovy("body.collect { [sku: it.sku, total: it.qty * it.price] }")))
                .isEqualTo("body.collect { ... }");
        // what follows the closure, or an element whose fields are not read, may be anything
        assertThat(TextBodyFlow.keepsData(groovy("body.find { it.sku == 'A1' }.qty"))).isNull();
        assertThat(TextBodyFlow.keepsData(groovy("body.find { it == 'A1' }"))).isNull();
        assertThat(TextBodyFlow.keepsData(groovy("body.size()"))).isNull();
    }

    private static JsonNode groovy(String script) {
        ObjectNode node = JsonNodeFactory.instance.objectNode();
        node.putObject("expression").put("groovy", script);
        return node;
    }

    /** The facts camel-jbang reads beside a route: stock-api.json, and properties that set no REST binding. */
    private static final ProjectFacts STOCK_API = new ProjectFacts(
            Set.of(), Map.of("stock-api.json", Map.of("reserveStock", "post", "getStock", "get")), "off");

    @Test
    public void testRestOpenApiCallOfAPostOperation() {
        // what the benchmark wrote: the order is unmarshalled to read its lines, and sent as it is
        String yaml = """
                - route:
                    id: reserve
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: rest-openapi:stock-api.json#reserveStock
                            parameters:
                              host: http://localhost:8080
                """;
        assertThat(lines(yaml, STOCK_API)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 9: ");
            assertThat(m).contains("route reserve: to: rest-openapi sends the body as the request of the operation"
                                   + " reserveStock (POST in stock-api.json)");
            // the JSON text of the request first: the data is rarely the request as it is
            assertThat(m).contains("unmarshal: json turns the text into data: set the body to the JSON text of the request"
                                   + " before this step, such as with setBody and simple: '{\"name\": \"${body[name]}\"}',"
                                   + " or add marshal: json before this step when the data has the fields of the request,"
                                   + " or let the REST binding write it (bindingMode: json)");
        });
        // the same operation named by options, or with the specification as a file: resource
        String options = """
                - route:
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: rest-openapi
                            parameters:
                              specificationUri: stock-api.json
                              operationId: reserveStock
                """;
        assertThat(lines(options, STOCK_API)).singleElement().asString()
                .contains("the operation reserveStock (POST in stock-api.json)");
        assertThat(lines(yaml.replace("rest-openapi:stock-api.json", "rest-openapi:file:stock-api.json"), STOCK_API))
                .hasSize(1);
    }

    @Test
    public void testRestOpenApiCallOfTheLinesOfAJsonPathSplit() {
        // what the benchmark wrote: the order lines are split with jsonpath, and each line, a Map, is sent as it is
        String yaml = """
                - route:
                    id: reserve-order-lines
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - split:
                            expression:
                              jsonpath:
                                expression: "$.lines"
                            steps:
                              - setHeader:
                                  name: sku
                                  expression:
                                    jsonpath:
                                      expression: "$.sku"
                              - to:
                                  uri: rest-openapi
                                  parameters:
                                    specificationUri: stock-api.json
                                    operationId: reserveStock
                """;
        assertThat(lines(yaml, STOCK_API)).singleElement().satisfies(m -> {
            assertThat(m).contains("rest-openapi sends the body as the request of the operation reserveStock");
            assertThat(m).contains("split $.lines gives its elements as data");
        });
        // a jsonpath that reads no field of the element: the element may be text
        assertThat(lines(yaml.replace("expression: \"$.sku\"", "expression: \"$\""), STOCK_API)).isEmpty();
    }

    @Test
    public void testRestOpenApiCallNamesTheFieldsOfTheRequest() {
        // r19 of the benchmark: told to marshal, the model sent each line as JSON, without the orderId of the request
        String yaml = """
                - route:
                    id: reserve-order-lines
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - split:
                            expression:
                              simple: "${body[lines]}"
                            steps:
                              - setHeader:
                                  name: sku
                                  expression:
                                    simple: "${body[sku]}"
                              - to:
                                  uri: rest-openapi
                                  parameters:
                                    specificationUri: stock-api.json
                                    operationId: reserveStock
                """;
        ProjectFacts facts = new ProjectFacts(
                Set.of(), STOCK_API.operations(), "off",
                Map.of("stock-api.json", Map.of("reserveStock", List.of("orderId", "qty"))));
        assertThat(lines(yaml, facts)).singleElement().satisfies(m -> {
            assertThat(m).contains("rest-openapi sends the body as the request of the operation reserveStock");
            assertThat(m).contains("set the body to the JSON text of the request before this step (it needs orderId, qty),"
                                   + " such as with setBody and simple: '{\"orderId\": ..., \"qty\": ...}', or add marshal:"
                                   + " json before this step when the data has the fields of the request");
        });
    }

    @Test
    public void testRestOpenApiCallsThatAreFine() {
        String post = """
                - route:
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - to: rest-openapi:stock-api.json#reserveStock
                """;
        // a GET sends no body; an operation or a specification the facts do not know says nothing
        assertThat(lines(post.replace("reserveStock", "getStock"), STOCK_API)).isEmpty();
        assertThat(lines(post.replace("reserveStock", "cancelStock"), STOCK_API)).isEmpty();
        assertThat(lines(post.replace("stock-api.json", "orders-api.json"), STOCK_API)).isEmpty();
        // a REST binding writes the Map: in the properties, in the file, or not known
        assertThat(lines(post, new ProjectFacts(Set.of(), STOCK_API.operations(), "json"))).isEmpty();
        assertThat(lines("- restConfiguration:\n    bindingMode: json\n" + post, STOCK_API)).isEmpty();
        assertThat(lines(post, new ProjectFacts(Set.of(), STOCK_API.operations(), null))).isEmpty();
        assertThat(lines(post)).isEmpty();
    }

    @Test
    public void testRestRouteReply() {
        String yaml = """
                - rest:
                    get:
                      - path: /stock/{sku}
                        to: direct:stock
                - route:
                    id: stock
                    from:
                      uri: direct:stock
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                        - setBody:
                            groovy: body.find { it.sku == headers.sku }
                """;
        assertThat(lines(yaml, STOCK_API)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 15: ");
            assertThat(m).contains("route stock: the body at the end of the route is the reply to the REST call");
            assertThat(m).contains("add marshal: json as the last step, or let the REST binding write it (bindingMode: json)");
        });
        // a binding on the verb, the rest or the configuration writes it; and nothing is said when it is not known
        assertThat(lines(yaml.replace("        to: direct:stock", "        to: direct:stock\n        bindingMode: json"),
                STOCK_API)).isEmpty();
        assertThat(lines(yaml.replace("- rest:\n", "- rest:\n    bindingMode: auto\n"), STOCK_API)).isEmpty();
        assertThat(lines("- restConfiguration:\n    bindingMode: json\n" + yaml, STOCK_API)).isEmpty();
        assertThat(lines(yaml, new ProjectFacts(Set.of(), Map.of(), "json"))).isEmpty();
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testContractFirstOperationReply() {
        String yaml = """
                - rest:
                    openApi:
                      specification: stock-api.json
                - route:
                    id: getStock
                    from:
                      uri: direct:getStock
                      steps:
                        - setBody:
                            constant: resource:file:stock.json
                        - unmarshal:
                            json: {}
                """;
        assertThat(lines(yaml, STOCK_API)).singleElement().satisfies(m -> {
            assertThat(m).contains("route getStock: the body at the end of the route is the reply to the REST call");
            assertThat(m).contains("add marshal: json as the last step");
        });
        // the operations of the specification are what makes direct:getStock the route of a REST call
        assertThat(lines(yaml, new ProjectFacts(Set.of(), Map.of(), "off"))).isEmpty();
        assertThat(lines(yaml.replace("direct:getStock", "direct:audit"), STOCK_API)).isEmpty();
    }

    @Test
    public void testTheBodyAnHttpConsumerGaveInTheRunningApp() {
        // CAMEL-25750: the request of a platform-http route is a stream cache, which the walk alone does not know
        String yaml = """
                - route:
                    id: orders
                    from:
                      uri: platform-http:/orders
                      steps:
                        - setHeader:
                            name: qty
                            expression:
                              simple: ${body.qty}
                """;
        assertThat(lines(yaml)).isEmpty();

        ProjectFacts seen = observed(ProjectFacts.consumerKey("platform-http:/orders"),
                List.of("org.apache.camel.converter.stream.ByteArrayInputStreamCache"), List.of("payload"));
        assertThat(lines(yaml, seen)).singleElement().satisfies(m -> {
            assertThat(m).contains("simple reads a field of the body (${body.qty}), but the body here is still text");
            assertThat(m).contains("in the running app, from: platform-http:/orders gave a ByteArrayInputStreamCache");
            assertThat(m).contains("unmarshal it first with the data format of the payload");
        });
    }

    @Test
    public void testAFieldReadOnTheBytesAJmsConsumerGave() {
        // r32 to r35 (connect-service-jms-request-reply step 3): the stock service gets the order as a byte[] from JMS,
        // and a script read body.lines: "No such property: lines for class: [B". lines is a property of text, so the
        // walk let it through while it took bytes for text (CAMEL-27154)
        String yaml = """
                - route:
                    id: stock-service
                    from:
                      uri: jms
                      parameters:
                        destinationType: queue
                        destinationName: stock
                      steps:
                        - setBody:
                            expression:
                              groovy:
                                expression: "def orderLines = body.lines; orderLines ? 'reserved' : 'empty'"
                """;
        assertThat(lines(yaml)).isEmpty();

        ProjectFacts bytes
                = observed(ProjectFacts.consumerKey("jms:queue:stock"), List.of("byte[]"), List.of("payload"));
        assertThat(lines(yaml, bytes)).singleElement().satisfies(m -> {
            assertThat(m).contains("groovy reads fields of the body (body.lines), but the body here is still bytes"
                                   + " (a byte[]), not parsed data - in the running app, from: jms:queue:stock gave a byte[]");
            assertThat(m).contains("unmarshal it first with the data format of the payload");
        });

        // text has lines, and the length of the bytes is not a field
        ProjectFacts text
                = observed(ProjectFacts.consumerKey("jms:queue:stock"), List.of("java.lang.String"), List.of("payload"));
        assertThat(lines(yaml, text)).isEmpty();
        assertThat(lines(yaml.replace("body.lines", "body.length"), bytes)).isEmpty();
    }

    @Test
    public void testAFieldReadAfterConvertBodyToBytes() {
        // convertBodyTo byte[] makes bytes, not text: lines is not a property of a byte[] (CAMEL-27154)
        String yaml = """
                - route:
                    id: bytes
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: hello
                        - convertBodyTo:
                            type: byte[]
                        - setBody:
                            expression:
                              groovy:
                                expression: "body.lines.size()"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("groovy reads fields of the body (body.lines), but the body here is still bytes"
                                   + " (a byte[]), not parsed data - convertBodyTo byte[] makes it bytes");
        });

        // text has lines, and the length of the bytes is not a field
        assertThat(lines(yaml.replace("type: byte[]", "type: String"))).isEmpty();
        assertThat(lines(yaml.replace("body.lines.size()", "body.length"))).isEmpty();
    }

    @Test
    public void testAFieldReadOnTheBytesAPollEnrichGave() {
        // the pollEnrich replaced parsed data with an event, which the azure-eventhubs consumer gives as a byte[]: the
        // bytes stay bytes, with the data they replaced (CAMEL-27154)
        String yaml = """
                - route:
                    id: restock
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: "{\\"sku\\": \\"A1\\"}"
                        - unmarshal:
                            json: {}
                        - pollEnrich:
                            expression:
                              constant:
                                expression: azure-eventhubs:shop/stock
                            timeout: 5000
                        - setBody:
                            expression:
                              groovy:
                                expression: "body.lines.size()"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("groovy reads fields of the body (body.lines), but the body here is still bytes"
                                   + " (a byte[]), not parsed data - pollEnrich: azure-eventhubs:shop/stock");
        });

        // a file as it was read has lines, and the length of the bytes is not a field
        assertThat(lines(yaml.replace("azure-eventhubs:shop/stock", "file:stock"))).isEmpty();
        assertThat(lines(yaml.replace("body.lines.size()", "body.length"))).isEmpty();
    }

    @Test
    public void testTheCalledRouteReturnsBytes() {
        // a direct: route that ends with convertBodyTo byte[] returns bytes, not text (CAMEL-27154)
        String yaml = """
                - route:
                    id: lookup
                    from:
                      uri: direct:lookup
                      steps:
                        - setBody:
                            constant: hello
                        - convertBodyTo:
                            type: byte[]
                - route:
                    id: caller
                    from:
                      uri: timer:tick
                      steps:
                        - to:
                            uri: direct:lookup
                        - setBody:
                            expression:
                              groovy:
                                expression: "body.lines.size()"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("route caller: groovy reads fields of the body (body.lines), but the body here is"
                                   + " still bytes (a byte[]), not parsed data - to: direct:lookup returns it as bytes"
                                   + " (convertBodyTo byte[] makes it bytes)");
        });

        // text has lines
        assertThat(lines(yaml.replace("type: byte[]", "type: String"))).isEmpty();
    }

    @Test
    public void testTheBodyAProducerReturnedInTheRunningApp() {
        // a sql call returns a List of rows, which a file write cannot write as it is
        String yaml = """
                - route:
                    id: report
                    from:
                      uri: timer:report
                      steps:
                        - to:
                            uri: sql:select * from orders
                        - to:
                            uri: file:reports
                """;
        assertThat(lines(yaml)).isEmpty();

        ProjectFacts seen = observed(ProjectFacts.producerKey("sql:select * from orders"),
                List.of("java.util.ArrayList"), List.of("collection"));
        assertThat(lines(yaml, seen)).singleElement().satisfies(m -> {
            assertThat(m)
                    .contains("to: file needs the body as text, bytes, a stream or a file, but the body here is parsed data");
            assertThat(m).contains("in the running app, to: sql:select * from orders returned an ArrayList");
            // the walk knows no data format for what the running app saw
            assertThat(m).contains("add marshal with the data format to write (such as marshal: json) before this step");
        });
    }

    @Test
    public void testBodiesOfMoreThanOneKindSayNothing() {
        String yaml = """
                - route:
                    id: report
                    from:
                      uri: timer:report
                      steps:
                        - to:
                            uri: sql:select * from orders
                        - to:
                            uri: file:reports
                """;
        // some calls returned rows, others text: the walk cannot tell which one this is
        ProjectFacts seen = observed(ProjectFacts.producerKey("sql:select * from orders"),
                List.of("java.util.ArrayList", "java.lang.String"), List.of("collection", "payload"));
        assertThat(lines(yaml, seen)).isEmpty();
    }

    @Test
    public void testWhatTheWalkKnowsComesFirst() {
        // the file consumer gives the file as read, whatever a running app saw: the walk knows, and says so
        String yaml = """
                - route:
                    id: orders
                    from:
                      uri: file:inbox
                      steps:
                        - setHeader:
                            name: qty
                            expression:
                              simple: ${body.qty}
                """;
        ProjectFacts seen = observed(ProjectFacts.consumerKey("file:inbox"),
                List.of("java.util.LinkedHashMap"), List.of("data"));
        assertThat(lines(yaml, seen)).singleElement().satisfies(m -> {
            assertThat(m).contains("the file as it was read");
            assertThat(m).doesNotContain("running app");
        });
    }

    @Test
    public void testTheConsumersOfTheCatalog() {
        // CAMEL-24961: what a consumer gives comes from the body types of the catalog
        String yaml = """
                - route:
                    id: sqs
                    from:
                      uri: aws2-sqs:orders
                      steps:
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                - route:
                    id: mqtt
                    from:
                      uri: paho-mqtt5:sensors
                      steps:
                        - setBody:
                            groovy: body.temperature
                - route:
                    id: ftp
                    from:
                      uri: ftp:files.example.com/inbox
                      parameters:
                        include: .*\\.json
                      steps:
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                - route:
                    id: ftpStream
                    from:
                      uri: ftp:files.example.com/inbox?streamDownload=true
                      steps:
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                """;
        assertThat(lines(yaml)).satisfiesExactly(
                m -> assertThat(m).contains("route sqs: simple reads a field of the body (${body[orderId]})")
                        .contains("the body here is still text, not parsed data - the aws2-sqs consumer gives it as text"),
                m -> assertThat(m).contains("route mqtt: groovy reads fields of the body (body.temperature)")
                        .contains("the paho-mqtt5 consumer gives it as bytes"),
                m -> assertThat(m).contains("route ftp: simple reads a field of the body")
                        .contains("the body here is the file as it was read (a GenericFile), not parsed data")
                        .contains("the ftp consumer gives it: add unmarshal: json before this step"),
                m -> assertThat(m).contains("route ftpStream: simple reads a field of the body")
                        .contains("the ftp consumer gives it as a stream"));
    }

    @Test
    public void testTheProducersOfTheCatalog() {
        // the response of the http producer is bytes or a stream, a row of sql is data, and a file write keeps the body
        String yaml = """
                - route:
                    id: price
                    from:
                      uri: timer:tick
                      steps:
                        - to: https://api.example.com/prices
                        - setHeader:
                            name: price
                            simple: ${body[price]}
                - route:
                    id: rows
                    from:
                      uri: sql:select * from orders
                      steps:
                        - to: file:orders
                - route:
                    id: archive
                    from:
                      uri: file:inbox
                      steps:
                        - to: file:backup
                        - setBody:
                            groovy: body.items
                - route:
                    id: sensors
                    from:
                      uri: file:readings
                      steps:
                        - unmarshal:
                            json: {}
                        - to: paho-mqtt5:readings
                """;
        assertThat(lines(yaml)).satisfiesExactly(
                m -> assertThat(m).contains("route price: simple reads a field of the body (${body[price]})")
                        .contains("to: https://api.example.com/prices returns it as bytes or a stream: unmarshal it first"),
                m -> assertThat(m).contains("route rows: to: file needs the body as text, bytes, a stream or a file")
                        .contains("the sql consumer gives it as a Map: add marshal with the data format to write"),
                m -> assertThat(m).contains("route archive: groovy reads fields of the body (body.items)")
                        .contains("the file as it was read (a GenericFile)"),
                m -> assertThat(m).contains("route sensors: to: paho-mqtt5 needs the body as text, bytes, a stream or a file")
                        .contains("unmarshal: json turns the text into data: add marshal: json before this step"));
    }

    @Test
    public void testTheOptionsTheBodyDependsOn() {
        // xslt with output DOM gives a Document, an unmarshal with useList a List, gson with an unmarshalType an object
        // of that class, and with download false the ftp consumer gives no body
        String yaml = """
                - route:
                    from:
                      uri: file:in
                      steps:
                        - to: xslt:order.xsl?output=DOM
                        - setBody:
                            groovy: body.order
                - route:
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            json:
                              library: Gson
                              unmarshalType: com.acme.Order
                        - to: file:out
                - route:
                    from:
                      uri: ftp:files.example.com/inbox?download=false
                      steps:
                        - setBody:
                            groovy: body.items
                - route:
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            json:
                              useList: true
                        - to: file:out
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> assertThat(m)
                .contains("to: file needs the body as text, bytes, a stream or a file, but the body here is parsed data"));
    }

    @Test
    public void testTheBodyOfCachesAndSigning() {
        // pqc signs text, bytes or a stream, so parsed data must be marshalled first; a caffeine PUT keeps the body,
        // so the parsed data is still there for the file producer, while an infinispan GET gives what the cache holds
        String yaml = """
                - route:
                    id: sign
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: pqc:sign?operation=sign
                - route:
                    id: put
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: caffeine-cache:orders?action=PUT&key=1
                        - to: file:out
                - route:
                    id: get
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: infinispan:orders?operation=GET&key=1
                        - to: file:out
                """;
        assertThat(lines(yaml)).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("route sign: to: pqc needs the body as text, bytes or a stream"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route put: to: file needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testTheBodyOfTransformations() {
        // jslt and json-validator read JSON text, so parsed data must be marshalled first; a template writes text, so a
        // field read needs an unmarshal; and jolt gives parsed JSON, which the file producer cannot write
        String yaml = """
                - route:
                    id: jslt
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: jslt:order.json
                - route:
                    id: check
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: json-validator:order-schema.json
                - route:
                    id: template
                    from:
                      uri: timer:tick
                      steps:
                        - to: velocity:order.vm
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: jolt
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: jolt:spec.json
                        - to: file:out
                """;
        assertThat(lines(yaml)).hasSize(4)
                .anySatisfy(
                        m -> assertThat(m).contains("route jslt: to: jslt needs the body as text, bytes, a stream or a file"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route check: to: json-validator needs the body as text, bytes, a stream or a file"))
                .anySatisfy(m -> assertThat(m).contains("route template: simple reads a field of the body (${body[id]})"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route jolt: to: file needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testTheBodyOfTextDataFormats() {
        // json with Gson and univocityCsv parse the text into a Map or a List, which the file producer cannot write;
        // univocityCsv with lazyLoad gives an iterator, and jaxb an object of a class, which say nothing
        String yaml = """
                - route:
                    id: gson
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            json:
                              library: Gson
                        - to: file:out
                - route:
                    id: rows
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            univocityCsv: {}
                        - to: file:out
                - route:
                    id: lazy
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            univocityCsv:
                              lazyLoad: true
                        - to: file:out
                - route:
                    id: jaxb
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            jaxb:
                              contextPath: com.acme.model
                        - to: file:out
                """;
        assertThat(lines(yaml)).hasSize(2)
                .anySatisfy(m -> assertThat(m)
                        .contains("route gson: to: file needs the body as text, bytes, a stream or a file"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route rows: to: file needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testTheBodyOfBinaryDataFormats() {
        // avro with its default library, Jackson, gives a Map, which the file producer cannot write; with ApacheAvro
        // an object of instanceClassName, zipFile the content of the entry as a stream, cbor an object of a class, and
        // fory what the data holds, which say nothing
        String yaml = """
                - route:
                    id: avro
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            avro: {}
                        - to: file:out
                - route:
                    id: avroApache
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            avro:
                              library: ApacheAvro
                              instanceClassName: com.acme.Order
                        - to: file:out
                - route:
                    id: zip
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            zipFile: {}
                        - to: file:out
                - route:
                    id: cbor
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            cbor:
                              unmarshalType: com.acme.Order
                        - to: file:out
                - route:
                    id: fory
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            fory: {}
                        - to: file:out
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> assertThat(m)
                .contains("route avro: to: file needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testTheAvroDataFormatOfTheLibraryOption() {
        // the library option names the constant of AvroLibrary: Jackson is avroJackson, ApacheAvro the avro data format
        CatalogBodyTypes bodyTypes = new CatalogBodyTypes(new DefaultCamelCatalog(), null);
        ObjectNode jackson = JsonNodeFactory.instance.objectNode();
        assertThat(bodyTypes.unmarshalOut("avro", jackson).carriers()).containsExactlyInAnyOrder("map", "list");
        jackson.put("library", "Jackson");
        assertThat(bodyTypes.unmarshalOut("avro", jackson).carriers()).containsExactlyInAnyOrder("map", "list");

        ObjectNode apache = JsonNodeFactory.instance.objectNode();
        apache.put("library", "ApacheAvro");
        apache.put("instanceClassName", "com.acme.Order");
        CatalogBodyTypes.Answer out = bodyTypes.unmarshalOut("avro", apache);
        assertThat(out.carriers()).contains("pojo").doesNotContain("map", "list");
        assertThat(out.javaType()).isEqualTo("com.acme.Order");
    }

    @Test
    public void testAnOptionTheBodyDependsOnOutweighsAnotherOption() {
        // xslt with output bytes gives bytes, so a field read needs an unmarshal; with a resultHandlerFactory too the
        // factory decides the body, and output=bytes no longer says it
        String yaml = """
                - route:
                    id: bytes
                    from:
                      uri: file:in
                      steps:
                        - to: xslt:order.xsl?output=bytes
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: factory
                    from:
                      uri: file:in
                      steps:
                        - to: xslt:order.xsl?output=bytes&resultHandlerFactory=#myFactory
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> assertThat(m)
                .contains("route bytes: simple reads a field of the body (${body[id]})"));
    }

    @Test
    public void testWhatTheComponentMayConfigureSaysNothing() {
        // the valueDeserializer of kafka and the operation of aws2-sqs can be set on the component, which the route
        // does not show; a placeholder is only known when the route runs
        String yaml = """
                - route:
                    from:
                      uri: kafka:orders
                      steps:
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                - route:
                    from:
                      uri: file:in
                      steps:
                        - unmarshal:
                            json: {}
                        - to: aws2-sqs:orders
                - route:
                    from:
                      uri: ftp:files.example.com/inbox?streamDownload={{stream}}
                      steps:
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testTheOptionsInThePathOfTheEndpoint() {
        // the operation of openai is in the path: the answer of chat-completion is text, also when it is asked for as
        // JSON, embeddings gives a List, and an operation only known when the route runs says nothing
        String yaml = """
                - route:
                    id: city
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: Name a city in Denmark
                        - to: openai:chat-completion?jsonSchema=resource:classpath:city.json
                        - setHeader:
                            name: city
                            simple: ${body[name]}
                - route:
                    id: vector
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: Apache Camel
                        - to: llm:embeddings
                        - setHeader:
                            name: first
                            simple: ${body[0]}
                - route:
                    id: dynamic
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: Apache Camel
                        - toD: openai:${header.operation}
                        - setHeader:
                            name: first
                            simple: ${body[0]}
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> assertThat(m)
                .contains("route city: simple reads a field of the body (${body[name]})")
                .contains("to: openai:chat-completion returns it as text: unmarshal it first"));
    }

    @Test
    public void testTheBodyOfObjectStorage() {
        // getObject gives the stream of the object and the blob consumer the stream or the file of the blob, so a field
        // read needs an unmarshal; an upload names no operation, which the component may set, and dropbox search gives a
        // List
        String yaml = """
                - route:
                    id: get
                    from:
                      uri: timer:tick
                      steps:
                        - to: aws2-s3:reports?operation=getObject
                        - setHeader:
                            name: name
                            simple: ${body[name]}
                - route:
                    id: upload
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"name": "Camel"}'
                        - to: aws2-s3:reports
                        - setHeader:
                            name: name
                            simple: ${body[name]}
                - route:
                    id: blob
                    from:
                      uri: azure-storage-blob:account/reports
                      steps:
                        - setHeader:
                            name: name
                            simple: ${body[name]}
                - route:
                    id: search
                    from:
                      uri: timer:tick
                      steps:
                        - to: dropbox:search?query=camel
                        - setHeader:
                            name: first
                            simple: ${body[0]}
                """;
        assertThat(lines(yaml)).hasSize(2).anySatisfy(m -> assertThat(m)
                .contains("route get: simple reads a field of the body (${body[name]})")
                .contains("to: aws2-s3:reports returns it as a stream: unmarshal it first"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route blob: simple reads a field of the body (${body[name]})")
                        .contains("the body here is still text, not parsed data")
                        .contains("the azure-storage-blob consumer gives it as a stream or a file: unmarshal it first"));
    }

    @Test
    public void testTheBodyOfCloudMessaging() {
        // the event hubs consumer gives bytes and the queue consumer a stream, so a field read needs an unmarshal;
        // google-pubsub sends text or bytes, so parsed data must be marshalled first, while aws2-kinesis sends a List
        // as a batch of records
        String yaml = """
                - route:
                    id: events
                    from:
                      uri: azure-eventhubs:namespace/orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: queue
                    from:
                      uri: azure-storage-queue:account/orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: publish
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: google-pubsub:project:orders
                - route:
                    id: batch
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '[1, 2]'
                        - unmarshal:
                            json: {}
                        - to: aws2-kinesis:orders
                """;
        assertThat(lines(yaml)).hasSize(3).anySatisfy(m -> assertThat(m)
                .contains("route events: simple reads a field of the body (${body[id]})")
                .contains("the azure-eventhubs consumer gives it as bytes"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route queue: simple reads a field of the body (${body[id]})")
                        .contains("the azure-storage-queue consumer gives it as a stream"))
                .anySatisfy(m -> assertThat(m).contains("to: google-pubsub needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testTheBodyOfMessaging() {
        // the paho consumer gives bytes, so a field read needs an unmarshal; pulsar and smtp send what converts to
        // bytes or text, so parsed data must be marshalled first, and so must the reply of a nats consumer that answers
        // (InOut); the converter of spring-rabbitmq may be set on the component, and an imap mail may be text, a stream
        // or a multipart, which say nothing
        String yaml = """
                - route:
                    id: mqtt
                    from:
                      uri: paho:orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: publish
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: pulsar:persistent://public/default/orders
                - route:
                    id: service
                    from:
                      uri: nats:orders
                      parameters:
                        exchangePattern: InOut
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                - route:
                    id: listener
                    from:
                      uri: nats:events
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                - route:
                    id: rabbit
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: spring-rabbitmq:orders
                - route:
                    id: mail
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: smtp://localhost?to=info@acme.com
                - route:
                    id: inbox
                    from:
                      uri: imap://localhost
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                """;
        assertThat(lines(yaml)).hasSize(4).anySatisfy(m -> assertThat(m)
                .contains("route mqtt: simple reads a field of the body (${body[id]})")
                .contains("the paho consumer gives it as bytes"))
                .anySatisfy(m -> assertThat(m).contains("to: pulsar needs the body as text, bytes, a stream or a file"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route service:")
                        .contains("the body at the end of the route is the reply to the nats request"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route mail: to: smtp needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testTheBodyOfAnInsecureOptIn() {
        // allowJavaSerializedObject of pulsar can be set on the component, but it is an insecure opt-in: it keeps its
        // default (off) when the route does not set it, so parsed data must be marshalled first; a route that turns it
        // on sends any body, which says nothing
        String yaml = """
                - route:
                    id: publish
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: pulsar:persistent://public/default/orders
                - route:
                    id: legacy
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: pulsar:persistent://public/default/orders?allowJavaSerializedObject=true
                """;
        assertThat(lines(yaml)).hasSize(1).first().asString()
                .contains("route publish: to: pulsar needs the body as text, bytes, a stream or a file");
    }

    @Test
    public void testTheBodyOfMoreComponents() {
        // ssh runs the body as a command and gives its output as a stream, and so does its consumer; spring-redis keeps
        // the body for SET, its default command, gives text for PING and is not known for GET; a couchbase row read with
        // fullDocument=false is JSON text, and so is the result of CCB_DEL, while CCB_GET gives the GetResult of the SDK;
        // the response of solr is a Map, and slack also sends an object as its text
        String yaml = """
                - route:
                    id: shell
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: ssh:localhost:22
                - route:
                    id: output
                    from:
                      uri: ssh:localhost:22?pollCommand=date
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: ping
                    from:
                      uri: timer:tick
                      steps:
                        - to: spring-redis:localhost:6379?command=PING
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: cache
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: spring-redis:localhost:6379
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: lookup
                    from:
                      uri: timer:tick
                      steps:
                        - to: spring-redis:localhost:6379?command=GET
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: rows
                    from:
                      uri: couchbase:http://localhost?bucket=orders&fullDocument=false
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: remove
                    from:
                      uri: timer:tick
                      steps:
                        - to: couchbase:http://localhost?bucket=orders&operation=CCB_DEL
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: fetch
                    from:
                      uri: timer:tick
                      steps:
                        - to: couchbase:http://localhost?bucket=orders&operation=CCB_GET
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: search
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: "id:1"
                        - to: solr:localhost:8983/solr?collection=orders&operation=SEARCH
                        - setHeader:
                            name: hits
                            simple: ${body[response]}
                - route:
                    id: chat
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: slack:#orders
                """;
        assertThat(lines(yaml)).hasSize(5)
                .anySatisfy(
                        m -> assertThat(m).contains("route shell: to: ssh needs the body as text, bytes, a stream or a file"))
                .anySatisfy(m -> assertThat(m).contains("route remove: simple reads a field of the body (${body[id]})"))
                .anySatisfy(m -> assertThat(m).contains("route output: simple reads a field of the body (${body[id]})"))
                .anySatisfy(m -> assertThat(m).contains("route ping: simple reads a field of the body (${body[id]})"))
                .anySatisfy(m -> assertThat(m).contains("route rows: simple reads a field of the body (${body[id]})"));
    }

    @Test
    public void testTheBodyOfAwsServices() {
        // ses, the secret of createSecret, the payload of invokeFunction and the detail of putEvent are text, and the
        // zip of createFunction is bytes, a stream or a file; getSecret and invokeFunction give text, and so does the
        // eventbridge consumer; aws2-ddb keeps the body, aws2-iam does not use it, and a ddb stream record is a POJO
        String yaml = """
                - route:
                    id: mail
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-ses:from@example.com?to=to@example.com
                - route:
                    id: secret
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws-secrets-manager:vault?operation=createSecret
                - route:
                    id: invoke
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-lambda:greet?operation=invokeFunction
                - route:
                    id: deploy
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-lambda:greet?operation=createFunction
                - route:
                    id: event
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-eventbridge:default?operation=putEvent
                - route:
                    id: lookup
                    from:
                      uri: timer:tick
                      steps:
                        - to: aws-secrets-manager:vault?operation=getSecret
                        - setHeader:
                            name: user
                            simple: ${body[user]}
                - route:
                    id: answer
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"name": "Camel"}'
                        - to: aws2-lambda:greet?operation=invokeFunction
                        - setHeader:
                            name: hello
                            simple: ${body[Hello]}
                - route:
                    id: events
                    from:
                      uri: aws2-eventbridge:default?ruleName=orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: table
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-ddb:orders?operation=PutItem
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: users
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-iam:iam?operation=listUsers
                - route:
                    id: records
                    from:
                      uri: aws2-ddbstream:orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                """;
        assertThat(lines(yaml)).hasSize(8)
                .anySatisfy(m -> assertThat(m).contains("route mail: to: aws2-ses needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route secret: to: aws-secrets-manager needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route invoke: to: aws2-lambda needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route deploy: to: aws2-lambda needs the body as bytes"))
                .anySatisfy(m -> assertThat(m).contains("route event: to: aws2-eventbridge needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route lookup: simple reads a field of the body (${body[user]})"))
                .anySatisfy(m -> assertThat(m).contains("route answer: simple reads a field of the body (${body[Hello]})"))
                .anySatisfy(m -> assertThat(m).contains("route events: simple reads a field of the body (${body[id]})"));
    }

    @Test
    public void testTheBodyOfQueriesDocumentsAndFiles() {
        // jdbc, scp, vertx-http, tika, pdf create and graphql without a query option need the body as text, bytes, a
        // stream or a file, so parsed data must be marshalled first (graphql with a query does not send the body);
        // graphql, tika detect, pdf extractText, as2 and the snmp consumer give text, and jdbc rows, micrometer (which
        // keeps the body) and smooks (whatever its config exports) say nothing
        String yaml = """
                - route:
                    id: query
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: jdbc:myDataSource
                - route:
                    id: upload
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: scp:localhost:22/upload
                - route:
                    id: post
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: vertx-http:http://localhost:8080/orders
                - route:
                    id: parse
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: tika:parse
                - route:
                    id: print
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: pdf:create
                - route:
                    id: ask
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: graphql://http://localhost:8080/graphql
                - route:
                    id: variables
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: graphql://http://localhost:8080/graphql?query={books{id}}
                - route:
                    id: graph
                    from:
                      uri: timer:tick
                      steps:
                        - to: graphql://http://localhost:8080/graphql?query={books{id}}
                        - setHeader:
                            name: books
                            simple: ${body[data]}
                - route:
                    id: detect
                    from:
                      uri: file:inbox
                      steps:
                        - to: tika:detect
                        - setHeader:
                            name: type
                            simple: ${body[type]}
                - route:
                    id: extract
                    from:
                      uri: file:inbox
                      steps:
                        - to: pdf:extractText
                        - setHeader:
                            name: title
                            simple: ${body[title]}
                - route:
                    id: partner
                    from:
                      uri: as2:server/listen?requestUriPattern=/orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: trap
                    from:
                      uri: snmp:0.0.0.0:162?type=TRAP
                      steps:
                        - setHeader:
                            name: oid
                            simple: ${body[oid]}
                - route:
                    id: rows
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: select * from orders
                        - to: jdbc:myDataSource
                        - setHeader:
                            name: id
                            simple: ${body[0][ID]}
                - route:
                    id: count
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: micrometer:counter:orders
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: transform
                    from:
                      uri: file:inbox
                      steps:
                        - to: smooks:smooks-config.xml
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                """;
        assertThat(lines(yaml)).hasSize(11)
                .anySatisfy(m -> assertThat(m).contains("route query: to: jdbc needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route ask: to: graphql needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route upload: to: scp needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route post: to: vertx-http needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route parse: to: tika needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route print: to: pdf needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route graph: simple reads a field of the body (${body[data]})"))
                .anySatisfy(m -> assertThat(m).contains("route detect: simple reads a field of the body (${body[type]})"))
                .anySatisfy(m -> assertThat(m).contains("route extract: simple reads a field of the body (${body[title]})"))
                .anySatisfy(m -> assertThat(m).contains("route partner: simple reads a field of the body (${body[id]})"))
                .anySatisfy(m -> assertThat(m).contains("route trap: simple reads a field of the body (${body[oid]})"));
    }

    @Test
    public void testTheBodyOfAwsAiServices() {
        // translate, comprehend, the speech of polly and the prompt of converse in aws-bedrock are text; the invoke
        // operations of aws-bedrock marshal a Map to the JSON of the request, and aws-bedrock-agent-runtime sends it as
        // the JSON text of the question; the translation is text and a cloudtrail event is JSON in bytes. rekognition,
        // textract and timestream take their input from headers, and polly without an operation is not known, as the
        // component may set it
        String yaml = """
                - route:
                    id: translate
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"text": "Ciao"}'
                        - unmarshal:
                            json: {}
                        - to: aws2-translate:t?sourceLanguage=it&targetLanguage=en
                - route:
                    id: analyze
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"text": "Great service"}'
                        - unmarshal:
                            json: {}
                        - to: aws2-comprehend:c?operation=detectSentiment&languageCode=en
                - route:
                    id: speak
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"text": "Hello"}'
                        - unmarshal:
                            json: {}
                        - to: aws2-polly:p?operation=synthesizeSpeech&voiceId=Joanna
                - route:
                    id: prompt
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"inputText": "Hello"}'
                        - unmarshal:
                            json: {}
                        - to: aws-bedrock:b?operation=invokeTextModel&modelId=amazon.titan-text-express-v1
                - route:
                    id: ask
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"question": "What is Camel?"}'
                        - unmarshal:
                            json: {}
                        - to: aws-bedrock-agent-runtime:a?operation=retrieveAndGenerate&knowledgeBaseId=kb1
                - route:
                    id: translated
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: Ciao
                        - to: aws2-translate:t?sourceLanguage=it&targetLanguage=en
                        - setHeader:
                            name: text
                            simple: ${body[text]}
                - route:
                    id: trail
                    from:
                      uri: aws-cloudtrail:trail
                      steps:
                        - setHeader:
                            name: event
                            simple: ${body[eventName]}
                - route:
                    id: converse
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws-bedrock:b?operation=converse&modelId=amazon.titan-text-express-v1
                - route:
                    id: labels
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-rekognition:r?operation=detectLabels
                        - to: aws2-textract:t?operation=detectDocumentText
                        - to: aws2-timestream:write:w?operation=writeRecords
                - route:
                    id: voice
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-polly:p?voiceId=Joanna
                """;
        assertThat(lines(yaml)).hasSize(6)
                .anySatisfy(m -> assertThat(m).contains("route translate: to: aws2-translate needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route analyze: to: aws2-comprehend needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route speak: to: aws2-polly needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route converse: to: aws-bedrock needs the body as text"))
                .noneSatisfy(m -> assertThat(m).contains("route prompt:"))
                .noneSatisfy(m -> assertThat(m).contains("route ask:"))
                .anySatisfy(m -> assertThat(m).contains("route translated: simple reads a field of the body (${body[text]})"))
                .anySatisfy(m -> assertThat(m).contains("route trail: simple reads a field of the body (${body[eventName]})"));
    }

    @Test
    public void testTheBodyOfAwsDataAndAdminServices() {
        // the SQL of startQueryExecution of aws2-athena is text, so a Map is sent as its toString(), and queryVectors
        // of aws2-s3-vectors gives a List of the vectors found, not text. ecs, eks, mq, msk, config, security-hub,
        // step-functions and redshift-data take their input from headers, the vector of putVectors can be in a header,
        // and athena without an operation is not known, as the component may set it
        String yaml = """
                - route:
                    id: query
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"sql": "SELECT 1"}'
                        - unmarshal:
                            json: {}
                        - to: aws2-athena:a?operation=startQueryExecution&outputLocation=s3://bucket/path/
                - route:
                    id: similar
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '[0.1, 0.2, 0.3]'
                        - unmarshal:
                            json: {}
                        - to: aws2-s3-vectors:v?operation=queryVectors&vectorIndexName=i
                        - to: aws2-translate:t?sourceLanguage=en&targetLanguage=de
                - route:
                    id: admin
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-ecs:e?operation=listClusters
                        - to: aws2-eks:k?operation=listClusters
                        - to: aws2-mq:m?operation=listBrokers
                        - to: aws2-msk:k?operation=listClusters
                        - to: aws-config:c?operation=describeRuleCompliance
                        - to: aws-security-hub:s?operation=getFindings
                        - to: aws2-step-functions:f?operation=startExecution
                        - to: aws2-redshift-data:r?operation=executeStatement
                - route:
                    id: vectors
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: aws2-s3-vectors:v?operation=putVectors&vectorIndexName=i
                        - to: aws2-athena:a?outputLocation=s3://bucket/path/
                """;
        assertThat(lines(yaml)).hasSize(2)
                .anySatisfy(m -> assertThat(m).contains("route query: to: aws2-athena needs the body as text"))
                .anySatisfy(m -> assertThat(m).contains("route similar: to: aws2-translate needs the body as text"));
    }

    @Test
    public void testAnOptionValueInAnotherStyleOfTheEnum() {
        // the catalog and the enum type converter take convert-to-json and convertToJson as CONVERT_TO_JSON, so after
        // docling the body is the document of that operation, and not the text of the default operation
        String yaml = """
                - route:
                    id: dashes
                    from:
                      uri: timer:tick
                      steps:
                        - to: docling:convert?operation=convert-to-json
                        - setHeader:
                            name: title
                            simple: ${body[title]}
                - route:
                    id: camelCase
                    from:
                      uri: timer:tick
                      steps:
                        - to: docling:convert?operation=convertToJson
                        - setHeader:
                            name: title
                            simple: ${body[title]}
                - route:
                    id: markdown
                    from:
                      uri: timer:tick
                      steps:
                        - to: docling:convert?operation=convert-to-markdown
                        - setHeader:
                            name: title
                            simple: ${body[title]}
                """;
        assertThat(lines(yaml)).singleElement().asString()
                .contains("route markdown: simple reads a field of the body (${body[title]})");
    }

    @Test
    public void testTheBodyOfCoreComponents() {
        // the stream consumer gives each line as text, so a field read needs an unmarshal, and stream:out writes text,
        // bytes, a stream or a file, so parsed data must be marshalled first; the knative consumer gives bytes, or the
        // data of a structured event parsed, so it says nothing, and after a bean the body is what the method returns
        String yaml = """
                - route:
                    id: lines
                    from:
                      uri: stream:file?fileName=orders.txt
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: print
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: stream:out
                - route:
                    id: events
                    from:
                      uri: knative:endpoint/orders
                      steps:
                        - setHeader:
                            name: id
                            simple: ${body[id]}
                - route:
                    id: beans
                    from:
                      uri: timer:tick
                      steps:
                        - setBody:
                            constant: '{"id": 1}'
                        - unmarshal:
                            json: {}
                        - to: bean:orders?method=toText
                        - to: file:outbox
                """;
        assertThat(lines(yaml)).hasSize(2).anySatisfy(m -> assertThat(m)
                .contains("route lines: simple reads a field of the body (${body[id]})")
                .contains("the stream consumer gives it as text"))
                .anySatisfy(m -> assertThat(m)
                        .contains("route print: to: stream needs the body as text, bytes, a stream or a file"));
    }

    @Test
    public void testOneReportForAStepThatFails() {
        // the first write fails at runtime, so the second does not run with this body
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to: file:archive
                        - to: file:backup
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> assertThat(m).startsWith("Line 7: "));
    }

    @Test
    public void testACatalogWithoutBodyTypes() throws Exception {
        // the catalog of an older Camel version has no body types: the validator's own catalog stands in for it
        DefaultCamelCatalog older = new DefaultCamelCatalog() {
            @Override
            public ComponentModel componentModel(String name) {
                ComponentModel model = super.componentModel(name);
                if (model != null) {
                    model.setBodyTypes(new LinkedHashMap<>());
                }
                return model;
            }

            @Override
            public DataFormatModel dataFormatModel(String name) {
                DataFormatModel model = super.dataFormatModel(name);
                if (model != null) {
                    model.setBodyTypes(new LinkedHashMap<>());
                }
                return model;
            }
        };
        YamlValidator other = new YamlValidator(false, null, older);
        other.init();
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to: file:archive
                """;
        assertThat(YamlValidator.describeAll(yaml, other.validate(yaml))).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text, bytes, a stream or a file"));
    }

    private static ProjectFacts observed(String key, List<String> types, List<String> kinds) {
        return new ProjectFacts(Set.of(), Map.of(), null, Map.of(), Map.of(key, new ProjectFacts.Observed(types, kinds)));
    }

    @Test
    public void testAFieldReadAfterAMarshalOfABodyThatIsNotKnown() {
        // r23 enrich s3: a route a wire tap sends the order Map to marshals it and then logs a field. Told "unmarshal:
        // json is the step, not marshal", the model added an unmarshal of the Map, which failed at runtime
        String yaml = """
                - route:
                    id: audit-orders
                    from:
                      uri: direct:audit
                      steps:
                        - marshal:
                            json: {}
                        - log:
                            message: "Audited ${body[orderId]}"
                """;
        assertThat(lines(yaml)).singleElement().asString()
                .contains("marshal: json writes the body as text (the body before it is not known here)")
                .contains("read the field before the marshal, for example into a variable with setVariable")
                .contains("only when the body before the marshal was text that you meant to parse, unmarshal: json is"
                          + " the step");
    }

    @Test
    public void testAVariableSendOfAHeader() {
        // r23 ai-ticket-classifier step 1: the prompt went into a header, and the chat model was sent an empty request
        String yaml = """
                - route:
                    id: classify
                    from:
                      uri: file:tickets
                      steps:
                        - setHeader:
                            name: prompt
                            simple: "Classify this ticket: ${body}"
                        - to:
                            uri: langchain4j-chat:classifier
                            variableSend: prompt
                            variableReceive: category
                        - log:
                            message: "Category ${variable.category}"
                """;
        assertThat(lines(yaml)).singleElement().asString()
                .contains("route classify: variableSend: prompt sends the variable prompt, but no step sets a variable"
                          + " prompt - the route sets a header prompt")
                .contains("set it with setVariable and name prompt instead");
        // a variable of that name, or a step that may set one unseen, and nothing is said
        assertThat(lines(yaml.replace("setHeader:", "setVariable:"))).isEmpty();
        assertThat(lines(yaml.replace("        - log:", "        - process:\n            ref: myProcessor\n        - log:")))
                .isEmpty();
    }

    /**
     * The project has order files in orders/, each an order with lines: the facts the AI tools read beside the route.
     */
    private static final ProjectFacts ORDER_FILES = new ProjectFacts(
            Set.of(), Map.of(), null, Map.of(), Map.of(), Map.of(), Set.of(),
            Map.of("dir:orders", new ProjectFacts.JsonFields(
                    "the files in orders/", Set.of("orderId", "customer", "country", "status", "lines"),
                    Map.of("lines", Set.of("sku", "qty", "price")), false, null)));

    /** A route that reads the order files and unmarshals them, then the steps given (written from column 0). */
    private static String orders(String steps) {
        return """
                - route:
                    id: orders
                    from:
                      uri: file
                      parameters:
                        directoryName: orders
                        noop: true
                      steps:
                        - unmarshal:
                            json: {}
                """ + steps.indent(8);
    }

    @Test
    public void testAFieldTheJsonDataDoesNotHave() {
        // r24 route-filter-and-multicast step 2: ${body[lineCount]} on an order, which has lines
        assertThat(lines(orders("- log: \"Pick ${body[lineCount]} line(s) for ${body[orderId]}\"\n"), ORDER_FILES))
                .singleElement().satisfies(m -> {
                    assertThat(m).contains("route orders: simple reads ${body[lineCount]}, but the data here has no field"
                                           + " lineCount (the fields of the files in orders/: country, customer, lines,"
                                           + " orderId, status)");
                    assertThat(m).contains("read one of those (the number of lines is ${body[lines].size()})");
                });
        // the fields the data has, a method of the Map, and a predicate
        assertThat(lines(orders("- log: \"Pick ${body[lines].size()} line(s) for ${body.orderId}\"\n"), ORDER_FILES))
                .isEmpty();
        assertThat(lines(orders("- log: \"${body.size()} fields\"\n"), ORDER_FILES)).isEmpty();
        assertThat(lines(orders("""
                - filter:
                    simple: "${body[state]} == 'paid'"
                    steps:
                      - log: "paid"
                """), ORDER_FILES)).singleElement().asString().contains("has no field state");
        // nothing known without the facts, or after a step that changes the body
        assertThat(lines(orders("- log: \"${body[lineCount]}\"\n"))).isEmpty();
        assertThat(lines(orders("""
                - setBody:
                    groovy: "[lineCount: body.lines.size()]"
                - log: "${body[lineCount]}"
                """), ORDER_FILES)).isEmpty();
    }

    @Test
    public void testAFieldOfTheOrderReadInTheSplitOfItsLines() {
        // r24 connect-http-client step 2: ${body[orderId]} inside the split of the lines, which have no orderId
        String yaml = orders("""
                - split:
                    simple: "${body[lines]}"
                    steps:
                      - setVariable:
                          name: orderId
                          simple: "${body[orderId]}"
                      - log: "${variable.orderId}: ${body[sku]} x ${body[qty]}"
                """);
        assertThat(lines(yaml, ORDER_FILES)).singleElement().satisfies(m -> {
            assertThat(m).contains("simple reads ${body[orderId]}, but the data here has no field orderId (the fields of"
                                   + " one of the lines of the files in orders/: price, qty, sku)");
            assertThat(m).contains("orderId is a field of the data that was split, not of its element: read it before"
                                   + " the split, into a variable (setVariable), and write ${variable.orderId} in the"
                                   + " split");
        });
        assertThat(lines(yaml.replace("${body[orderId]}", "${body[sku]}"), ORDER_FILES)).isEmpty();
    }

    @Test
    public void testADirectRouteThatEveryCallSendsTheData() {
        // r24 route-filter-and-multicast step 2: the route the multicast sends the order to reads ${body[lineCount]}
        String yaml = orders("""
                - filter:
                    simple: "${body[status]} == 'paid'"
                    steps:
                      - multicast:
                          steps:
                            - to: direct:warehouse
                            - to: direct:invoicing
                """) + """
                - route:
                    id: warehouse
                    from:
                      uri: direct:warehouse
                      steps:
                        - log: "Warehouse: pick ${body[lineCount]} line(s) for ${body[orderId]}"
                - route:
                    id: invoicing
                    from:
                      uri: direct:invoicing
                      steps:
                        - log: "Invoicing: bill customer ${body[customer]} for ${body[orderId]}"
                """;
        assertThat(lines(yaml, ORDER_FILES)).singleElement().satisfies(m -> {
            assertThat(m).contains("route warehouse: simple reads ${body[lineCount]}, but the data here has no field"
                                   + " lineCount");
        });
        // a call that sends something else: the route's body is not known
        assertThat(lines(yaml + """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: direct:warehouse
                """, ORDER_FILES)).isEmpty();
    }

    /** The project has orders.json, a JSON array: the facts the AI tools read beside the route file. */
    private static final ProjectFacts ORDERS_ARRAY
            = new ProjectFacts(Set.of(), Map.of(), null, Map.of(), Map.of(), Map.of(), Set.of("file:orders.json"));

    /** A route that loads orders.json and unmarshals it, then the steps given (written from column 0). */
    private static String getOrder(String steps) {
        return """
                - route:
                    id: get-order
                    from:
                      uri: direct
                      parameters:
                        name: get-order
                      steps:
                        - setBody:
                            expression:
                              constant:
                                expression: "resource:file:orders.json"
                        - unmarshal:
                            json:
                              library: Jackson
                """ + steps.indent(8);
    }

    private static final String CHOICE = """
            - choice:
                when:
                  - simple: "${body.orderId} == ${header.id}"
                    steps:
                      - log:
                          message: found
            """;

    @Test
    public void testAFieldOfAListFromAJsonArrayFile() {
        // the local-model benchmark (rest-code-first step 1): every run read ${body.orderId} on the List of orders.json
        assertThat(lines(getOrder(CHOICE), ORDERS_ARRAY)).singleElement().asString()
                .contains("route get-order: simple reads a field of the body (${body.orderId})")
                .contains("the body here is a List, not one element, and a List has no field orderId")
                .contains("unmarshal: json turns the JSON array of orders.json into a List")
                .contains("To pick the element whose orderId has a given value, such as the header orderId, set the"
                          + " body with jsonpath before this step")
                // the step as YAML lines, resultType a key of its own: in words it was copied into the text of the path
                .endsWith(":\n- setBody:\n    expression:\n      jsonpath:\n"
                          + "        expression: \"$[?(@.orderId == '${header.orderId}')]\"\n"
                          + "        resultType: java.util.Map");
        // the key form, in a filter
        String filter = """
                - filter:
                    simple: "${body[orderId]} == ${header.id}"
                    steps:
                      - log:
                          message: found
                """;
        assertThat(lines(getOrder(filter), ORDERS_ARRAY)).singleElement().asString()
                .contains("(${body[orderId]})").contains("a List has no field orderId");
        // a log message reads it too
        assertThat(lines(getOrder("- log:\n    message: \"Order ${body.orderId}\"\n"), ORDERS_ARRAY))
                .singleElement().asString().contains("a List has no field orderId");
    }

    @Test
    public void testAListFromAJsonArrayFileReadAsAList() {
        // what does work on a List: Groovy (body.orderId is the List of the orderIds), an element, its size
        String groovy = """
                - setBody:
                    expression:
                      groovy:
                        expression: "body.find { it.orderId == headers.id }"
                """;
        assertThat(lines(getOrder(groovy), ORDERS_ARRAY)).isEmpty();
        assertThat(lines(getOrder("- log:\n    message: \"${body[0].orderId} of ${body.size()}\"\n"), ORDERS_ARRAY))
                .isEmpty();
        // not known to be an array: a Map has the field
        assertThat(lines(getOrder(CHOICE), ProjectFacts.NONE)).isEmpty();
        assertThat(lines(getOrder(CHOICE).replace("orders.json", "order.json"), ORDERS_ARRAY)).isEmpty();
    }

    @Test
    public void testAFieldOfAListPicksTheElementByThePathParameter() {
        // r25 rest-code-first step 1: the message said ${header.orderId}, the path parameter was id, and a model added
        // a setHeader orderId to match it
        String rest = """
                - rest:
                    path: /orders
                    get:
                      - path: "/{id}"
                        to:
                          uri: direct:get-order
                """;
        assertThat(lines(rest + getOrder(CHOICE), ORDERS_ARRAY)).singleElement().asString()
                .contains("To pick the element whose orderId is the path parameter id, set the body with jsonpath")
                .endsWith("        expression: \"$[?(@.orderId == '${header.id}')]\"\n        resultType: java.util.Map");
        // a route the route of the operation calls has its headers too
        String called = rest + """
                - route:
                    id: get-order
                    from:
                      uri: direct:get-order
                      steps:
                        - to:
                            uri: direct:lookup
                """ + getOrder(CHOICE).replace("get-order", "lookup");
        assertThat(lines(called, ORDERS_ARRAY)).singleElement().asString()
                .contains("route lookup: ").contains("'${header.id}'");
        // the operation in another file of the project, which the facts bring
        ProjectFacts facts = new ProjectFacts(
                Set.of(), Map.of(), null, Map.of(), Map.of(), Map.of(), Set.of("file:orders.json"), Map.of(),
                Map.of("direct:get-order", Set.of("id")));
        assertThat(lines(getOrder(CHOICE), facts)).singleElement().asString().contains("'${header.id}'");
        // the parameter that has the name of the field, of two; a parameter of another name is another value
        assertThat(lines(rest.replace("/{id}", "/{customerId}/{orderId}") + getOrder(CHOICE), ORDERS_ARRAY))
                .singleElement().asString().contains("is the path parameter orderId").contains("'${header.orderId}'");
        assertThat(lines(rest.replace("/{id}", "/{customerId}") + getOrder(CHOICE), ORDERS_ARRAY))
                .singleElement().asString().contains("has a given value, such as the header orderId")
                .contains("'${header.orderId}'");
    }

    @Test
    public void testAFieldReadAfterASetBodyThatEmptiedIt() {
        // r24 connect-http-client step 1: the body set to null before the split, so the split had nothing to split
        String yaml = """
                - route:
                    id: check-stock
                    from:
                      uri: file:orders?noop=true
                      steps:
                        - unmarshal:
                            json: {}
                        - setBody:
                            simple: "${null}"
                        - split:
                            simple: "${body[lines]}"
                            steps:
                              - toD:
                                  uri: http://localhost:8080/stock/CAMEL-MUG
                              - log: "Stock answer: ${body}"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("route check-stock: simple reads a field of the body (${body[lines]})");
            assertThat(m).contains("but the body here is null - setBody with ${null} empties it");
            assertThat(m).contains("inside the split when the call is made for each element");
        });
        // emptied inside the split, right before the call: right
        assertThat(lines(yaml.replace("""
                        - setBody:
                            simple: "${null}"
                        - split:
                            simple: "${body[lines]}"
                            steps:
                """, """
                        - split:
                            simple: "${body[lines]}"
                            steps:
                              - setBody:
                                  simple: "${null}"
                """))).isEmpty();
        // empty text has no fields either
        assertThat(lines(yaml.replace("simple: \"${null}\"", "constant: \"\""))).singleElement()
                .satisfies(m -> assertThat(m).contains("but the body here is empty text - setBody with constant"));
    }

    @Test
    public void testEmptyTextBeforeAnHttpCallIsAPost() {
        // r24 connect-http-client: a setBody with constant "" before the GET of the stock service: 405 Method Not
        // Allowed 87 times, as the http producer sends a POST for any body that is not null
        String yaml = """
                - route:
                    id: check-stock
                    from:
                      uri: file:orders?noop=true
                      steps:
                        - unmarshal:
                            json: {}
                        - split:
                            simple: "${body[lines]}"
                            steps:
                              - setBody:
                                  constant: ""
                              - to:
                                  uri: http://localhost:8080/stock/CAMEL-MUG
                              - log: "Stock answer: ${body}"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("route check-stock: to: http sends the body as the request, and empty text is still"
                                   + " a body, so the call is a POST");
            assertThat(m).contains("set the body to null for a call with no body (setBody with simple: ${null})");
            assertThat(m).contains("or set httpMethod: GET");
        });
        // null, a GET, and a route that sets the http method itself
        assertThat(lines(yaml.replace("constant: \"\"", "simple: \"${null}\""))).isEmpty();
        assertThat(lines(yaml.replace("uri: http://localhost:8080/stock/CAMEL-MUG",
                "uri: http://localhost:8080/stock/CAMEL-MUG\n                  parameters:\n"
                                                                                    + "                    httpMethod: GET")))
                .isEmpty();
        assertThat(lines(yaml.replace("""
                              - setBody:
                                  constant: ""
                """, """
                              - setHeader:
                                  name: CamelHttpMethod
                                  constant: GET
                              - setBody:
                                  constant: ""
                """))).isEmpty();
    }

    private static List<String> lines(String yaml, ProjectFacts facts) {
        try {
            return YamlValidator.describeAll(yaml, validator.validate(yaml, facts));
        } catch (Exception e) {
            throw new AssertionError("Failed to validate:\n" + yaml, e);
        }
    }

    private static List<String> lines(String yaml) {
        try {
            return YamlValidator.describeAll(yaml, validator.validate(yaml));
        } catch (Exception e) {
            throw new AssertionError("Failed to validate:\n" + yaml, e);
        }
    }

    @Test
    public void testAnEipTheCatalogSaysKeepsTheBody() {
        // threads leaves the body as it was, as the body types of the EIPs in the catalog say
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - threads: {}
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m).contains("simple reads a field of the body (${body[status]})"));
    }

    @Test
    public void testTheStepsOfALoopHaveTheBody() {
        // the steps of a loop start with the body at the loop, as the body types of the EIPs in the catalog say
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - loop:
                            constant: "2"
                            steps:
                              - to: file:outbox
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text"));
    }

    @Test
    public void testTheStepsOfADoCatchHaveTheBodyOfTheFailedStep() {
        // the body in a doCatch is the one of the step that failed, which the walk does not know
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - doTry:
                            steps:
                              - to: mock:work
                            doCatch:
                              - exception:
                                  - java.io.IOException
                                steps:
                                  - setHeader:
                                      name: status
                                      simple: "${body[status]}"
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testASplitKeepsTheBodyUnlessItAggregates() {
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - split:
                            tokenize: "\\n"
                            steps:
                              - to: mock:line
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m).contains("simple reads a field of the body (${body[status]})"));
        // with an aggregation strategy the body after the split is what it aggregates
        String aggregating = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - split:
                            aggregationStrategy: myStrategy
                            tokenize: "\\n"
                            steps:
                              - to: mock:line
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(aggregating)).isEmpty();
    }

    @Test
    public void testVariableReceiveKeepsTheBody() {
        // the result of the unmarshal goes into the variable, and the body stays text
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                            variableReceive: order
                        - to: file:outbox
                """;
        assertThat(lines(yaml)).isEmpty();
        // the reply of the to goes into the variable, and the body stays parsed data
        String parsed = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: language:constant:reply
                            variableReceive: reply
                        - to: file:outbox
                """;
        assertThat(lines(parsed)).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text"));
    }

    @Test
    public void testVariableSendSendsTheVariable() {
        // the to writes the variable, not the parsed body
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: file:outbox
                            variableSend: text
                """;
        assertThat(lines(yaml)).isEmpty();
    }

    @Test
    public void testVariableReceiveOfFromStartsWithNoBody() {
        // the file goes into the variable, so the body is not the text of the file
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      variableReceive: file
                      steps:
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(yaml)).isEmpty();
        String text = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(text)).singleElement()
                .satisfies(m -> assertThat(m).contains("simple reads a field of the body (${body[status]})"));
    }

    @Test
    public void testTransformDataTypeLeavesWhatItsTransformerMakes() {
        // text-plain takes a payload or a value: parsed data would become its toString(), so it needs a marshal first
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - transformDataType:
                            toType: text/plain
                        - to: file:outbox
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m).contains(
                        "transformDataType: text/plain needs the body as text, bytes, a stream, a file or a value"));
        // text-plain makes text, as the body types of the transformer in the catalog say
        String text = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - transformDataType:
                            toType: text-plain
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(text)).singleElement()
                .satisfies(m -> assertThat(m).contains("simple reads a field of the body (${body[status]})"));
        // the transformer is not known: the body is not known either
        String unknown = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - transformDataType:
                            toType: my-type
                        - to: file:outbox
                """;
        assertThat(lines(unknown)).isEmpty();
        // the CloudEvent transformer of aws2-s3 sets headers only: the body is still parsed data
        String cloudEvent = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - transformDataType:
                            toType: aws2-s3:application-cloudevents
                        - to: file:outbox
                """;
        assertThat(lines(cloudEvent)).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text"));
    }

    @Test
    public void testTransformDataTypeNeedsWhatItsTransformerTakes() {
        // application-octet-stream converts a payload to bytes, and a Map is not one
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - transformDataType:
                            toType: camel:application-octet-stream
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m)
                        .contains(
                                "transformDataType: camel:application-octet-stream needs the body as text, bytes, a stream or a file"));
    }

    /** The data types of the Kamelets of a project: the transformers of their default in and out data type. */
    private static final ProjectFacts KAMELETS = new ProjectFacts(
            Set.of(), Map.of(), null, Map.of(), Map.of(),
            Map.of("my-source", new ProjectFacts.KameletDataTypes(null, "application-octet-stream"),
                    "my-sink", new ProjectFacts.KameletDataTypes("application-octet-stream", null),
                    "my-text-sink", new ProjectFacts.KameletDataTypes("text-plain", null),
                    "my-filter", new ProjectFacts.KameletDataTypes("application-x-unchanged", "application-x-unchanged"),
                    "my-action", new ProjectFacts.KameletDataTypes("application-x-struct", "text-plain"),
                    "my-events", new ProjectFacts.KameletDataTypes(null, "aws2-s3:application-cloudevents")));

    @Test
    public void testAKameletSourceGivesItsOutDataType() {
        // application-octet-stream gives bytes: a field of the body cannot be read
        String yaml = """
                - route:
                    from:
                      uri: kamelet:my-source?bucket=orders
                      steps:
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(yaml, KAMELETS)).singleElement()
                .satisfies(m -> assertThat(m).contains("simple reads a field of the body (${body[status]})"));
        // a Kamelet without data types says nothing
        assertThat(lines(yaml.replace("my-source", "other-source"), KAMELETS)).isEmpty();
    }

    @Test
    public void testAKameletSinkNeedsItsInDataType() {
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: kamelet:my-sink
                """;
        assertThat(lines(yaml, KAMELETS)).singleElement()
                .satisfies(m -> assertThat(m).contains(
                        "to: the Kamelet my-sink needs the body as text, bytes, a stream or a file (its in data type"
                                                       + " application-octet-stream)"));
    }

    @Test
    public void testAKameletThatLeavesTheBodyKeepsIt() {
        // application-x-unchanged takes any body and leaves it: after the Kamelet the body is still parsed data
        String fields = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - kamelet:
                            name: my-filter
                        - setHeader:
                            name: status
                            simple: "${body[status]}"
                """;
        assertThat(lines(fields, KAMELETS)).isEmpty();
        String file = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - kamelet:
                            name: my-filter
                        - to: file:outbox
                """;
        assertThat(lines(file, KAMELETS)).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text"));
    }

    @Test
    public void testAKameletTextSinkNeedsText() {
        // text-plain sends a Map as its toString(): parsed data needs a marshal first
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to:
                            uri: kamelet:my-text-sink
                """;
        assertThat(lines(yaml, KAMELETS)).singleElement()
                .satisfies(m -> assertThat(m).contains(
                        "to: the Kamelet my-text-sink needs the body as text, bytes, a stream, a file or a value (its in"
                                                       + " data type text-plain)"));
        // text is what it takes
        assertThat(lines(yaml.replace("unmarshal", "marshal"), KAMELETS)).isEmpty();
    }

    @Test
    public void testTransformDataTypeTextPlainNeedsText() {
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - transformDataType:
                            toType: text-plain
                """;
        assertThat(lines(yaml)).singleElement()
                .satisfies(m -> assertThat(m)
                        .contains("transformDataType: text-plain needs the body as text, bytes, a stream, a file or a value"));
    }

    @Test
    public void testAKameletStepLeavesItsOutDataType() {
        // text-plain makes the parsed data text again
        String yaml = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - kamelet:
                            name: my-action
                        - to: file:outbox
                """;
        assertThat(lines(yaml, KAMELETS)).isEmpty();
        // a CloudEvent data type sets headers only: the body is still parsed data
        String events = """
                - route:
                    from:
                      uri: file:inbox
                      steps:
                        - unmarshal:
                            json: {}
                        - to: kamelet:my-events
                        - to: file:outbox
                """;
        assertThat(lines(events, KAMELETS)).singleElement()
                .satisfies(m -> assertThat(m).contains("to: file needs the body as text"));
    }

    @Test
    public void testAFieldReadInTheUriOfAToDAfterAMarshal() {
        // what the benchmark wrote (r22): the ticket is marshalled for the file, and the file name reads a field of it
        String yaml = """
                - route:
                    id: classify
                    from:
                      uri: file:tickets
                      steps:
                        - unmarshal:
                            json: {}
                        - marshal:
                            json: {}
                        - toD:
                            uri: file:classified?fileName=${body[ticketId]}.json
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 11: ");
            assertThat(m).contains("route classify: the uri of toD reads a field of the body (${body[ticketId]})");
            assertThat(m).contains("marshal: json writes data as text");
            // the marshal is wanted here: not "unmarshal is the step"
            assertThat(m).contains("read the field before the marshal, for example into a variable with setVariable");
            assertThat(m).contains("marshal with variableReceive");
            assertThat(m).doesNotContain("is the step, not marshal");
        });
        // the same read in a log message, and in an option of the endpoint
        assertThat(lines(yaml.replace("""
                        - toD:
                            uri: file:classified?fileName=${body[ticketId]}.json
                """, """
                        - log:
                            message: "ticket ${body[ticketId]} classified"
                """))).singleElement().satisfies(m -> assertThat(m)
                .contains("the log message reads a field of the body (${body[ticketId]})"));
        assertThat(lines(yaml.replace("""
                        - toD:
                            uri: file:classified?fileName=${body[ticketId]}.json
                """, """
                        - to:
                            uri: file:classified
                            parameters:
                              fileName: ${body[ticketId]}.json
                """))).singleElement().satisfies(m -> assertThat(m)
                .contains("the fileName of to reads a field of the body (${body[ticketId]})"));
        // the body itself, and a field of the data before the marshal, are fine
        assertThat(lines(yaml.replace("${body[ticketId]}", "${body}"))).isEmpty();
        assertThat(lines(yaml.replace("""
                        - marshal:
                            json: {}
                        - toD:
                """, """
                        - log: "ticket ${body[ticketId]}"
                        - setVariable:
                            name: ticketId
                            simple: ${body[ticketId]}
                        - marshal:
                            json: {}
                        - toD:
                """).replace("${body[ticketId]}.json", "${variable.ticketId}.json"))).isEmpty();
    }

    @Test
    public void testAFileWriteOfDataSaysToReadTheFieldsBeforeTheMarshal() {
        // the file name reads a field of the data: after the marshal it would read text
        String yaml = """
                - route:
                    id: classify
                    from:
                      uri: file:tickets
                      steps:
                        - unmarshal:
                            json: {}
                        - toD:
                            uri: file:classified?fileName=${body[ticketId]}.json
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("toD: file needs the body as");
            assertThat(m).contains("add marshal: json before this step - and the uri of toD reads ${body[ticketId]},"
                                   + " which is text after the marshal: read it before the marshal into a variable"
                                   + " (setVariable with name ticketId and simple ${body[ticketId]}) and use"
                                   + " ${variable.ticketId} here");
        });
        // no field read in the step: the fields the steps after it read
        assertThat(lines(yaml.replace("?fileName=${body[ticketId]}.json", ""))).singleElement()
                .satisfies(m -> assertThat(m).contains("add marshal: json before this step (read the fields you still"
                                                       + " need, such as for a file name or a log, before the marshal"));
    }

    /**
     * r28 of the local-model benchmark, route-enrich-and-dedupe step 3: the marshal wrote the JSON text into a variable
     * (variableReceive), so the body was still the order Map at the wireTap. Told to add marshal: json before the step,
     * which it had, the model sent the same lines 11 times: the variable is what to send.
     */
    @Test
    public void testAMarshalIntoAVariableBeforeAWireTapOfTheBody() {
        String yaml = """
                - route:
                    id: incoming-orders
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json:
                              library: Jackson
                        - setVariable:
                            name: orderId
                            expression:
                              simple:
                                expression: "${body[orderId]}"
                        - marshal:
                            json:
                              library: Jackson
                            variableReceive: orderJson
                        - wireTap:
                            uri: "file:audit?fileName=${variable.orderId}.json"
                """;
        assertThat(lines(yaml)).singleElement().asString()
                .startsWith("Line 19: ")
                .endsWith("route incoming-orders: wireTap: file needs the body as text, bytes, a stream or a file, but"
                          + " the body here is parsed data (a Map or a List), not text - unmarshal: json turns the text"
                          + " into data: the marshal wrote the text into the variable orderJson (variableReceive:"
                          + " orderJson), and the body is still the data: send that variable with variableSend: orderJson"
                          + " on this wireTap, or leave out variableReceive so that the marshal writes the body");
        // the variable sent: valid
        assertThat(lines(yaml.replace("""
                            uri: "file:audit?fileName=${variable.orderId}.json"
                """, """
                            uri: "file:audit?fileName=${variable.orderId}.json"
                            variableSend: orderJson
                """))).isEmpty();
    }

    @Test
    public void testAWireTapOrAnEnrichOfDataToAFile() {
        // what the benchmark wrote (r22): the order Map is tapped to a file
        String yaml = """
                - route:
                    id: dedupe
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - wireTap:
                            uri: file:audit?fileName=${body[orderId]}.json
                        - log: "order ${body[orderId]}"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 9: ");
            assertThat(m).contains("route dedupe: wireTap: file needs the body as");
            assertThat(m).contains("add marshal: json before this step");
        });
        // with variableSend the variable is sent
        assertThat(lines(yaml.replace("""
                            uri: file:audit?fileName=${body[orderId]}.json
                """, """
                            uri: file:audit?fileName=${body[orderId]}.json
                            variableSend: audit
                """))).isEmpty();
        // an enrich sends the body to the endpoint too
        assertThat(lines(yaml.replace("""
                        - wireTap:
                            uri: file:audit?fileName=${body[orderId]}.json
                """, """
                        - enrich:
                            constant: file:audit
                """))).singleElement().satisfies(m -> assertThat(m).contains("enrich: file needs the body as"));
    }

    @Test
    public void testAnUnmarshalOfDataThatIsParsedAlready() {
        // what the benchmark wrote (r22): the order was unmarshalled, and is unmarshalled again
        String yaml = """
                - route:
                    id: dedupe
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                        - setHeader:
                            name: orderId
                            simple: ${body[orderId]}
                        - unmarshal:
                            json: {}
                        - to:
                            uri: file:out
                """;
        // one report: the unmarshal fails, and the to: after it is not run
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 12: ");
            assertThat(m).contains("route dedupe: unmarshal: json parses text");
            assertThat(m).contains("but the body here is parsed data (a Map or a List), not text");
            assertThat(m).contains("the body is data already, so leave this unmarshal out");
            assertThat(m).contains("unmarshal it with variableSend and variableReceive set to its name");
        });
        // a variable that holds data
        String variable = """
                - route:
                    id: dedupe
                    from:
                      uri: file:orders
                      steps:
                        - unmarshal:
                            json: {}
                            variableReceive: order
                        - unmarshal:
                            json: {}
                            variableSend: order
                            variableReceive: order
                """;
        assertThat(lines(variable)).singleElement().satisfies(m -> {
            assertThat(m).contains("but the variable order holds parsed data (a Map or a List), not text");
            assertThat(m).contains("${variable.order[name]}");
        });
        // the text of the file is in the body still: that unmarshal is right
        assertThat(lines(variable.replace("variableSend: order", "variableSend: other"))).isEmpty();
    }

    @Test
    public void testAFieldReadOnTheFileAPollEnrichGives() {
        // r24 enrich step 2: with no variableReceive the polled customer file is the body, read as if it were parsed
        String yaml = """
                - route:
                    id: enrich
                    from:
                      uri: direct:enrich
                      steps:
                        - pollEnrich:
                            expression:
                              simple:
                                expression: "file:customers?fileName=${header.customer}.json&noop=true"
                            timeout: 5000
                        - log:
                            message: "Customer ${body[name]}"
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).contains("route enrich: ");
            assertThat(m).contains("${body[name]}");
            assertThat(m).contains("the body here is the file as it was read (a GenericFile)");
            assertThat(m).contains("pollEnrich: file:customers gives it");
        });
        // what the file has, and the file once unmarshalled
        assertThat(lines(yaml.replace("${body[name]}", "${body.fileName}"))).isEmpty();
        assertThat(lines(yaml.replace("""
                        - log:
                """, """
                        - unmarshal:
                            json: {}
                        - log:
                """))).isEmpty();
        // an aggregation strategy merges the reply with the message: nothing is known after it
        assertThat(lines(yaml.replace("timeout: 5000",
                "timeout: 5000\n            aggregationStrategy: \"#mergeCustomer\""))).isEmpty();
    }

    @Test
    public void testAFieldReadOnAVariableThatHoldsTheFile() {
        // what the benchmark wrote (r22): the customer file is polled into a variable, and read as if it were parsed
        String yaml = """
                - route:
                    id: enrich
                    from:
                      uri: direct:enrich
                      steps:
                        - pollEnrich:
                            constant: file:customers?fileName=C-482.json&noop=true
                            variableReceive: customer
                            timeout: 1000
                        - setHeader:
                            name: customerName
                            simple: ${variable.customer[name]}
                """;
        assertThat(lines(yaml)).singleElement().satisfies(m -> {
            assertThat(m).startsWith("Line 11: ");
            assertThat(m).contains("route enrich: simple reads a field of the variable customer"
                                   + " (${variable.customer[name]})");
            assertThat(m).contains("the variable holds the file as it was read (a GenericFile)");
            assertThat(m).contains("pollEnrich: file:customers gives it");
            assertThat(m).contains("unmarshal: {json: {}, variableSend: customer, variableReceive: customer}");
        });
        // the .name form, and in a log message
        assertThat(lines(yaml.replace("${variable.customer[name]}", "${variable.customer.name}"))).hasSize(1);
        assertThat(lines(yaml.replace("""
                        - setHeader:
                            name: customerName
                            simple: ${variable.customer[name]}
                """, """
                        - log: "customer ${variables.customer.name}"
                """))).singleElement()
                .satisfies(m -> assertThat(m).contains("(${variables.customer.name})"));
        // what the file has, the variable itself, and the variable once unmarshalled
        assertThat(lines(yaml.replace("${variable.customer[name]}", "${variable.customer.fileName}"))).isEmpty();
        assertThat(lines(yaml.replace("${variable.customer[name]}", "${variable.customer}"))).isEmpty();
        assertThat(lines(yaml.replace("""
                        - setHeader:
                """, """
                        - unmarshal:
                            json: {}
                            variableSend: customer
                            variableReceive: customer
                        - setHeader:
                """))).isEmpty();
        // a bean may set any variable: nothing is known after it
        assertThat(lines(yaml.replace("""
                        - setHeader:
                """, """
                        - bean:
                            ref: customers
                        - setHeader:
                """))).isEmpty();
        // a setVariable of the file body is the file too
        String copied = """
                - route:
                    id: copy
                    from:
                      uri: file:customers
                      steps:
                        - setVariable:
                            name: customer
                            simple: ${body}
                        - setBody:
                            constant: done
                        - setHeader:
                            name: customerName
                            simple: ${variable.customer[name]}
                """;
        assertThat(lines(copied)).singleElement()
                .satisfies(m -> assertThat(m).contains("simple reads a field of the variable customer"));
    }

    /**
     * The order files in orders/ and the customer files in customers/: the facts the AI tools read beside the route.
     */
    private static final ProjectFacts ORDER_AND_CUSTOMER_FILES = new ProjectFacts(
            Set.of(), Map.of(), null, Map.of(), Map.of(), Map.of(), Set.of(),
            Map.of("dir:orders", ORDER_FILES.jsonFields().get("dir:orders"),
                    "dir:customers", new ProjectFacts.JsonFields(
                            "the files in customers/", Set.of("id", "name", "tier"), Map.of(), false, null)));

    /** The orders, each enriched with its customer file by a pollEnrich, then the steps given (from column 0). */
    private static String enriched(String steps) {
        return orders("""
                - pollEnrich:
                    expression:
                      simple:
                        expression: "file:customers?fileName=${body[customer]}.json&noop=true"
                    timeout: 5000
                """ + steps);
    }

    @Test
    public void testAFieldOfTheBodyAPollEnrichReplaced() {
        // r25 enrich step 2: told to add unmarshal: json for ${body[orderId]}, a field of the order the pollEnrich had
        // replaced, two runs lost the order and failed
        String yaml = enriched("- log: \"Order ${body[orderId]} for ${body[name]} (${body[tier]})\"\n");
        assertThat(lines(yaml, ORDER_AND_CUSTOMER_FILES)).singleElement().satisfies(m -> {
            assertThat(m).contains("route orders: the log message reads a field of the body (${body[orderId]}), but the"
                                   + " body here is the file as it was read (a GenericFile), not parsed data -"
                                   + " pollEnrich: file:customers gives it: the pollEnrich replaced the body, and orderId"
                                   + " is a field of the body before it (the files in orders/). To keep that body, add"
                                   + " variableReceive: customer to the pollEnrich, so the file goes into the variable"
                                   + " customer, then parse it in place with unmarshal: {json: {}, variableSend:"
                                   + " customer, variableReceive: customer} after the pollEnrich, and read its fields as"
                                   + " ${variable.customer[name]}");
            assertThat(m).doesNotContain("add unmarshal: json before this step");
        });
        // the read of the order is the one reported, wherever it is in the message
        assertThat(lines(enriched("- log: \"Customer ${body[name]} for order ${body[orderId]}\"\n"),
                ORDER_AND_CUSTOMER_FILES)).singleElement().asString()
                .contains("reads a field of the body (${body[orderId]})")
                .contains("add variableReceive: customer to the pollEnrich");
        // without the customer files the order still has the field
        assertThat(lines(yaml, ORDER_FILES)).singleElement().asString()
                .contains("orderId is a field of the body before it (the files in orders/)")
                .contains("${variable.customer[name]}");
        // a field of the customer only: the file is what the step means to read
        assertThat(lines(enriched("- log: \"Customer ${body[name]}\"\n"), ORDER_AND_CUSTOMER_FILES)).singleElement()
                .asString().contains("add unmarshal: json before this step to read its fields")
                .doesNotContain("variableReceive");
        // what the file has itself is read on the file, even when the order has a field of that name
        ProjectFacts named = new ProjectFacts(
                Set.of(), Map.of(), null, Map.of(), Map.of(), Map.of(), Set.of(),
                Map.of("dir:orders", new ProjectFacts.JsonFields(
                        "the files in orders/", Set.of("orderId", "customer", "fileName"), Map.of(), false, null)));
        assertThat(lines(enriched("- log: \"Customer file ${body.fileName}\"\n"), named)).isEmpty();
        // nothing known of the fields: both ways
        assertThat(lines(yaml)).singleElement().asString()
                .contains("pollEnrich: file:customers gives it: to read the file, add unmarshal: json before this step;"
                          + " if orderId is a field of the body before the pollEnrich, keep that body instead: add"
                          + " variableReceive: customer to the pollEnrich");
        // the reference: the customer in a variable, parsed in place
        assertThat(lines(enriched("""
                - unmarshal:
                    json: {}
                    variableSend: customer
                    variableReceive: customer
                - log: "Order ${body[orderId]} for ${variable.customer[name]} (${variable.customer[tier]})"
                """).replace("timeout: 5000", "timeout: 5000\n            variableReceive: customer"),
                ORDER_AND_CUSTOMER_FILES)).isEmpty();
    }

    @Test
    public void testAFieldOfTheBodyAPollEnrichReplacedAfterTheFileIsParsed() {
        // the customer file parsed in the body, and the order id read on it: the same fix, with the unmarshal in place
        String yaml = enriched("""
                - unmarshal:
                    json: {}
                - log: "Order ${body[orderId]} for ${body[name]} (${body[tier]})"
                """);
        assertThat(lines(yaml, ORDER_AND_CUSTOMER_FILES)).singleElement().satisfies(m -> {
            assertThat(m).contains("simple reads ${body[orderId]}, but the data here has no field orderId (the fields of"
                                   + " the files in customers/: id, name, tier)");
            assertThat(m).contains("the pollEnrich replaced the body, and orderId is a field of the body before it (the"
                                   + " files in orders/). To keep that body, add variableReceive: customer to the"
                                   + " pollEnrich, and write the unmarshal after it as unmarshal: {json: {},"
                                   + " variableSend: customer, variableReceive: customer}, which parses the variable in"
                                   + " place; then read its fields as ${variable.customer[name]}");
        });
        // a field neither has: the fields of the customer files
        assertThat(lines(yaml.replace("${body[orderId]}", "${body[orderNo]}"), ORDER_AND_CUSTOMER_FILES)).singleElement()
                .asString().contains("has no field orderNo").contains("read one of those");
        // the fields of the customer are fine
        assertThat(lines(yaml.replace("${body[orderId]}", "${body[id]}"), ORDER_AND_CUSTOMER_FILES)).isEmpty();
    }

    @Test
    public void testAFieldOfTheFileAPollEnrichPutInAVariable() {
        // r25 enrich step 2: ${body[name]} after a pollEnrich with variableReceive, told to read one of the fields of
        // the order; the customer is in the variable
        String yaml = enriched("- log: \"Order ${body[orderId]} for ${body[name]} (${body[tier]})\"\n")
                .replace("timeout: 5000", "timeout: 5000\n            variableReceive: customer");
        assertThat(lines(yaml, ORDER_AND_CUSTOMER_FILES)).singleElement().satisfies(m -> {
            assertThat(m).contains("simple reads ${body[name]}, but the data here has no field name (the fields of the"
                                   + " files in orders/: country, customer, lines, orderId, status)");
            assertThat(m).contains("name is a field of the file in the variable customer (pollEnrich: file:customers"
                                   + " gives it), not of the body: parse the variable in place with unmarshal: {json:"
                                   + " {}, variableSend: customer, variableReceive: customer} before this step, and"
                                   + " read ${variable.customer[name]}");
            assertThat(m).doesNotContain("read one of those");
        });
        // once parsed in place, the variable has the field
        assertThat(lines(yaml.replace("        - log:", "        - unmarshal:\n            json: {}\n"
                                                        + "            variableSend: customer\n"
                                                        + "            variableReceive: customer\n        - log:"),
                ORDER_AND_CUSTOMER_FILES)).singleElement().asString()
                .endsWith("name is a field of the variable customer, not of the body: read ${variable.customer[name]}");
        // without the customer files: the fields of the order
        assertThat(lines(yaml, ORDER_FILES)).singleElement().asString().contains("read one of those");
    }
}
