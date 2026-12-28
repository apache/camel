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
package org.apache.camel.main.download;

import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.CamelContext;
import org.apache.camel.catalog.CamelCatalog;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.tooling.model.ComponentModel;
import org.apache.camel.tooling.model.OtherModel;

/**
 * Downloads camel-ai-observability when a GenAI component is resolved while Camel runs, and GenAI observability is
 * requested (camel run --observe, or camel.aiObservability.enabled=true). camel run adds it up front when a GenAI
 * component is a declared dependency; this covers the GenAI components that are downloaded on demand, when a route uses
 * them (CAMEL-28925).
 */
public final class GenAiObservabilityDownloader {

    private static final String AI_OBSERVABILITY_NAME = "ai-observability";

    private final CamelContext camelContext;
    private final DependencyDownloader downloader;
    private final CamelCatalog catalog;
    private final AtomicBoolean done = new AtomicBoolean();

    public GenAiObservabilityDownloader(CamelContext camelContext, DependencyDownloader downloader, CamelCatalog catalog) {
        this.camelContext = camelContext;
        this.downloader = downloader;
        this.catalog = catalog;
    }

    /**
     * Whether the label of a catalog model is of a GenAI component or library (it has the {@code ai} label).
     */
    public static boolean isGenAiLabel(String label) {
        if (label == null || label.isBlank()) {
            return false;
        }
        for (String token : label.split(",")) {
            if ("ai".equals(token.trim())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Called when a component is resolved: downloads camel-ai-observability, once, when it is a GenAI component.
     */
    public void onComponent(ComponentModel model) {
        if (model == null || !isGenAiLabel(model.getLabel()) || done.getAndSet(true)) {
            return;
        }
        OtherModel ai = catalog.otherModel(AI_OBSERVABILITY_NAME);
        if (ai == null || downloader.alreadyOnClasspath(ai.getGroupId(), ai.getArtifactId(), ai.getVersion())) {
            return;
        }
        downloader.downloadDependency(ai.getGroupId(), ai.getArtifactId(), ai.getVersion());
        // the routes resolve their components while Camel starts, before the dev consoles that the added JARs bring
        // are scanned (phase 2). A component resolved later, such as by a dynamic endpoint, needs a scan of its own
        // for the genai dev console.
        if (camelContext.isStarted() && Boolean.TRUE.equals(camelContext.isDevConsole())) {
            DevConsoleRegistry registry = camelContext.getCamelContextExtension().getContextPlugin(DevConsoleRegistry.class);
            if (registry != null) {
                registry.loadDevConsoles(true);
            }
        }
    }
}
