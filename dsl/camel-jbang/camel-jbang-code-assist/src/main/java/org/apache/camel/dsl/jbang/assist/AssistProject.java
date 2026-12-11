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
package org.apache.camel.dsl.jbang.assist;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.catalog.DefaultCamelCatalog;

/**
 * The project a {@link SourceAssist} completes and documents the files of: the Camel version it runs with, the catalog
 * of that version, and what else an editor knows of it. The Camel TUI gives the integration selected in it; a language
 * server gives the project of its workspace.
 */
public interface AssistProject {

    /** The Camel version of the project, or null when it is not known. The caches of the assist are per version. */
    String camelVersion();

    /**
     * The catalog of the project's Camel version, or null when it is not known or cannot be loaded; the assist falls
     * back to the catalog of the Camel CLI for its checks.
     */
    CamelCatalog catalog();

    /**
     * The Spring Boot configuration metadata of the project, when it is a Spring Boot application: for the completions
     * and checks of its properties. Null when it is not one, or the metadata cannot be found. It may complete later (it
     * is read from the JARs of the project); the assist uses it once it is done.
     */
    default CompletableFuture<SpringBootMetadata> springBootMetadata() {
        return null;
    }

    /**
     * The Java sources of the project under the directory by path, read when first needed: for the constants a Java
     * route refers to in another class. Empty by default.
     */
    default Map<String, Supplier<String>> javaSources(Path directory) {
        return Map.of();
    }

    /**
     * A project of the given Camel version, with the catalog of that version (downloaded when it is not the one of the
     * Camel CLI).
     *
     * @param camelVersion the Camel version, or null for the catalog of the Camel CLI
     */
    static AssistProject of(String camelVersion) {
        CatalogCache catalogs = new CatalogCache();
        return new AssistProject() {
            private volatile CamelCatalog cliCatalog;

            @Override
            public String camelVersion() {
                return camelVersion;
            }

            @Override
            public CamelCatalog catalog() {
                if (camelVersion != null) {
                    return catalogs.get(camelVersion);
                }
                CamelCatalog answer = cliCatalog;
                if (answer == null) {
                    answer = new DefaultCamelCatalog();
                    cliCatalog = answer;
                }
                return answer;
            }
        };
    }
}
