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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import java.util.List;

import io.quarkiverse.mcp.server.ToolCallException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityScanToolsTest {

    private final SecurityScanTools tools = new SecurityScanTools();

    SecurityScanToolsTest() {
        tools.catalogService = new CatalogService();
    }

    @Test
    void nullRouteThrowsException() {
        assertThatThrownBy(() -> tools.camel_security_scan(null, null, null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("required");
    }

    @Test
    void blankRouteThrowsException() {
        assertThatThrownBy(() -> tools.camel_security_scan("  ", null, null, null, null, null))
                .isInstanceOf(ToolCallException.class);
    }

    @Test
    void cleanRouteProducesNoFindings() {
        String route = """
                - route:
                    from:
                      uri: timer:tick
                    steps:
                      - log: "Hello"
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.totalFindings()).isZero();
        assertThat(result.format()).isEqualTo("yaml");
    }

    @Test
    void detectsTrustAllCertificates() {
        String route = """
                - route:
                    from:
                      uri: https://api.example.com?trustAllCertificates=true
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("trustallcertificates")
                && f.category().equals("insecure:ssl"));
    }

    @Test
    void securityOptionMatchingIsAnchoredOnTokenBoundaries() {
        // startTls ends in the "tls" security option but is a different option; without a token-boundary check it was
        // reported as an insecure tls=false
        SecurityScanTools.SecurityScanResult falsePositive = tools.camel_security_scan("""
                - route:
                    from:
                      uri: smtp://mail.example.com?startTls=false
                """, "yaml", null, null, null, null);
        assertThat(falsePositive.findings()).noneMatch(f -> f.issue().contains("tls="));

        // a boundary-delimited tls=false is still detected
        SecurityScanTools.SecurityScanResult real = tools.camel_security_scan("""
                - route:
                    from:
                      uri: netty://host:9999?tls=false
                """, "yaml", null, null, null, null);
        assertThat(real.findings())
                .anyMatch(f -> f.issue().contains("tls=false") && f.category().equals("insecure:ssl"));
    }

    @Test
    void detectsNestedSimpleExpression() {
        // nested=true evaluates the result of the expression as another simple expression
        SecurityScanTools.SecurityScanResult nested = tools.camel_security_scan("""
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - setBody:
                            simple:
                              expression: "${header.template}"
                              nested: true
                """, "yaml", null, null, null, null);
        assertThat(nested.findings())
                .anyMatch(f -> f.issue().contains("nested=true") && f.category().equals("insecure:dev"));

        SecurityScanTools.SecurityScanResult notNested = tools.camel_security_scan("""
                - route:
                    from:
                      uri: direct:start
                      steps:
                        - setBody:
                            simple:
                              expression: "${header.template}"
                              nested: false
                        - setHeader:
                            name: isNested
                            constant: "unnested: true"
                """, "yaml", null, null, null, null);
        assertThat(notNested.findings()).noneMatch(f -> f.issue().contains("nested="));
    }

    @Test
    void detectsAllowJavaSerializedObject() {
        String route = """
                - route:
                    from:
                      uri: jms:queue:orders?allowJavaSerializedObject=true
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("allowjavaserializedobject")
                && f.category().equals("insecure:serialization")
                && f.severity().equals("critical"));
    }

    @Test
    void detectsTransferExceptionEnabled() {
        String route = """
                - route:
                    from:
                      uri: jetty:http://0.0.0.0:8080?transferException=true
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("transferexception"));
    }

    @Test
    void detectsPlainTextPasswordInUri() {
        String route = """
                - route:
                    from:
                      uri: kafka:topic?password=mysecret123&brokers=localhost
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.category().equals("secret")
                && f.severity().equals("critical")
                && f.issue().contains("password"));
    }

    @Test
    void doesNotFlagPlaceholderPassword() {
        String route = """
                - route:
                    from:
                      uri: kafka:topic?password={{kafka.password}}&brokers=localhost
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).noneMatch(f -> f.category().equals("secret")
                && f.issue().contains("password"));
    }

    @Test
    void detectsConnectionStringWithCredentials() {
        String route = """
                - route:
                    from:
                      uri: mongodb:myDb?connectionBean=#mongoClient
                    steps:
                      - setBody:
                          constant: "mongodb://admin:secret@host:27017/db"
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("Connection string with embedded credentials"));
    }

    @Test
    void detectsHttpInsteadOfHttps() {
        String route = """
                - route:
                    from:
                      uri: http://api.example.com/data
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("HTTP instead of HTTPS")
                && f.severity().equals("high"));
    }

    @Test
    void doesNotFlagHttpsAsInsecure() {
        String route = """
                - route:
                    from:
                      uri: https://api.example.com/data
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).noneMatch(f -> f.issue().contains("HTTP instead of HTTPS"));
    }

    @Test
    void detectsPlainFtp() {
        String route = """
                - route:
                    from:
                      uri: ftp://server/files
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("plain FTP"));
    }

    @Test
    void doesNotFlagSftp() {
        String route = """
                - route:
                    from:
                      uri: sftp://server/files
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).noneMatch(f -> f.issue().contains("plain FTP"));
    }

    @Test
    void detectsMissingHeaderFilterOnConsumer() {
        String route = """
                - route:
                    from:
                      uri: platform-http:/api/data
                    steps:
                      - log: "received"
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.category().equals("header-injection")
                && f.issue().contains("platform-http"));
    }

    @Test
    void headerFilterPresentSuppressesFinding() {
        String route = """
                - route:
                    from:
                      uri: platform-http:/api/data
                    steps:
                      - removeHeaders: "Camel*"
                      - log: "received"
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).noneMatch(f -> f.category().equals("header-injection"));
    }

    @Test
    void detectsExecComponent() {
        String route = """
                - route:
                    from:
                      uri: direct:run
                    steps:
                      - to: exec:ls
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.category().equals("command-injection")
                && f.severity().equals("critical"));
    }

    @Test
    void detectsSqlWithoutParameterizedQueries() {
        String route = """
                - route:
                    from:
                      uri: "sql:SELECT * FROM users WHERE name = ${body}"
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.category().equals("sql-injection"));
    }

    @Test
    void detectsFilePathTraversal() {
        String route = """
                - route:
                    from:
                      uri: "file:/data/${header.dir}"
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.category().equals("path-traversal"));
    }

    @Test
    void findingsAreSortedBySeverity() {
        String route = """
                - route:
                    from:
                      uri: http://api.example.com?password=secret&allowJavaSerializedObject=true
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).isNotEmpty();
        for (int i = 1; i < result.findings().size(); i++) {
            String prev = result.findings().get(i - 1).severity();
            String curr = result.findings().get(i).severity();
            assertThat(severityRank(prev))
                    .as("findings should be sorted by severity: %s before %s", prev, curr)
                    .isLessThanOrEqualTo(severityRank(curr));
        }
    }

    @Test
    void severityCountsAreAccurate() {
        String route = """
                - route:
                    from:
                      uri: http://api.example.com?password=secret&allowJavaSerializedObject=true
                    steps:
                      - to: exec:cmd
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.severityCounts().critical()).isGreaterThan(0);
        assertThat(result.totalFindings())
                .isEqualTo(result.severityCounts().critical() + result.severityCounts().high()
                           + result.severityCounts().medium() + result.severityCounts().low());
    }

    @Test
    void defaultFormatIsYaml() {
        String route = "from: timer:tick";
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, null, null, null, null, null);
        assertThat(result.format()).isEqualTo("yaml");
    }

    @Test
    void detectsUnencryptedSmtp() {
        String route = """
                - route:
                    from:
                      uri: smtp://mail.example.com
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.issue().contains("SMTP instead of SMTPS"));
    }

    @Test
    void detectsDevConsoleEnabled() {
        String route = """
                - route:
                    from:
                      uri: timer:tick?devConsoleEnabled=true
                """;

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings()).anyMatch(f -> f.category().equals("insecure:dev"));
    }

    @Test
    void lineNumbersAreCorrect() {
        String route = "line1\nline2\npassword=mysecret\nline4";

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .filteredOn(f -> f.category().equals("secret"))
                .isNotEmpty()
                .allMatch(f -> f.line() == 3);
    }

    @Test
    void detectsRawWrappedPasswordAsPlainTextSecret() {
        String route = "- route:\n    from:\n      uri: \"kafka:topic?password=RAW(mysecret123)\"";
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .anyMatch(f -> "secret".equals(f.category()) && f.issue().contains("password"));
    }

    @Test
    void doesNotFlagSecureOptionValuesAsInsecure() {
        String route = "- route:\n    from:\n      uri: \"https:endpoint?sslEndpointAlgorithm=HTTPS\"";
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .noneMatch(f -> f.issue().contains("sslendpointalgorithm"));
    }

    @Test
    void flagsSslEndpointAlgorithmDisabled() {
        // sslEndpointAlgorithm is the option with an empty insecureValue: the insecure case is the empty/none/false
        // value (no hostname verification), which SecurityUtils.isInsecureValue models. The scanner must flag it.
        String route = "- route:\n    from:\n      uri: \"https:endpoint?sslEndpointAlgorithm=none\"";
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .anyMatch(f -> f.issue().contains("sslendpointalgorithm") && "insecure:ssl".equals(f.category()));
    }

    @Test
    void doesNotFlagCompositeSchemeAsSql() {
        String route = "- route:\n    from:\n      uri: \"google-bigquery-sql:project:dataset.table\"";
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .noneMatch(f -> "sql-injection".equals(f.category()));
    }

    @Test
    void perConsumerHeaderFilterCheckDoesNotSuppressGlobally() {
        String route = """
                - route:
                    from:
                      uri: "platform-http:/api/a"
                    steps:
                      - removeHeaders:
                          pattern: "Camel*"
                      - to: "direct:a"
                - route:
                    from:
                      uri: "jetty:http://0.0.0.0:8080/api/b"
                    steps:
                      - to: "direct:b"
                """;
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .anyMatch(f -> "header-injection".equals(f.category())
                        && f.issue().contains("jetty"));
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case "critical" -> 0;
            case "high" -> 1;
            case "medium" -> 2;
            case "low" -> 3;
            default -> 4;
        };
    }

    @Test
    void anUnrelatedFalseNextToSslContextParametersIsNotAFinding() {
        // sslContextParameters names a bean: the route does use TLS
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan("""
                - route:
                    from:
                      uri: netty:tcp://localhost:9000?sslContextParameters=#ssl&reuseAddress=false
                """, "yaml", null, null, null, null);

        assertThat(result.findings()).noneMatch(f -> f.issue().contains("SSL/TLS may be disabled"));
    }

    @Test
    void theScanAloneHasNoComponentContext() {
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan("""
                - route:
                    from:
                      uri: kafka:orders
                """, "yaml", null, null, null, null);

        assertThat(result.securitySensitiveComponents()).isNull();
        assertThat(result.knownSecurityAdvisories()).isNull();
        assertThat(result.advisoriesNote()).isNull();
    }

    @Test
    void aProducerIsNotAConsumerWithoutAHeaderFilter() {
        // only the input of a route takes headers from outside
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: jetty:http://partner:8080/api
                        - toD:
                            uri: grpc
                            parameters:
                              host: partner
                              service: Ping
                """)).noneMatch(f -> f.category().equals("header-injection"));
        assertThat(scan("xml", """
                <route>
                  <from uri="timer:tick"/>
                  <to uri="jetty:http://partner:8080/api"/>
                </route>
                """)).noneMatch(f -> f.category().equals("header-injection"));
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("timer:tick")
                            .to("jetty:http://partner:8080/api");
                    }
                }
                """)).noneMatch(f -> f.category().equals("header-injection"));
    }

    @Test
    void aRestBlockIsNotAConsumerWithoutAHeaderFilter() {
        assertThat(scan("yaml", """
                - rest:
                    path: /orders
                    get:
                      - path: /{id}
                        to: direct:order
                """)).noneMatch(f -> f.category().equals("header-injection"));
    }

    @Test
    void aConsumerWithoutAHeaderFilterIsFoundInEveryDsl() {
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: platform-http
                      parameters:
                        path: /orders
                      steps:
                        - to: jetty:http://partner:8080/api
                """)).filteredOn(f -> f.category().equals("header-injection"))
                .singleElement().satisfies(f -> {
                    assertThat(f.issue()).contains("platform-http");
                    assertThat(f.line()).isEqualTo(3);
                });
        assertThat(scan("xml", """
                <routes>
                  <route>
                    <from uri="jetty:http://0.0.0.0:8080/api"/>
                    <to uri="direct:a"/>
                  </route>
                </routes>
                """)).filteredOn(f -> f.category().equals("header-injection"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(3));
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("jetty:http://0.0.0.0:8080/api")
                            .process(e -> e.getMessage().setBody("x"))
                            .to("direct:a");
                    }
                }
                """)).filteredOn(f -> f.category().equals("header-injection"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(3));
    }

    @Test
    void aHeaderFilterAfterAProducerOfAServerComponentCounts() {
        // the producer is not the start of the next route
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: platform-http:/orders
                      steps:
                        - to: grpc:partner:9000/Ping
                        - removeHeaders:
                            pattern: Camel*
                """)).noneMatch(f -> f.category().equals("header-injection"));
    }

    @Test
    void aFixedOrParameterizedQueryIsNotAnSqlInjection() {
        for (String query : new String[] {
                "select * from orders", "select * from orders where id = :#id", "delete from orders where id = :#${body.id}",
                "select * from orders where id in (:#in:${body.ids})" }) {
            assertThat(scan("yaml", """
                    - route:
                        from:
                          uri: direct:a
                          steps:
                            - to: "sql:%s"
                    """.formatted(query))).as(query).noneMatch(f -> f.category().equals("sql-injection"));
        }
    }

    @Test
    void aQueryBuiltFromTheMessageIsAnSqlInjection() {
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - toD:
                            uri: sql
                            parameters:
                              query: select * from orders where id = :#id and name = '${body}'
                """)).filteredOn(f -> f.category().equals("sql-injection"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(6));
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .toD("sql:select * from orders where name = '${body}'");
                    }
                }
                """)).anyMatch(f -> f.category().equals("sql-injection"));
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - enrich:
                            simple: "sql:select * from orders where name = '${body}'"
                """)).anyMatch(f -> f.category().equals("sql-injection"));
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .enrich().simple("sql:select * from orders where name = '${body}'");
                    }
                }
                """)).anyMatch(f -> f.category().equals("sql-injection"));
    }

    @Test
    void aLogMessageIsNotAFilePath() {
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - log: "Read file: ${header.CamelFileName}"
                """)).noneMatch(f -> f.category().equals("path-traversal"));
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a").log("Read file: ${header.CamelFileName}");
                    }
                }
                """)).noneMatch(f -> f.category().equals("path-traversal"));
    }

    @Test
    void aFileNameFromTheMessageIsAPathTraversal() {
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - to:
                            uri: file:out
                            parameters:
                              fileName: ${header.name}
                """)).filteredOn(f -> f.category().equals("path-traversal"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(6));
    }

    @Test
    void whatCannotBeReadAsARouteIsStillScannedAsText() {
        // a fragment, and XML that the XML DSL refuses: a false finding is better than a missed one
        assertThat(scan("java", ".to(\"sql:select * from t where a = '\" + a + \"'\")"))
                .anyMatch(f -> f.category().equals("sql-injection"));
        assertThat(scan("xml", """
                <route>
                  <from uri="jetty:http://0.0.0.0:8080/api"/>
                  <notAStep/>
                </route>
                """)).anyMatch(f -> f.category().equals("header-injection") && f.line() == 2);
        assertThat(scan("yaml", "from: jetty:http://0.0.0.0:8080/api\n  steps: ["))
                .anyMatch(f -> f.category().equals("header-injection"));
    }

    @Test
    void aStatementTheJavaParserDoesNotReadIsStillScannedAsText() {
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a").to("direct:b");
                        for (String port : ports()) {
                            from("jetty:http://0.0.0.0:" + port + "/api").to("direct:a");
                        }
                    }
                }
                """)).anyMatch(f -> f.category().equals("header-injection") && f.line() == 5);
    }

    @Test
    void whatAJavaRouteBuilderHasOutsideItsRoutesIsStillScannedAsText() {
        List<SecurityScanTools.Finding> findings = scan("java", """
                public class MyRoute extends RouteBuilder {
                    static final String PARTNER = "jetty:http://partner:8080/api";
                    public void configure() {
                        errorHandler(deadLetterChannel("file:dead?fileName=${header.name}"));
                        onException(Exception.class).to("file:failed?fileName=${header.name}");
                        from("direct:a").to(PARTNER);
                        api();
                    }
                    void api() {
                        from("jetty:http://0.0.0.0:8080/api").to("direct:a");
                    }
                }
                """);

        assertThat(findings).filteredOn(f -> f.category().equals("path-traversal"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(4, 5);
        // the constant on line 2 is the uri of a producer that was read
        assertThat(findings).filteredOn(f -> f.category().equals("header-injection"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(10);
    }

    @Test
    void aFindingIsReportedOnce() {
        // the uri is read, and its unknown argument is a part that was not read
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a").toF("sql:select * from t where a = '%s'", name());
                    }
                }
                """)).filteredOn(f -> f.category().equals("sql-injection")).hasSize(1);
        // the uri is on the line after the last step
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .toD(
                                "sql:select * from t where a = '${body}'");
                        from("direct:b")
                            .to(
                                "sql:select * from t");
                    }
                }
                """)).filteredOn(f -> f.category().equals("sql-injection"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(4));
    }

    @Test
    void theCodeOfAMultiLineLambdaIsStillScannedAsText() {
        // between two steps, and as the last step
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .process(e -> {
                                String id = e.getMessage().getBody(String.class);
                                template.sendBody("sql:select * from t where id = " + id, null);
                            })
                            .to("log:x");
                        from("direct:b")
                            .process(new Processor() {
                                public void process(Exchange e) {
                                    String id = e.getMessage().getBody(String.class);
                                    template.sendBody("sql:delete from t where id = " + id, null);
                                }
                            });
                    }
                }
                """)).filteredOn(f -> f.category().equals("sql-injection"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(6, 13);
    }

    @Test
    void theFixedUriOfAnEnrichIsReportedOnce() {
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a").pollEnrich("file:inbox?fileName=${header.name}");
                        from("direct:b").enrich("file:inbox?fileName=${header.name}");
                    }
                }
                """)).filteredOn(f -> f.category().equals("path-traversal"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(3, 4);
        assertThat(scan("xml", """
                <route>
                  <from uri="direct:a"/>
                  <pollEnrich>
                    <constant>file:inbox?fileName=${header.name}</constant>
                  </pollEnrich>
                </route>
                """)).filteredOn(f -> f.category().equals("path-traversal")).hasSize(1);
    }

    @Test
    void aValueOfTheRouteAuthorIsNotDataOfTheMessage() {
        // the code of the route is trusted, also when the parser does not know the value
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        fromF("file:%s", inputDir)
                            .toF("sql:select * from %s where id = :#id", Tables.ORDERS);
                        from("file:" + inputDir)
                            .to("sql:select * from " + Tables.ORDERS + " where id = :#id");
                    }
                }
                """)).noneMatch(f -> f.category().equals("path-traversal") || f.category().equals("sql-injection"));
    }

    @Test
    void whatAYamlSourceHasOutsideItsEndpointsIsStillScannedAsText() {
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - to:
                            uri: log:x
                            parameters:
                              marker: "sql:not a query"
                - templatedRoute:
                    routeTemplateRef: query
                    parameters:
                      - name: uri
                        value: "sql:select * from t where id = ${header.id}"
                - beans:
                    - name: mine
                      type: com.acme.Mine
                      properties:
                        target: "file:out?fileName=${header.name}"
                        script: |
                          a
                          "sql:select * from t where id = " + id
                """)).filteredOn(f -> f.category().endsWith("injection") || f.category().equals("path-traversal"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(13, 21, 18);
    }

    @Test
    void whatAnXmlSourceHasOutsideItsRoutesIsStillScannedAsText() {
        assertThat(scan("xml", """
                <camel>
                  <bean name="mine" type="com.acme.Mine">
                    <properties>
                      <property key="target" value="file:out?fileName=${header.name}"/>
                    </properties>
                  </bean>
                  <route>
                    <from uri="direct:a"/>
                    <to
                      uri="jetty:http://partner:8080/api"/>
                    <log message="Read file: ${header.CamelFileName}"/>
                  </route>
                  <templatedRoute routeTemplateRef="query">
                    <parameter name="uri" value="sql:select * from t where id = ${header.id}"/>
                  </templatedRoute>
                </camel>
                """)).filteredOn(f -> f.category().endsWith("injection") || f.category().equals("path-traversal"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(14, 4);
        assertThat(scan("xml", """
                <routes>
                  <onException>
                    <exception>java.lang.Exception</exception>
                    <to uri="file:failed?fileName=${header.name}"/>
                  </onException>
                  <route>
                    <from uri="direct:a"/>
                    <to uri="direct:b"/>
                  </route>
                </routes>
                """)).filteredOn(f -> f.category().equals("path-traversal"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(4));
    }

    @Test
    void everyEndpointOfAnExpressionIsChecked() {
        for (String eip : new String[] { "recipientList", "routingSlip", "dynamicRouter" }) {
            assertThat(scan("yaml", """
                    - route:
                        from:
                          uri: direct:a
                          steps:
                            - %s:
                                simple: "direct:audit,sql:select * from t where id = ${header.id}"
                    """.formatted(eip))).as(eip).filteredOn(f -> f.category().equals("sql-injection"))
                    .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(6));
            assertThat(scan("xml", """
                    <route>
                      <from uri="direct:a"/>
                      <%1$s>
                        <simple>direct:audit,file:out?fileName=${header.name}</simple>
                      </%1$s>
                    </route>
                    """.formatted(eip))).as(eip).filteredOn(f -> f.category().equals("path-traversal")).hasSize(1);
        }
        // a language that makes the uri in its code
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - recipientList:
                            groovy: "'sql:select * from t where id = ' + body"
                """)).filteredOn(f -> f.category().equals("sql-injection")).hasSize(1);
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - recipientList:
                            simple: "direct:audit,sql:select * from t where id = :#id"
                """)).noneMatch(f -> f.category().equals("sql-injection"));
    }

    @Test
    void anExpressionParameterOfADynamicUriIsAnSqlInjection() {
        // toD evaluates the expression into the text of the query, before the sql component can bind it
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - toD: "sql:select * from t where id = :#${body.id}"
                """)).filteredOn(f -> f.category().equals("sql-injection")).hasSize(1);
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .toD("sql:select * from t where id = :#${body.id}")
                            .to("sql:select * from t where id = :#${body.id}");
                    }
                }
                """)).filteredOn(f -> f.category().equals("sql-injection"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(4));
    }

    @Test
    void aUriThatAnEarlierStepBuildsIsChecked() {
        // the toD has no scheme to look at: the finding is on the step that builds the uri
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .setHeader("q", simple("sql:select * from t where id = ${header.id}"))
                            .setProperty("f").simple("file:out?fileName=${header.name}")
                            .toD("${header.q}");
                    }
                }
                """)).filteredOn(f -> f.category().equals("sql-injection") || f.category().equals("path-traversal"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(4, 5);
        for (String eip : new String[] { "setBody", "setHeader", "setProperty", "setVariable", "transform" }) {
            String name = eip.equals("setBody") || eip.equals("transform") ? "" : " name=\"q\"";
            assertThat(scan("xml", """
                    <route>
                      <from uri="direct:a"/>
                      <%1$s%2$s>
                        <simple>sql:select * from t where id = :#${header.id}</simple>
                      </%1$s>
                      <toD uri="${header.q}"/>
                    </route>
                    """.formatted(eip, name))).as(eip).filteredOn(f -> f.category().equals("sql-injection")).hasSize(1);
            assertThat(scan("yaml", """
                    - route:
                        from:
                          uri: direct:a
                          steps:
                            - %s:
                                expression:
                                  simple: "direct:audit,sql:select * from t where id = ${header.id}"
                            - recipientList:
                                simple: "${header.q}"
                    """.formatted(eip))).as(eip).filteredOn(f -> f.category().equals("sql-injection"))
                    .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(7));
        }
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - setHeaders:
                            headers:
                              - name: q
                                groovy: "'sql:select * from t where id = ' + body"
                              - name: f
                                simple: "file:out?fileName=${header.name}"
                """)).filteredOn(f -> f.category().equals("sql-injection") || f.category().equals("path-traversal"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(8, 10);
    }

    @Test
    void aValueThatIsNotAUriWithDataOfTheMessageIsNotReported() {
        for (String value : new String[] {
                "simple: 'Read file: ${header.CamelFileName}'", "simple: 'The file:${header.CamelFileName} is read'",
                "simple: 'sql:select * from t where id = :#id'", "constant: 'sql:select * from t where id = :#${body.id}'",
                "simple: '{\"file\": \"${header.CamelFileName}\"}'" }) {
            assertThat(scan("yaml", """
                    - route:
                        from:
                          uri: direct:a
                          steps:
                            - setBody:
                                %s
                    """.formatted(value))).as(value)
                    .noneMatch(f -> f.category().equals("sql-injection") || f.category().equals("path-traversal"));
        }
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    public void configure() {
                        from("direct:a")
                            .setBody(simple("Read file: ${header.CamelFileName}"))
                            .setHeader("q", constant("sql:select * from t where id = :#${body.id}"))
                            .to("direct:b");
                    }
                }
                """)).noneMatch(f -> f.category().equals("sql-injection") || f.category().equals("path-traversal"));
    }

    @Test
    void theMessageBodyAsTheQueryIsAnSqlInjection() {
        assertThat(scan("yaml", """
                - route:
                    from:
                      uri: direct:a
                      steps:
                        - to:
                            uri: sql:select 1
                            parameters:
                              useMessageBodyForSql: true
                        - to: sql:select 1?useMessageBodyForSql=true
                """)).filteredOn(f -> f.category().equals("sql-injection"))
                .extracting(SecurityScanTools.Finding::line).containsExactly(6, 9);
    }

    @Test
    void aConstantThatAnUnreadRouteUsesIsStillScannedAsText() {
        assertThat(scan("java", """
                public class MyRoute extends RouteBuilder {
                    static final String API = "jetty:http://0.0.0.0:8080/api";
                    public void configure() {
                        from("direct:a").to(API);
                        api();
                    }
                    void api() {
                        from(API).to("direct:a");
                    }
                }
                """)).filteredOn(f -> f.category().equals("header-injection"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(2));
    }

    @Test
    void aDeadLetterChannelInsideAnXmlRouteIsStillScannedAsText() {
        assertThat(scan("xml", """
                <routeConfigurations>
                  <routeConfiguration>
                    <errorHandler>
                      <deadLetterChannel deadLetterUri="file:dead?fileName=${header.name}"/>
                    </errorHandler>
                  </routeConfiguration>
                </routeConfigurations>
                """))
                .filteredOn(f -> f.category().equals("path-traversal"))
                .singleElement().satisfies(f -> assertThat(f.line()).isEqualTo(4));
    }

    @Test
    @Timeout(30)
    void repeatedYamlAliasesAreReadOnce() {
        // half a million visits otherwise, with fewer aliases than SnakeYAML refuses
        StringBuilder route = new StringBuilder("- a0: &a0 [{to: 'file:out?fileName=${header.name}'}]\n");
        for (int i = 1; i < 20; i++) {
            route.append("- a%1$d: &a%1$d [*a%2$d, *a%2$d]\n".formatted(i, i - 1));
        }
        assertThat(scan("yaml", route.toString())).filteredOn(f -> f.category().equals("path-traversal")).hasSize(1);
    }

    private List<SecurityScanTools.Finding> scan(String format, String route) {
        return tools.camel_security_scan(route, format, null, null, null, null).findings();
    }
}
