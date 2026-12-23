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
package org.apache.camel.component.chunk;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A template that only the application context class loader of the CamelContext sees (not the class loader of
 * camel-chunk) is found through the jar context of the theme.
 */
public class ChunkApplicationClassLoaderTest {

    private static final String TEMPLATE = "chunk_app_loader_only";

    @TempDir
    Path dir;

    @Test
    void testTemplateOnlyOnApplicationContextClassLoader() throws Exception {
        Path themes = Files.createDirectories(dir.resolve("themes"));
        Files.writeString(themes.resolve(TEMPLATE + ".chtml"), "Hello {$headers.name} from the application loader",
                StandardCharsets.UTF_8);

        try (URLClassLoader appLoader
                = new URLClassLoader(new URL[] { dir.toUri().toURL() }, getClass().getClassLoader())) {
            // the template is visible only to the application loader, not to the class loader of camel-chunk
            assertNull(getClass().getClassLoader().getResource("themes/" + TEMPLATE + ".chtml"));

            try (CamelContext context = new DefaultCamelContext()) {
                context.setApplicationContextClassLoader(appLoader);
                context.addRoutes(new RouteBuilder() {
                    @Override
                    public void configure() {
                        from("direct:start").to("chunk:" + TEMPLATE);
                    }
                });
                context.start();

                ProducerTemplate template = context.createProducerTemplate();
                String out = template.requestBodyAndHeader("direct:start", "The Body", "name", "Andrew", String.class);
                assertEquals("Hello Andrew from the application loader\n", out);
            }
        }
    }
}
