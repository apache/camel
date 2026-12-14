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
import java.util.stream.Stream;

import org.apache.camel.main.reload.OpenApiGeneratorReloadStrategy;
import org.apache.camel.startup.jfr.FlightRecorderStartupStepRecorder;
import org.apache.camel.support.startup.BacklogStartupStepRecorder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
        // the recording is saved in this directory
        main.addInitialProperty("camel.main.startupRecorderDir", dir.toString());
        // duration=-1: recording stops on main.stop(), which also verifies that
        // BaseMainSupport propagates startupRecorderDuration to the installed recorder
        main.addInitialProperty("camel.main.startupRecorderDuration", "-1");
        main.start();
        try {
            // the dev profile defaults to the backlog recorder, which must not replace the flight recorder
            FlightRecorderStartupStepRecorder recorder = assertInstanceOf(FlightRecorderStartupStepRecorder.class,
                    main.getCamelContext().getCamelContextExtension().getStartupStepRecorder());
            assertTrue(recorder.isStarted(), "the flight recorder should be started");
            assertTrue(recorder.isRecording());
            assertEquals("default", recorder.getRecordingProfile());
            assertEquals(-1, recorder.getStartupRecorderDuration());
        } finally {
            main.stop();
        }
        assertTrue(hasRecordingFile(), "the flight recorder should record to a file in " + dir);
    }

    @Test
    void jfrProfileInitialPropertyIsUsedByFlightRecorder() throws Exception {
        KameletMain main = new KameletMain();
        main.addInitialProperty("camel.jbang.jfr-profile", "profile");
        main.addInitialProperty("camel.main.startupRecorderDir", dir.toString());
        // duration=-1: recording stops on main.stop(), which also verifies that
        // BaseMainSupport propagates startupRecorderDuration to the installed recorder
        main.addInitialProperty("camel.main.startupRecorderDuration", "-1");
        main.start();
        try {
            FlightRecorderStartupStepRecorder recorder = assertInstanceOf(FlightRecorderStartupStepRecorder.class,
                    main.getCamelContext().getCamelContextExtension().getStartupStepRecorder());
            assertTrue(recorder.isStarted(), "the flight recorder should be started");
            assertTrue(recorder.isRecording());
            assertEquals("profile", recorder.getRecordingProfile());
            assertEquals(-1, recorder.getStartupRecorderDuration());
        } finally {
            main.stop();
        }
        assertTrue(hasRecordingFile(), "the flight recorder should record to a file in " + dir);
    }

    @Test
    void jfrDoesNotOverrideTheStartupRecorderOfTheUser() throws Exception {
        KameletMain main = new KameletMain();
        main.addInitialProperty("camel.jbang.jfr", "true");
        main.addInitialProperty("camel.main.startupRecorder", "backlog");
        main.addInitialProperty("camel.main.startupRecorderDir", dir.toString());
        main.start();
        try {
            assertInstanceOf(BacklogStartupStepRecorder.class,
                    main.getCamelContext().getCamelContextExtension().getStartupStepRecorder());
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

    private boolean hasRecordingFile() throws Exception {
        try (Stream<Path> files = Files.list(dir)) {
            return files.anyMatch(f -> f.getFileName().toString().startsWith("camel-recording"));
        }
    }
}
