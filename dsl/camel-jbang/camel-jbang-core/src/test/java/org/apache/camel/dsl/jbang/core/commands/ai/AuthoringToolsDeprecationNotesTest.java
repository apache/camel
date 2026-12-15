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

import java.nio.file.Path;

import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The validate and write tools of the MCP server report the deprecated parts of a route (DeprecationChecks) as notes.
 */
class AuthoringToolsDeprecationNotesTest {

    @Test
    void theMcpToolsSayItAsANoteAndTheFileStaysValid(@TempDir Path dir) {
        String route = """
                - route:
                    from:
                      uri: timer:tick
                      steps:
                        - to: paho:mytopic
                """;
        JsonObject validated = AuthoringTools.validate(new ToolContext(), dir, "route.camel.yaml", route);
        assertThat(validated).containsEntry("valid", true);
        JsonArray notes = validated.getCollection("notes");
        assertThat(notes).contains("Line 5: the paho component is deprecated");

        JsonObject written = AuthoringTools.writeFile(new ToolContext(), dir, "route.camel.yaml", route, true);
        assertThat(written.getString("status")).isEqualTo("created");
        notes = written.getCollection("notes");
        assertThat(notes).contains("Line 5: the paho component is deprecated");
    }
}
