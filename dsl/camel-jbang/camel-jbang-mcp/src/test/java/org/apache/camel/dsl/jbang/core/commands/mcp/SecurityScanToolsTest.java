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

import io.quarkiverse.mcp.server.ToolCallException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecurityScanToolsTest {

    private final SecurityScanTools tools = new SecurityScanTools();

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
                      uri: netty-http:0.0.0.0:8080?transferException=true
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
                      uri: "netty-http:0.0.0.0:8080/api/b"
                    steps:
                      - to: "direct:b"
                """;
        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan(route, "yaml", null, null, null, null);

        assertThat(result.findings())
                .anyMatch(f -> "header-injection".equals(f.category())
                        && f.issue().contains("netty-http"));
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

}
