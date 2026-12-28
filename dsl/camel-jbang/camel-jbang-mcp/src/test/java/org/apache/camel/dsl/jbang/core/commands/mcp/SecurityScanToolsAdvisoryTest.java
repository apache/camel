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

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.tooling.model.SecurityAdvisoryModel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the known-CVE advisory integration of the {@code camel_security_scan} tool with {@code includeContext}: matched
 * advisories are embedded in the context, unaffected versions report nothing, and advisory lookup failures degrade to a
 * note without breaking the scan.
 */
class SecurityScanToolsAdvisoryTest {

    private static final String KAFKA_ROUTE = """
            - route:
                from:
                  uri: kafka:orders
                  steps:
                    - to: log:done
            """;

    private SecurityScanTools scanTools(AdvisoryService advisoryService) {
        SecurityScanTools tools = new SecurityScanTools();
        // the default catalog for every version: the tests download none
        tools.catalogService = new CatalogService() {
            @Override
            public CamelCatalog loadCatalog(String runtime, String camelVersion, String platformBom) throws Exception {
                return super.loadCatalog(null, null, null);
            }
        };
        tools.securityData = new SecurityData();
        tools.advisoryService = advisoryService;
        return tools;
    }

    private static AdvisoryService stubService(SecurityAdvisoryModel... advisories) {
        return new AdvisoryService() {
            @Override
            public List<SecurityAdvisoryModel> advisories() {
                return List.of(advisories);
            }
        };
    }

    @Test
    void matchedAdvisoriesAreEmbeddedInTheContext() {
        // an advisory naming camel-kafka whose affected range cannot be parsed is kept for the LLM to judge
        AdvisoryService stub = stubService(
                AdvisoryServiceTest.advisory("CVE-2099-11111", "MEDIUM", "All versions", "camel-kafka"),
                AdvisoryServiceTest.advisory("CVE-2099-22222", "HIGH", "All versions", "camel-ftp"));

        SecurityScanTools.SecurityScanResult result = scanTools(stub)
                .camel_security_scan(KAFKA_ROUTE, "yaml", true, null, null, null);

        assertThat(result.knownSecurityAdvisories()).hasSize(1);
        assertThat(result.knownSecurityAdvisories().get(0).cve()).isEqualTo("CVE-2099-11111");
        assertThat(result.knownSecurityAdvisories().get(0).affectsGivenVersion()).isNull();
        assertThat(result.advisoriesNote()).startsWith("Checked against Camel ");
    }

    @Test
    void unaffectedVersionReportsNoAdvisories() {
        // the advisory affected range excludes the current catalog version, so nothing is reported
        AdvisoryService stub = stubService(
                AdvisoryServiceTest.advisory("CVE-2025-27636", "MEDIUM",
                        "Apache Camel 4.10.0 before 4.10.2.", "camel-kafka"));

        SecurityScanTools.SecurityScanResult result = scanTools(stub)
                .camel_security_scan(KAFKA_ROUTE, "yaml", true, null, null, null);

        // an empty list, not an absent one: the check ran
        assertThat(result.knownSecurityAdvisories()).isEmpty();
        assertThat(result.advisoriesNote()).startsWith("Checked against Camel ");
    }

    @Test
    void theGivenCamelVersionIsTheOneChecked() {
        SecurityScanTools.SecurityScanResult result = scanTools(affects4100())
                .camel_security_scan(KAFKA_ROUTE, "yaml", true, null, "4.10.1", null);

        assertThat(result.knownSecurityAdvisories()).singleElement()
                .satisfies(a -> assertThat(a.affectsGivenVersion()).isTrue());
        assertThat(result.advisoriesNote()).isEqualTo("Checked against Camel 4.10.1.");
    }

    @Test
    void anUnreadableCamelVersionIsReported() {
        SecurityScanTools.SecurityScanResult result = scanTools(affects4100())
                .camel_security_scan(KAFKA_ROUTE, "yaml", true, null, "v4.10.1", null);

        assertThat(result.advisoriesNote())
                .startsWith("Checked against Camel ")
                .contains("camelVersion v4.10.1 is not a version number");
    }

    @Test
    void advisoriesOfComponentsOutsideTheSensitiveListAreReported() {
        AdvisoryService stub = stubService(
                AdvisoryServiceTest.advisory("CVE-2099-33333", "HIGH", "All versions", "camel-bean"));

        SecurityScanTools.SecurityScanResult result = scanTools(stub).camel_security_scan("""
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: bean:orders
                """, "yaml", true, null, null, null);

        assertThat(result.knownSecurityAdvisories()).extracting(AdvisoryService.AdvisoryView::cve)
                .containsExactly("CVE-2099-33333");
        assertThat(result.securitySensitiveComponents()).extracting(SecurityScanTools.SecurityComponent::name)
                .doesNotContain("bean");
    }

    @Test
    void componentsWithASecretOptionAreInTheContext() {
        SecurityScanTools.SecurityScanResult result = scanTools(stubService()).camel_security_scan("""
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: salesforce:createSObject
                        - to: file:out
                """, "yaml", true, null, null, null);

        // salesforce is known by its options in the catalog, file by its advice
        assertThat(result.securitySensitiveComponents()).extracting(SecurityScanTools.SecurityComponent::name)
                .containsExactlyInAnyOrder("salesforce", "file");
        // the generic advice for salesforce says to review the marked options, so the result names them
        assertThat(result.securitySensitiveComponents()).filteredOn(c -> "salesforce".equals(c.name())).singleElement()
                .satisfies(c -> {
                    assertThat(c.riskLevel()).isEqualTo("unrated");
                    assertThat(c.securityOptions()).containsEntry("clientSecret", "secret").doesNotContainKey("loginUrl");
                });
        assertThat(result.securitySensitiveComponents()).filteredOn(c -> "file".equals(c.name())).singleElement()
                .satisfies(c -> assertThat(c.securityOptions()).isEmpty());
    }

    private static AdvisoryService affects4100() {
        return stubService(AdvisoryServiceTest.advisory("CVE-2025-27636", "MEDIUM",
                "Apache Camel 4.10.0 before 4.10.2.", "camel-kafka"));
    }

    @Test
    void advisoryLookupFailureDegradesToNote() {
        SecurityScanTools.SecurityScanResult result = scanTools(AdvisoryServiceTest.unavailableService())
                .camel_security_scan(KAFKA_ROUTE, "yaml", true, null, null, null);

        assertThat(result).isNotNull();
        assertThat(result.knownSecurityAdvisories()).isNull();
        assertThat(result.advisoriesNote()).contains("Known-CVE advisory check skipped");
        // the component context is unaffected by the advisory failure
        assertThat(result.securitySensitiveComponents()).extracting(SecurityScanTools.SecurityComponent::name)
                .contains("kafka");
    }

    @Test
    void catalogLoadFailureKeepsTheStaticFindings() {
        // such as a camelVersion to download while offline: the static scan needs no catalog
        SecurityScanTools tools = scanTools(stubService());
        tools.catalogService = new CatalogService() {
            @Override
            public CamelCatalog loadCatalog(String runtime, String camelVersion, String platformBom) throws Exception {
                throw new IllegalStateException("offline");
            }
        };

        SecurityScanTools.SecurityScanResult result = tools.camel_security_scan("""
                - route:
                    from:
                      uri: kafka:orders?password=secret123
                      steps:
                        - to: log:done
                """, "yaml", true, null, "4.10.1", null);

        assertThat(result.findings()).isNotEmpty();
        assertThat(result.securitySensitiveComponents()).isNull();
        assertThat(result.knownSecurityAdvisories()).isNull();
        assertThat(result.advisoriesNote())
                .isEqualTo("Component context and known-CVE advisory check skipped: offline");
    }
}
