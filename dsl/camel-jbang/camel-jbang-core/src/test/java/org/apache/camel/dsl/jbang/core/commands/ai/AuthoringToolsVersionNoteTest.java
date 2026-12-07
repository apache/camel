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

import java.util.Map;

import org.apache.camel.catalog.DefaultCamelCatalog;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The note of a catalog answer for another Camel version than the one the tools answer for without camelVersion: a
 * model added versions nobody gave it (qwen4 night, Dec 2026) and got the options of an old release without a word.
 */
class AuthoringToolsVersionNoteTest {

    private static final String OWN = new DefaultCamelCatalog().getCatalogVersion();

    @Test
    void anotherVersionThanTheClisOwnGetsANote() {
        ToolContext ctx = new ToolContext();
        String note = AuthoringTools.applyVersionWithNote(ctx, Map.of("camelVersion", "4.14.0"));
        assertTrue(note.startsWith("This answer is for Camel 4.14.0"), note);
        assertTrue(note.contains("Camel " + OWN + ", the version of the Camel CLI"), note);
        assertTrue(note.contains("Leave camelVersion out"), note);
        assertEquals("4.14.0", ctx.camelVersion(), "the version still applies");
    }

    @Test
    void anotherVersionThanTheIntegrationsGetsANoteNamingIt() {
        ToolContext ctx = new ToolContext();
        ctx.setCamelVersion("4.18.0");
        String note = AuthoringTools.applyVersionWithNote(ctx, Map.of("camelVersion", "4.10.0"));
        assertTrue(note.contains("Camel 4.18.0, the version of the integration"), note);
    }

    @Test
    void theVersionAnMcpServerAppliedForTheCallIsComparedWithTheClisOwn() {
        // an MCP server applies the call's camelVersion before the tool runs, to hand it a cached catalog
        ToolContext ctx = new ToolContext();
        ctx.setCamelVersionOfCall("4.17.0");
        String note = AuthoringTools.applyVersionWithNote(ctx, Map.of("camelVersion", "4.17.0"));
        assertTrue(note.startsWith("This answer is for Camel 4.17.0"), note);
        assertTrue(note.contains("Camel " + OWN + ", the version of the Camel CLI"), note);
    }

    /**
     * The Camel catalog has the doc pages since Camel 4.22: for an older version, a doc page, a section or a sample
     * comes from the CLI's own catalog, with a note. q4h night (qwen4, Dec 2026): 176 calls asked for 4.10.0, and each
     * section the model asked for was not there.
     */
    @Test
    void docPagesOfAVersionWhoseCatalogHasNoneComeFromTheClisOwn() throws Exception {
        JsonObject section = toolWithoutDocPages("camel_catalog_doc",
                Map.of("name", "file", "docPage", "Writing to files", "camelVersion", "4.10.0"));
        assertEquals("Writing to files", section.getString("section"), section.toJson());
        assertEquals("The catalog of Camel 4.10.0 has no doc pages (the catalog has them since Camel 4.22), so this"
                     + " answer is for Camel " + OWN + ", the version of the Camel CLI. Leave camelVersion out unless the"
                     + " project runs another Camel version.",
                section.getString("camelVersionNote"));

        JsonObject sample = toolWithoutDocPages("camel_catalog_sample", Map.of("name", "split", "camelVersion", "4.10.0"));
        assertNull(sample.get("error"), sample.toJson());
        assertTrue(sample.getString("camelVersionNote").startsWith("The catalog of Camel 4.10.0 has no doc pages"));

        // the options are still those of the version asked for
        JsonObject options = toolWithoutDocPages("camel_catalog_doc", Map.of("name", "file", "camelVersion", "4.10.0"));
        assertTrue(options.getString("camelVersionNote").startsWith("This answer is for Camel 4.10.0"),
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
        Object answer = ToolRegistry.execute(tool, ctx, args);
        return answer instanceof JsonObject json ? json : (JsonObject) Jsoner.deserialize(String.valueOf(answer));
    }

    @Test
    void noVersionOrTheSameVersionGetsNoNote() {
        assertNull(AuthoringTools.applyVersionWithNote(new ToolContext(), Map.of()));
        assertNull(AuthoringTools.applyVersionWithNote(new ToolContext(), Map.of("camelVersion", " ")));
        assertNull(AuthoringTools.applyVersionWithNote(new ToolContext(), Map.of("camelVersion", OWN)));
    }
}
