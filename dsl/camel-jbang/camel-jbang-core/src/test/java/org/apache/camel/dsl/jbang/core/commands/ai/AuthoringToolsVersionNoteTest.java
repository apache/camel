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

    @Test
    void noVersionOrTheSameVersionGetsNoNote() {
        assertNull(AuthoringTools.applyVersionWithNote(new ToolContext(), Map.of()));
        assertNull(AuthoringTools.applyVersionWithNote(new ToolContext(), Map.of("camelVersion", " ")));
        assertNull(AuthoringTools.applyVersionWithNote(new ToolContext(), Map.of("camelVersion", OWN)));
    }
}
