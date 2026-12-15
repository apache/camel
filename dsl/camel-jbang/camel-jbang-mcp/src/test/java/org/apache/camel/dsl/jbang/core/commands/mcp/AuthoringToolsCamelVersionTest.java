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

import java.util.ArrayList;
import java.util.List;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogVersion;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The MCP server loads the catalog of the camelVersion of a call only when a running integration or the project uses
 * that version: a version a model made up is not downloaded, and the answer says so first.
 */
class AuthoringToolsCamelVersionTest {

    /** The versions the server asked the catalog service for. */
    private final List<String> loaded = new ArrayList<>();

    private final CatalogService catalogService = new CatalogService() {
        @Override
        public CamelCatalog loadCatalog(String runtime, String camelVersion, String platformBom) throws Exception {
            loaded.add(camelVersion);
            return getDefaultCatalog();
        }
    };

    @BeforeEach
    void noRunningIntegrations() {
        CatalogVersion.setRunningVersions(List::of);
    }

    @AfterEach
    void readRunningIntegrationsAgain() {
        CatalogVersion.setRunningVersions(null);
    }

    @Test
    void aVersionNobodyUsesIsNotLoaded() {
        JsonObject answer = AuthoringTools.call("camel_catalog_doc",
                AuthoringTools.args("name", "timer", "camelVersion", "4.10.0"), catalogService);

        assertThat(loaded).containsExactly((String) null);
        assertThat(answer.keySet().iterator().next()).isEqualTo("camelVersionNote");
        assertThat(answer.getString("camelVersionNote"))
                .startsWith("camelVersion 4.10.0 was not applied: no running integration or project uses Camel 4.10.0.")
                .endsWith("the version of the Camel CLI. Leave camelVersion out.");
    }

    @Test
    void theVersionOfARunningIntegrationIsLoaded() {
        CatalogVersion.setRunningVersions(() -> List.of("4.14.2"));
        JsonObject answer = AuthoringTools.call("camel_catalog_doc",
                AuthoringTools.args("name", "timer", "camelVersion", "4.14.0"), catalogService);

        // the version in use, of the same release as the one asked for
        assertThat(loaded).containsExactly("4.14.2");
        assertThat(answer.getString("camelVersionNote"))
                .startsWith("This answer is for Camel 4.14.2, the version of a running integration.");
    }
}
