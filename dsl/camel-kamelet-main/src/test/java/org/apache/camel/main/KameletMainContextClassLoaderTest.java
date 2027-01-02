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
package org.apache.camel.main;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;

import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A library that loads its files with the context class loader of the thread finds those of the JARs that were added to
 * the application, when its beans are created (CAMEL-29155).
 */
class KameletMainContextClassLoaderTest {

    private static final String MODEL = "KameletMainContextClassLoaderTest-model.txt";

    @TempDir
    Path dir;

    private final ClassLoader original = Thread.currentThread().getContextClassLoader();
    private final ClassLoader callerLoader = new URLClassLoader(new URL[0], original);

    @BeforeEach
    void setContextClassLoader() {
        Thread.currentThread().setContextClassLoader(callerLoader);
    }

    @AfterEach
    void restoreContextClassLoader() {
        Thread.currentThread().setContextClassLoader(original);
    }

    @Test
    void beanOfAProperty() throws Exception {
        KameletMain main = main();
        main.addInitialProperty("camel.beans.model", "#class:" + PropertyModel.class.getName());
        assertModel(main);
    }

    @Test
    void beanOfAYamlFile() throws Exception {
        Path yaml = Files.writeString(dir.resolve("model.camel.yaml"), """
                - beans:
                    - name: model
                      type: %s
                """.formatted(YamlModel.class.getName()));
        KameletMain main = main();
        main.addInitialProperty("camel.main.routesIncludePattern", "file:" + yaml);
        assertModel(main);
    }

    @Test
    void contextClassLoaderIsRestoredWhenTheStartFails() throws Exception {
        KameletMain main = main();
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                throw new IllegalStateException("Forced");
            }
        });
        try {
            assertThrows(Exception.class, main::start);
            assertSame(callerLoader, Thread.currentThread().getContextClassLoader());
        } finally {
            main.stop();
        }
    }

    private void assertModel(KameletMain main) throws Exception {
        main.start();
        try {
            assertEquals("the model", main.getCamelContext().getRegistry().lookupByNameAndType("model", Model.class).content());
            assertSame(callerLoader, Thread.currentThread().getContextClassLoader());
        } finally {
            main.stop();
        }
    }

    private KameletMain main() throws IOException {
        Path jar = dir.resolve("model.jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream jos = new JarOutputStream(out)) {
            jos.putNextEntry(new JarEntry(MODEL));
            jos.write("the model".getBytes(StandardCharsets.UTF_8));
            jos.closeEntry();
        }
        KameletMain main = new KameletMain();
        main.addInitialProperty("camel.jbang.classpathFiles", jar.toString());
        return main;
    }

    private static String loadModel() {
        try (InputStream is = Thread.currentThread().getContextClassLoader().getResourceAsStream(MODEL)) {
            if (is == null) {
                throw new IllegalStateException("Model file is not available");
            }
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public interface Model {
        String content();
    }

    // one class per test, as they load their file once, when the class is initialized, as the embedding models of
    // LangChain4j do

    public static class PropertyModel implements Model {
        private static final String CONTENT = loadModel();

        @Override
        public String content() {
            return CONTENT;
        }
    }

    public static class YamlModel implements Model {
        private static final String CONTENT = loadModel();

        @Override
        public String content() {
            return CONTENT;
        }
    }
}
