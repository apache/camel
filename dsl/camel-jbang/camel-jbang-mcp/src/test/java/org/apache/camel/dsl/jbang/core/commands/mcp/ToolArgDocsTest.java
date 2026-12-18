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

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import org.apache.camel.dsl.jbang.core.commands.ai.CatalogVersion;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A model reads the description of an argument on every tool it sees: the same argument has to say the same thing, or
 * the model gets two answers to one question.
 */
class ToolArgDocsTest {

    // camel_security_advisories filters on the version the project runs, it does not pick a catalog: its text says so
    private static final List<Class<?>> TOOLS_WITH_OWN_VERSION_MEANING = List.of(AdvisoryTools.class);

    @Test
    void everyCamelVersionArgumentOfTheCatalogToolsSaysTheSameThing() {
        List<String> differing = new ArrayList<>();
        List<Class<?>> tools = List.of(AuthoringTools.class, DependencyCheckTools.class, SecurityScanTools.class,
                AdvisoryTools.class, VersionTools.class, MigrationTools.class);
        int seen = 0;
        for (Class<?> tool : tools) {
            if (TOOLS_WITH_OWN_VERSION_MEANING.contains(tool)) {
                continue;
            }
            for (Method m : tool.getDeclaredMethods()) {
                if (!m.isAnnotationPresent(Tool.class)) {
                    continue;
                }
                for (Parameter p : m.getParameters()) {
                    ToolArg arg = p.getAnnotation(ToolArg.class);
                    if (arg != null && "camelVersion".equals(p.getName())) {
                        seen++;
                        if (!arg.description().startsWith(CatalogVersion.ARG_DESC)) {
                            differing.add(tool.getSimpleName() + "." + m.getName());
                        }
                    }
                }
            }
        }
        assertThat(seen).as("camelVersion arguments found (parameter names need -parameters)").isGreaterThan(5);
        assertThat(differing).as("tools whose camelVersion does not start with CatalogVersion.ARG_DESC").isEmpty();
    }
}
