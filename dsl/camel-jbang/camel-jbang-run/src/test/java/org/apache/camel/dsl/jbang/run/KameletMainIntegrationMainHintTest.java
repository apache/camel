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
package org.apache.camel.dsl.jbang.run;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The hint of a run without routes about the Java files with a main method, which camel run does not call
 * (CAMEL-28762).
 */
class KameletMainIntegrationMainHintTest {

    @TempDir
    Path dir;

    @Test
    void staticMainMethod() throws Exception {
        assertThat(hasMainOnly("""
                public class App {
                    public static void main(String[] args) throws Exception {
                    }
                }
                """)).isTrue();
        assertThat(hasMainOnly("""
                public class App {
                    public static void main(final String... args) {
                    }
                }
                """)).isTrue();
        assertThat(hasMainOnly("""
                public class App {
                    static public void main(String args[]) {
                    }
                }
                """)).isTrue();
    }

    @Test
    void instanceMainMethodOfACompactSourceFile() throws Exception {
        assertThat(hasMainOnly("""
                void main() {
                    IO.println("hi");
                }
                """)).isTrue();
    }

    @Test
    void routeBuilderIsLoadedByCamelRun() throws Exception {
        assertThat(hasMainOnly("""
                import org.apache.camel.builder.RouteBuilder;

                public class App extends RouteBuilder {
                    public static void main(String[] args) {
                    }

                    @Override
                    public void configure() {
                        from("timer:tick").log("hi");
                    }
                }
                """)).isFalse();
        assertThat(hasMainOnly("""
                public class App extends org.apache.camel.builder.endpoint.EndpointRouteBuilder {
                    public static void main(String[] args) {
                    }

                    @Override
                    public void configure() {
                    }
                }
                """)).isFalse();
    }

    @Test
    void mainInCommentsOrStringsIsNoMainMethod() throws Exception {
        assertThat(hasMainOnly("""
                public class App {
                    // public static void main(String[] args) {}
                    /* public static void main(String[] args) {} */
                    String text = "public static void main(String[] args)";
                    String block = \"""
                            void main()
                            \""";
                }
                """)).isFalse();
    }

    @Test
    void otherMethodsAreNoMainMethod() throws Exception {
        assertThat(hasMainOnly("""
                public class App {
                    public void mainRoute() {
                    }

                    public static void main(int count) {
                    }
                }
                """)).isFalse();
    }

    @Test
    void noFile() {
        assertThat(KameletMainIntegration.hasMainOnly(null)).isFalse();
        assertThat(KameletMainIntegration.hasMainOnly(dir.resolve("Missing.java"))).isFalse();
    }

    private boolean hasMainOnly(String source) throws Exception {
        Path file = dir.resolve("App.java");
        Files.writeString(file, source);
        return KameletMainIntegration.hasMainOnly(file);
    }
}
