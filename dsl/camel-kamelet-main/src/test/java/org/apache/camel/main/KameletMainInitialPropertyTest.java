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

import java.nio.file.Files;
import java.nio.file.Path;

import org.apache.camel.main.reload.OpenApiGeneratorReloadStrategy;
import org.apache.camel.spi.StartupStepRecorder;
import org.apache.camel.startup.jfr.FlightRecorderStartupStepRecorder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Tests for KameletMain initial property handling — the keys read by createCamelContext().
 */
public class KameletMainInitialPropertyTest {

    @TempDir
    Path dir;

    @Test
    void jfrTrueInitialPropertyInstallsFlightRecorder() throws Exception {
        KameletMain main = new KameletMain();
        main.addInitialProperty("camel.jbang.jfr", "true");
        // RunPipeline also sets camel.main.startupRecorder so BaseMainSupport auto-discovers JFR
        main.addInitialProperty("camel.main.startupRecorder", "jfr");
        main.start();
        try {
            StartupStepRecorder recorder
                    = main.getCamelContext().getCamelContextExtension().getStartupStepRecorder();
            assertInstanceOf(FlightRecorderStartupStepRecorder.class, recorder);
        } finally {
            main.stop();
        }
    }

    @Test
    void openApiInitialPropertyWithReloadDirectoryRegistersReloadStrategy() throws Exception {
        Path openapiFile = dir.resolve("openapi.yaml");
        Files.writeString(openapiFile, "openapi: '3.0'");
        Path reloadDir = dir.resolve("routes");
        Files.createDirectories(reloadDir);

        KameletMain main = new KameletMain();
        main.addInitialProperty("camel.jbang.openApi", openapiFile.toString());
        main.addInitialProperty("camel.main.routesReloadDirectory", reloadDir.toString());
        main.start();
        try {
            OpenApiGeneratorReloadStrategy strategy
                    = main.getCamelContext().hasService(OpenApiGeneratorReloadStrategy.class);
            assertNotNull(strategy);
        } finally {
            main.stop();
        }
    }
}
