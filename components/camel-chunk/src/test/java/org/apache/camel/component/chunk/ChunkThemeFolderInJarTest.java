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

import java.io.IOException;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Tests a themeFolder that is a folder inside a JAR (such as a Spring Boot fat JAR or a Camel Main uber JAR), where the
 * URL of the folder is not a folder of the file system.
 */
public class ChunkThemeFolderInJarTest extends CamelTestSupport {

    @TempDir
    static Path tempDir;

    private URLClassLoader jarClassLoader;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        Path jar = tempDir.resolve("app.jar");
        try (OutputStream os = Files.newOutputStream(jar); JarOutputStream jos = new JarOutputStream(os)) {
            jos.putNextEntry(new JarEntry("jarthemes/"));
            jos.closeEntry();
        }
        jarClassLoader = new URLClassLoader(new URL[] { jar.toUri().toURL() }, null);

        CamelContext context = super.createCamelContext();
        // the theme folder resolves to a folder inside a JAR, as in a packaged application, where the URL path is
        // file:/.../app.jar!/jarthemes; the templates are on the classpath (src/test/resources/jarthemes) as they
        // are in the packaged application
        context.setClassResolver(new DefaultClassResolver(context) {
            @Override
            public URL loadResourceAsURL(String uri) {
                if ("jarthemes".equals(uri)) {
                    return jarClassLoader.getResource(uri);
                }
                return super.loadResourceAsURL(uri);
            }
        });
        return context;
    }

    @AfterEach
    void closeJarClassLoader() throws IOException {
        if (jarClassLoader != null) {
            jarClassLoader.close();
        }
    }

    @Test
    void testThemeFolderInJar() {
        URL folder = context.getClassResolver().loadResourceAsURL("jarthemes");
        assertTrue(folder.getPath().contains("app.jar!/jarthemes"), folder.toString());

        String out = template.requestBodyAndHeader("direct:start", "The Body", "name", "Andrew", String.class);
        assertEquals("Hello Andrew from the theme folder in a JAR.", out.trim());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("chunk:jar_example?themeFolder=jarthemes");
            }
        };
    }
}
