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

/**
 * Tests for the {@code camel_security_advisories} MCP tool, backed by the advisory data shipped with the Camel catalog.
 * Fully offline.
 */
class AdvisoryToolsTest {

    private AdvisoryTools tools() {
        AdvisoryTools tools = new AdvisoryTools();
        tools.advisoryService = new AdvisoryService();
        return tools;
    }

    @Test
    void listsAllPublishedAdvisoriesWithoutFilters() {
        AdvisoryTools.AdvisoriesResult result = tools().camel_security_advisories(null, null, null, null);

        assertThat(result.totalPublished()).isGreaterThan(70);
        assertThat(result.matched()).isEqualTo(result.totalPublished());
        assertThat(result.source()).isEqualTo("https://camel.apache.org/security/");
        // newest first: the very first published Camel advisory comes last
        assertThat(result.advisories().get(result.advisories().size() - 1).cve()).isEqualTo("CVE-2013-4330");
        assertThat(result.advisories().get(0).affectsGivenVersion()).isNull();
    }

    @Test
    void filtersByVersionComponentAndSeverity() {
        AdvisoryTools.AdvisoriesResult result = tools().camel_security_advisories("4.10.1", "bean", "MEDIUM", null);

        assertThat(result.camelVersion()).isEqualTo("4.10.1");
        assertThat(result.component()).isEqualTo("bean");
        assertThat(result.severity()).isEqualTo("MEDIUM");
        assertThat(result.matched()).isGreaterThanOrEqualTo(1);

        AdvisoryService.AdvisoryView view = result.advisories().stream()
                .filter(a -> "CVE-2025-27636".equals(a.cve()))
                .findFirst().orElse(null);
        assertThat(view).isNotNull();
        assertThat(view.affectsGivenVersion()).isTrue();
        assertThat(view.fixed()).contains("4.10.2");
        assertThat(view.mitigation()).isNotBlank();
    }

    @Test
    void filtersByCveId() {
        AdvisoryTools.AdvisoriesResult result
                = tools().camel_security_advisories(null, null, null, "cve-2025-27636, CVE-2021-44228");

        assertThat(result.advisories()).extracting(AdvisoryService.AdvisoryView::cve).containsExactly("CVE-2025-27636");
        assertThat(result.note()).startsWith("Not a CVE of Camel itself: CVE-2021-44228.").contains("camel_cve_check");
        assertThat(tools().camel_security_advisories(null, null, null, "CVE-2025-27636").note()).isNull();
    }

    @Test
    void aReleaseLineIsNotAVersion() {
        // it can be read as its first release or as its newest one, and the advisories are not the same
        assertThatThrownBy(() -> tools().camel_security_advisories("4.18", null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("camelVersion must be a Camel version of the form x.y.z, was: 4.18."
                                      + " The releases of 4.18 are 4.18.0 to 4.18.")
                .hasMessageContaining("Ask the user which one is in use");
        assertThat(tools().camel_security_advisories("4.18.2-SNAPSHOT", null, null, null).matched()).isPositive();
    }

    @Test
    void blankArgumentsAreTreatedAsNoFilter() {
        AdvisoryTools.AdvisoriesResult result = tools().camel_security_advisories(" ", "", "  ", " ");

        assertThat(result.matched()).isEqualTo(result.totalPublished());
        assertThat(result.camelVersion()).isNull();
        assertThat(result.component()).isNull();
        assertThat(result.severity()).isNull();
    }

    @Test
    void unavailableAdvisoryDataThrowsExplicitToolError() {
        AdvisoryTools tools = new AdvisoryTools();
        tools.advisoryService = AdvisoryServiceTest.unavailableService();

        assertThatThrownBy(() -> tools.camel_security_advisories(null, null, null, null))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("not available");
    }
}
