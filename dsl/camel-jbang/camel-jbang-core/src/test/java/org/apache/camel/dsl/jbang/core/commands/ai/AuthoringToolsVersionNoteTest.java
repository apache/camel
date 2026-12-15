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
import java.util.List;
import java.util.Map;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The camelVersion argument of the catalog tools applies only when a running integration or the project uses that
 * version: a model added versions nobody gave it (qwen4 night, Dec 2026) and got the options of an old release. The
 * answer says so in a note, which is its first field.
 */
class AuthoringToolsVersionNoteTest {

    private static final String OWN = new DefaultCamelCatalog().getCatalogVersion();

    @TempDir
    Path dir;

    @BeforeEach
    void noRunningIntegrations() {
        // the machine may run integrations of any version
        CatalogVersion.setRunningVersions(List::of);
    }

    @AfterEach
    void readRunningIntegrationsAgain() {
        CatalogVersion.setRunningVersions(null);
    }

    @Test
    void aVersionNobodyUsesIsNotApplied() {
        ToolContext ctx = new ToolContext();
        String note = AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.10.0"));
        assertEquals("camelVersion 4.10.0 was not applied: no running integration or project uses Camel 4.10.0. This"
                     + " answer is for Camel " + OWN + ", the version of the Camel CLI. Leave camelVersion out.",
                note);
        assertNull(ctx.camelVersion(), "the answer is for the CLI's own catalog");
    }

    @Test
    void theNoteIsTheFirstFieldOfTheAnswer() throws Exception {
        JsonObject answer = tool(new ToolContext(), "camel_catalog_doc", Map.of("name", "file", "camelVersion", "4.10.0"));
        assertEquals("camelVersionNote", answer.keySet().iterator().next(), answer.toJson());
        assertTrue(answer.getString("camelVersionNote").startsWith("camelVersion 4.10.0 was not applied"));

        JsonObject find = tool(new ToolContext(), "camel_catalog_find", Map.of("term", "mqtt", "camelVersion", "4.14.0"));
        assertEquals("camelVersionNote", find.keySet().iterator().next(), find.toJson());
    }

    @Test
    void theNoteComesFirstInASample() {
        String answer = String.valueOf(ToolRegistry.execute("camel_catalog_sample", new ToolContext(),
                Map.of("name", "split", "camelVersion", "4.10.0")));
        assertTrue(answer.startsWith("camelVersion 4.10.0 was not applied") || answer.startsWith("{\"camelVersionNote\""),
                answer);
    }

    @Test
    void aVersionNobodyUsesIsNotAppliedForTheIntegrationEither() {
        // the context works on an integration of 4.18.0
        ToolContext ctx = new ToolContext();
        ctx.setCamelVersion("4.18.0");
        String note = AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.10.0"));
        assertTrue(note.contains("This answer is for Camel 4.18.0, the version of the integration"), note);
        assertEquals("4.18.0", ctx.camelVersion());

        // the same release as the integration's: in use, nothing to say
        assertNull(AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.18.1")));
        assertEquals("4.18.0", ctx.camelVersion());
    }

    @Test
    void theVersionOfTheCliIsInUse() {
        ToolContext ctx = new ToolContext();
        assertNull(AuthoringTools.applyVersion(ctx, Map.of("camelVersion", OWN)));
        assertNull(AuthoringTools.applyVersion(ctx, Map.of("camelVersion", OWN.replace("-SNAPSHOT", ""))));
        assertNull(ctx.camelVersion(), "the CLI's own catalog, nothing to download");
    }

    @Test
    void theVersionOfTheProjectApplies() throws Exception {
        Files.writeString(dir.resolve("application.properties"), "camel.jbang.camel-version=4.18.2\n");
        ToolContext ctx = new ToolContext();
        ctx.setDefaultDirectory(dir);
        // the same release: the version of the project applies
        String note = AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.18.0"));
        assertEquals("4.18.2", ctx.camelVersion());
        assertTrue(ctx.isCamelVersionOfCall());
        assertEquals("This answer is for Camel 4.18.2, the version of the project. Without camelVersion it is for"
                     + " Camel " + OWN + ", the version of the Camel CLI.",
                note);

        // another release than the project's is not applied, and the version of an earlier call is dropped
        note = AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.10.0"));
        assertTrue(note.startsWith("camelVersion 4.10.0 was not applied"), note);
        assertNull(ctx.camelVersion());
    }

    @Test
    void theDirectoryOfTheCallIsTheProject() throws Exception {
        Files.writeString(dir.resolve("pom.xml"), """
                <project>
                  <properties>
                    <camel.version>4.14.3</camel.version>
                  </properties>
                  <dependencyManagement>
                    <dependencies>
                      <dependency>
                        <groupId>org.apache.camel</groupId>
                        <artifactId>camel-bom</artifactId>
                        <version>${camel.version}</version>
                      </dependency>
                    </dependencies>
                  </dependencyManagement>
                </project>
                """);
        ToolContext ctx = new ToolContext();
        AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.14.3", "directory", dir.toString()));
        assertEquals("4.14.3", ctx.camelVersion());
    }

    @Test
    void theVersionOfARunningIntegrationApplies() {
        CatalogVersion.setRunningVersions(() -> List.of("4.14.0"));
        ToolContext ctx = new ToolContext();
        String note = AuthoringTools.applyVersion(ctx, Map.of("camelVersion", "4.14.0"));
        assertEquals("4.14.0", ctx.camelVersion());
        assertTrue(note.startsWith("This answer is for Camel 4.14.0, the version of a running integration."), note);
    }

    @Test
    void theVersionOfAnEarlierCallIsDroppedWithoutTheArgument() {
        // camel ask keeps its context from call to call
        ToolContext ctx = new ToolContext();
        ctx.setCamelVersionOfCall("4.14.0");
        assertNull(AuthoringTools.applyVersion(ctx, Map.of()));
        assertNull(ctx.camelVersion());
    }

    @Test
    void sameRelease() {
        assertTrue(CatalogVersion.sameRelease("4.18.0", "4.18.2"));
        assertTrue(CatalogVersion.sameRelease("4.25.0", "4.25.0-SNAPSHOT"));
        assertTrue(CatalogVersion.sameRelease("4.10.0", "4.10.0.redhat-00001"));
        assertFalse(CatalogVersion.sameRelease("4.10.0", "4.1.0"));
        assertFalse(CatalogVersion.sameRelease("4.10.0", "4.18.0"));
        assertNull(CatalogVersion.decide(new ToolContext(), "latest", null), "not a version number");
    }

    /**
     * The Camel catalog has the doc pages since Camel 4.22: for an older version in use, a doc page, a section or a
     * sample comes from the CLI's own catalog, with a note. q4h night (qwen4, Dec 2026): 176 calls asked for 4.10.0,
     * and each section the model asked for was not there.
     */
    @Test
    void docPagesOfAVersionWhoseCatalogHasNoneComeFromTheClisOwn() throws Exception {
        CatalogVersion.setRunningVersions(() -> List.of("4.10.0"));
        JsonObject section = toolWithoutDocPages("camel_catalog_doc",
                Map.of("name", "file", "docPage", "Writing to files", "camelVersion", "4.10.0"));
        assertEquals("Writing to files", section.getString("section"), section.toJson());
        assertEquals("The catalog of Camel 4.10.0 has no doc pages (the catalog has them since Camel 4.22), so this"
                     + " answer is for Camel " + OWN + ", the version of the Camel CLI.",
                section.getString("camelVersionNote"));

        JsonObject sample = toolWithoutDocPages("camel_catalog_sample", Map.of("name", "split", "camelVersion", "4.10.0"));
        assertNull(sample.get("error"), sample.toJson());
        assertTrue(sample.getString("camelVersionNote").startsWith("The catalog of Camel 4.10.0 has no doc pages"));

        // the options are still those of the version in use
        JsonObject options = toolWithoutDocPages("camel_catalog_doc", Map.of("name", "file", "camelVersion", "4.10.0"));
        assertTrue(options.getString("camelVersionNote")
                .startsWith("This answer is for Camel 4.10.0, the version of a running integration."),
                options.toJson());
    }

    /** Runs a catalog tool with a catalog that has no doc pages, as that of a Camel version before 4.22. */
    private static JsonObject toolWithoutDocPages(String tool, Map<String, String> args) throws Exception {
        ToolContext ctx = new ToolContext();
        ctx.setCamelVersionOfCall(args.get("camelVersion"));
        ctx.setCatalog(new DefaultCamelCatalog() {
            @Override
            public String asciiDoc(String name) {
                return null;
            }
        });
        return tool(ctx, tool, args);
    }

    private static JsonObject tool(ToolContext ctx, String tool, Map<String, String> args) throws Exception {
        Object answer = ToolRegistry.execute(tool, ctx, args);
        return answer instanceof JsonObject json ? json : (JsonObject) Jsoner.deserialize(String.valueOf(answer));
    }

    @Test
    void noVersionGetsNoNote() {
        assertNull(AuthoringTools.applyVersion(new ToolContext(), Map.of()));
        assertNull(AuthoringTools.applyVersion(new ToolContext(), Map.of("camelVersion", " ")));
    }
}
