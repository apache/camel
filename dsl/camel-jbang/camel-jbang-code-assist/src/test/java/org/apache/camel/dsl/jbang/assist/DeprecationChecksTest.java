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
package org.apache.camel.dsl.jbang.assist;

import java.util.List;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DeprecationChecksTest {

    private static final String FORCE_WRITES_DEPRECATED = "the option forceWrites of file is deprecated: "
                                                          + "This option has had no effect since Camel 2.20 and will be removed in a future release.";

    private static CamelCatalog catalog;

    @BeforeAll
    static void loadCatalog() {
        catalog = new DefaultCamelCatalog();
    }

    private static List<String> notes(String file, String content) {
        return DeprecationChecks.notes(file, content, catalog, null);
    }

    private static String java(String configure) {
        return """
                import org.apache.camel.builder.RouteBuilder;

                public class MyRoute extends RouteBuilder {
                    @Override
                    public void configure() throws Exception {
                %s
                    }
                }
                """.formatted(configure);
    }

    @Test
    void aRouteWithNothingDeprecatedHasNoNotes() {
        assertThat(notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - split:
                            simple: "${body}"
                            steps:
                              - to: log:out
                """)).isEmpty();
        assertThat(notes("MyRoute.java", java("""
                        from("timer:tick").to("log:out");
                """))).isEmpty();
    }

    @Test
    void aDeprecatedComponentInYaml() {
        List<String> notes = notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: paho:mytopic
                """);
        assertThat(notes).containsExactly("Line 5: the paho component is deprecated");
    }

    @Test
    void aDeprecatedEndpointOptionUnderParametersIsOnItsOwnLine() {
        List<String> notes = notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to:
                            uri: file:outbox
                            parameters:
                              fileName: out.txt
                              forceWrites: true
                """);
        assertThat(notes).containsExactly("Line 9: " + FORCE_WRITES_DEPRECATED);
    }

    @Test
    void aDeprecatedEndpointOptionInTheUriHasItsNote() {
        List<String> notes = notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: "kafka:orders?queueBufferingMaxMessages=10"
                """);
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0)).startsWith("Line 5: the option queueBufferingMaxMessages of kafka is deprecated");
    }

    @Test
    void aDeprecatedEndpointOptionInAUriInSingleQuotesHasItsNote() {
        // CAMEL-28477: a uri in single quotes is read as well
        List<String> notes = notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: 'kafka:orders?queueBufferingMaxMessages=10'
                """);
        assertThat(notes).hasSize(1);
        assertThat(notes.get(0)).startsWith("Line 5: the option queueBufferingMaxMessages of kafka is deprecated");
    }

    @Test
    void aDeprecatedEipOptionInYaml() {
        List<String> notes = notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - split:
                            parallelAggregate: true
                            simple: "${body}"
                            steps:
                              - to: log:out
                """);
        assertThat(notes).containsExactly("Line 6: the option parallelAggregate of split is deprecated");
    }

    @Test
    void anOptionOfAnEndpointIsNotTakenForOneOfTheEip() {
        // parallelAggregate under parameters: is an endpoint option (unknown there), not the one of split
        assertThat(notes("route.camel.yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to:
                            uri: log:out
                            parameters:
                              parallelAggregate: true
                """)).isEmpty();
    }

    @Test
    void deprecatedPartsOfAJavaRoute() {
        List<String> notes = notes("MyRoute.java", java("""
                        from("timer:tick")
                            .split(body()).parallelAggregate()
                                .to("file:outbox?forceWrites=true")
                            .end()
                            .to("paho:mytopic");
                """));
        assertThat(notes).containsExactly(
                "Line 7: the option parallelAggregate of split is deprecated",
                "Line 8: " + FORCE_WRITES_DEPRECATED,
                "Line 10: the paho component is deprecated");
    }

    @Test
    void deprecatedPartsOfAnXmlRoute() {
        List<String> notes = notes("routes.xml", """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route>
                        <from uri="timer:tick"/>
                        <multicast parallelAggregate="true">
                            <to uri="file:outbox?forceWrites=true"/>
                            <to uri="log:out"/>
                        </multicast>
                    </route>
                </routes>
                """);
        assertThat(notes).containsExactly(
                "Line 4: the option parallelAggregate of multicast is deprecated",
                "Line 5: " + FORCE_WRITES_DEPRECATED);
    }

    @Test
    void eachNoteHasTheRangeOfWhatIsDeprecated() {
        String route = """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: paho:mytopic
                        - split:
                            parallelAggregate: true
                            simple: "${body}"
                """;
        String[] lines = route.split("\n");
        List<Diagnostic> diagnostics = DeprecationChecks.diagnostics("route.camel.yaml", route, catalog, null);
        assertThat(diagnostics).hasSize(2).allSatisfy(d -> {
            assertThat(d.severity()).isEqualTo(Diagnostic.Severity.INFO);
            assertThat(d.code()).isEqualTo(DeprecationChecks.CODE);
        });
        assertThat(diagnostics).extracting(d -> lines[d.line() - 1].substring(d.column() - 1, d.endColumn() - 1))
                .containsExactly("paho", "parallelAggregate");
    }

    @Test
    void otherFilesHaveNoNotes() {
        assertThat(notes("application.properties", "camel.main.name=x\n")).isEmpty();
        assertThat(notes("Foo.java", "public class Foo {}\n")).isEmpty();
    }
}
