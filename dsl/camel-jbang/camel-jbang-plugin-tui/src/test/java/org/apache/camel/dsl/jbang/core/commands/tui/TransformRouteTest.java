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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransformRouteTest {

    private static final List<TransformRun.Step> STEPS = List.of(
            new TransformRun.Step("unmarshal", "json"),
            new TransformRun.Step("groovy", "body.collect { [item: it.sku] }"),
            new TransformRun.Step("marshal", "jacksonXml prettyPrint=true"));

    private static final String YAML = """
            - route:
                id: orders
                from:
                  uri: timer:orders
                  steps:
                    - setBody:
                        expression:
                          constant:
                            expression: "[]"
                    - log:
                        message: "${body}"
            """;

    @TempDir
    Path dir;

    @Test
    void theStepsAreWrittenInTheDslOfTheRouteFile() {
        assertThat(TransformRoute.stepLines(STEPS, "yaml")).containsExactly(
                "- unmarshal:",
                "    json: {}",
                "- setBody:",
                "    expression:",
                "      groovy:",
                "        expression: \"body.collect { [item: it.sku] }\"",
                "- marshal:",
                "    jacksonXml:",
                "      prettyPrint: true");
        assertThat(TransformRoute.stepLines(STEPS, "xml")).containsExactly(
                "<unmarshal>",
                "    <json/>",
                "</unmarshal>",
                "<setBody>",
                "    <groovy>body.collect { [item: it.sku] }</groovy>",
                "</setBody>",
                "<marshal>",
                "    <jacksonXml prettyPrint=\"true\"/>",
                "</marshal>");
        assertThat(String.join("\n", TransformRoute.stepLines(STEPS, "java")))
                .startsWith(".unmarshal(dataFormat().json()")
                .contains(".setBody(expression().groovy(\"body.collect { [item: it.sku] }\").end())",
                        ".marshal(dataFormat().jacksonXml()", ".prettyPrint(\"true\")")
                .doesNotEndWith(";");
    }

    @Test
    void aDataFormatOptionThatDoesNotExistIsNotWritten() {
        List<TransformRun.Step> steps = List.of(new TransformRun.Step("unmarshal", "csv noSuchOption=true"));

        assertThatThrownBy(() -> TransformRoute.stepLines(steps, "yaml"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("noSuchOption");
    }

    @Test
    void theStepsArePlacedBeforeTheStepOfTheMessageWithItsIndentation() throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), YAML);
        TransformRoute.Place place = new TransformRoute.Place(
                "file:orders.camel.yaml:10", "orders", "log1", false,
                dir.toString());

        TransformRoute.Change change = TransformRoute.change(place, STEPS);

        assertThat(change.file()).isEqualTo(dir.resolve("orders.camel.yaml"));
        assertThat(change.count()).isEqualTo(3);
        assertThat(change.before()).isEqualTo(YAML);
        assertThat(change.after()).contains("""
                                expression: "[]"
                        - unmarshal:
                            json: {}
                        - setBody:
                            expression:
                              groovy:
                                expression: "body.collect { [item: it.sku] }"
                        - marshal:
                            jacksonXml:
                              prettyPrint: true
                        - log:
                            message: "${body}"
                """);
        // the file is not written: that is for the user to confirm
        assertThat(Files.readString(dir.resolve("orders.camel.yaml"))).isEqualTo(YAML);
    }

    @Test
    void xmlAndJavaRoutesGetTheStepsInTheirOwnDsl() throws Exception {
        Files.writeString(dir.resolve("orders.camel.xml"), """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route id="orders">
                        <from uri="timer:orders"/>
                        <log message="${body}"/>
                    </route>
                </routes>
                """);
        String xml = TransformRoute.change(
                new TransformRoute.Place("orders.camel.xml:4", "orders", "log1", false, dir.toString()), STEPS).after();
        assertThat(xml).contains("""
                        <from uri="timer:orders"/>
                        <unmarshal>
                            <json/>
                        </unmarshal>
                """, """
                        </marshal>
                        <log message="${body}"/>
                """);

        Files.writeString(dir.resolve("Orders.java"), """
                public class Orders extends RouteBuilder {
                    public void configure() {
                        from("timer:orders")
                            .log("${body}");
                    }
                }
                """);
        // a Java route is located by its class name
        String java = TransformRoute.change(
                new TransformRoute.Place("Orders:4", "orders", "log1", false, dir.toString()), STEPS).after();
        assertThat(java).contains("""
                        from("timer:orders")
                            .unmarshal(dataFormat().json()
                """, """
                            .log("${body}");
                """);
    }

    @Test
    void whereTheStepsCannotGoSaysWhy() throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), YAML);

        assertThatThrownBy(() -> TransformRoute.change(
                new TransformRoute.Place("orders.camel.yaml:4", "orders", "from1", true, dir.toString()), STEPS))
                .hasMessageContaining("at the from of the route");
        // line 5 is steps:, no step
        assertThatThrownBy(() -> TransformRoute.change(
                new TransformRoute.Place("orders.camel.yaml:5", "orders", "x", false, dir.toString()), STEPS))
                .hasMessageContaining("Line 5 of orders.camel.yaml is no start of a step");
        assertThatThrownBy(() -> TransformRoute.change(
                new TransformRoute.Place("orders.camel.yaml:99", "orders", "x", false, dir.toString()), STEPS))
                .hasMessageContaining("has no line 99");
        assertThatThrownBy(() -> TransformRoute.change(
                new TransformRoute.Place("other.camel.yaml:3", "orders", "x", false, dir.toString()), STEPS))
                .hasMessageContaining("Cannot find other.camel.yaml");
        assertThatThrownBy(() -> TransformRoute.change(
                new TransformRoute.Place(null, "orders", "log1", false, dir.toString()), STEPS))
                .hasMessageContaining("does not say where log1 is");
    }

    @Test
    void aLocationIsAFileAndALine() {
        TransformRoute.Place place = new TransformRoute.Place("file:orders.camel.yaml:12", "r", "n", false, null);
        assertThat(place.fileName()).isEqualTo("orders.camel.yaml");
        assertThat(place.line()).isEqualTo(12);
        place = new TransformRoute.Place("classpath:routes/a.xml", "r", "n", false, null);
        assertThat(place.fileName()).isEqualTo("routes/a.xml");
        assertThat(place.line()).isEqualTo(-1);
    }
}
