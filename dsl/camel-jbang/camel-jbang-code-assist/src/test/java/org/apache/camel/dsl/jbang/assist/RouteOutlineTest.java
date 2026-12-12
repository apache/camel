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
import org.apache.camel.dsl.jbang.assist.RouteOutline.NodeEntry;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The outline of a route file, with the line each route and step ends on for folding (CAMEL-28276).
 */
class RouteOutlineTest {

    private static CamelCatalog catalog;

    @BeforeAll
    static void loadCatalog() {
        catalog = new DefaultCamelCatalog();
    }

    /** Each node as type@first-last, the lines from 0. */
    private static List<String> lines(String fileName, String content) {
        return RouteOutline.of("/p/" + fileName, fileName, content, null, catalog).stream()
                .map(n -> n.type() + "@" + n.lineIndex() + "-" + n.endLine())
                .toList();
    }

    @Test
    void aYamlNodeEndsWithTheLinesIndentedUnderIt() {
        assertThat(lines("orders.camel.yaml", """
                - route:
                    id: orders
                    from:
                      uri: timer:tick
                      steps:
                        - choice:
                            when:
                              - simple: "${body} > 5"
                                steps:
                                  - to:
                                      uri: log:big
                                      parameters:
                                        showAll: true
                            otherwise:
                              steps:
                                - log: small
                        - to: log:done
                """)).containsExactly(
                "route@2-16",
                "choice@5-15",
                "when@7-12",
                // the to written as a block goes to its uri, and folds from the - to: line
                "to@10-12",
                "otherwise@13-15",
                "log@15-15",
                "to@16-16");
    }

    @Test
    void anXmlNodeEndsOnItsEndTag() {
        assertThat(lines("routes.xml", """
                <routes xmlns="http://camel.apache.org/schema/xml-io">
                    <route id="orders">
                        <from uri="timer:tick"/>
                        <choice>
                            <when>
                                <simple>${body} &gt; 5</simple>
                                <to uri="log:big"/>
                            </when>
                            <otherwise>
                                <log message="small"/>
                            </otherwise>
                        </choice>
                        <to uri="log:done"/>
                    </route>
                </routes>
                """)).containsExactly(
                // the route ends with </route>
                "route@2-13",
                "choice@3-11",
                "when@4-7",
                "to@6-6",
                "otherwise@8-10",
                "log@9-9",
                "to@12-12");
    }

    @Test
    void aJavaNodeEndsBeforeTheNextNodeThatIsNotUnderIt() {
        assertThat(lines("OrderRoute.java", """
                import org.apache.camel.builder.RouteBuilder;

                public class OrderRoute extends RouteBuilder {
                    @Override
                    public void configure() throws Exception {
                        from("timer:tick").routeId("orders")
                            .choice()
                                .when(simple("${body} > 5"))
                                    .to("log:big")
                                .otherwise()
                                    .log("small")
                            .end()
                            .to("log:done");
                    }
                }
                """)).containsExactly(
                "route@5-12",
                // the choice keeps its .end()
                "choice@6-11",
                "when@7-8",
                "to@8-8",
                "otherwise@9-11",
                "log@10-10",
                "to@12-12");
    }

    @Test
    void aNodeOfOneLineIsNotFoldable() {
        List<NodeEntry> nodes = RouteOutline.of("/p/r.camel.yaml", "r.camel.yaml", """
                - from:
                    uri: timer:tick
                    steps:
                      - to: log:out
                """, null, catalog);
        assertThat(nodes).hasSize(2);
        assertThat(nodes.get(0).foldable()).isTrue();
        assertThat(nodes.get(1).foldable()).isFalse();
        assertThat(nodes.get(1).filePath()).isEqualTo("/p/r.camel.yaml");
    }

    @Test
    void otherFilesHaveNoOutline() {
        assertThat(RouteOutline.of("/p/application.properties", "application.properties", "a=b", null, catalog))
                .isEmpty();
        assertThat(RouteOutline.of("/p/Util.java", "Util.java", "public class Util {}", null, catalog)).isEmpty();
        assertThat(RouteOutline.of("/p/r.camel.yaml", null, "- from: x", null, catalog)).isEmpty();
    }

    @Test
    void anXmlFileBeingEditedStillHasItsNodes() {
        // not well-formed: no end tags are known, so the nodes end as the nodes of a Java route do
        assertThat(ModelRouteNodeScanner.xmlEndLines("<routes><route>")).isEmpty();
    }
}
