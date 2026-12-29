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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectArtifactsTest {

    private final CamelCatalog catalog = new DefaultCamelCatalog(true);

    @TempDir
    Path dir;

    @Test
    void yaml() throws Exception {
        Files.writeString(dir.resolve("orders.camel.yaml"), """
                - route:
                    from:
                      uri: kafka:orders
                      steps:
                        - unmarshal:
                            json:
                              library: Gson
                        - setBody:
                            jq:
                              expression: .id
                        - setHeader:
                            name: groovy
                            simple: "the jsonpath: ${body}"
                        - to:
                            uri: aws2-s3:bucket
                """);

        assertThat(of()).contains("camel-kafka", "camel-gson", "camel-jq", "camel-aws2-s3", "camel-yaml-dsl")
                .doesNotContain("camel-jackson", "camel-groovy", "camel-jsonpath");
    }

    @Test
    void xml() throws Exception {
        Files.writeString(dir.resolve("orders.camel.xml"), """
                <routes>
                  <route>
                    <from uri="ftp:server/orders"/>
                    <unmarshal><json/></unmarshal>
                    <filter><xpath>/order</xpath><to uri="log:a"/></filter>
                  </route>
                </routes>
                """);

        // the sources do not tell the Jackson line
        assertThat(of()).contains("camel-ftp", "camel-jackson", "camel-jackson3", "camel-xpath", "camel-log",
                "camel-xml-io-dsl").doesNotContain("camel-gson");
    }

    @Test
    void java() throws Exception {
        Files.writeString(dir.resolve("Orders.java"), """
                //DEPS org.apache.camel:camel-sql:4.18.2
                //DEPS camel:mail
                import org.apache.camel.builder.RouteBuilder;

                public class Orders extends RouteBuilder {
                    public void configure() {
                        from("timer:tick").transform().jsonpath("$.id").marshal().csv().to("file:out");
                    }
                }
                """);

        assertThat(of()).contains("camel-timer", "camel-jsonpath", "camel-csv", "camel-file", "camel-sql", "camel-mail");
    }

    @Test
    void aComponentThatTheCatalogDoesNotHave() throws Exception {
        Files.writeString(dir.resolve("chat.camel.yaml"), """
                - from:
                    uri: irc:server/chat
                    steps:
                      - log: hello
                """);

        assertThat(of()).contains("camel-irc");
    }

    @Test
    void dependenciesOfApplicationProperties() throws Exception {
        Files.writeString(dir.resolve("application.properties"),
                "camel.jbang.dependencies=camel:splunk,org.apache.camel:camel-kafka:4.18.2,com.foo:camel-bar:1.0\n");

        assertThat(of()).containsExactly("camel-kafka", "camel-splunk");
    }

    @Test
    void nothingInAnEmptyDirectory() {
        assertThat(of()).isEmpty();
    }

    @Test
    void artifactOfTheRuntimes() {
        assertThat(ProjectArtifacts.artifactOf("org.apache.camel:camel-kafka")).isEqualTo("camel-kafka");
        assertThat(ProjectArtifacts.artifactOf("org.apache.camel.springboot:camel-kafka-starter")).isEqualTo("camel-kafka");
        assertThat(ProjectArtifacts.artifactOf("org.apache.camel.springboot:camel-spring-boot-starter"))
                .isEqualTo("camel-spring-boot");
        assertThat(ProjectArtifacts.artifactOf("org.apache.camel.quarkus:camel-quarkus-kafka")).isEqualTo("camel-kafka");
    }

    private Set<String> of() {
        return ProjectArtifacts.of(dir, catalog);
    }
}
