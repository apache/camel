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
package org.apache.camel.dsl.jbang.core.commands.tui;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class LaunchManagerTest {

    @Test
    void keepsRecipeSourceUntilTheLaunchedProcessExits(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("recipe.camel.yaml");
        Files.writeString(source, "- route: {}\n");

        TestProcess process = new TestProcess();
        LaunchManager.PendingLaunch launch = new LaunchManager.PendingLaunch("recipe", process, null, 0L, source);

        // A started route can still be opened by the TUI source console.
        launch.started = true;
        assertThat(Files.exists(source)).isTrue();

        launch.cleanupSourceWhenSafe();
        assertThat(Files.exists(source)).isTrue();

        // The onExit callback owns the final cleanup.
        process.finish();
        assertThat(process.onExit().isDone()).isTrue();
        assertThat(Files.exists(source)).isFalse();
    }

    private static final class TestProcess extends Process {
        private final CompletableFuture<Process> exit = new CompletableFuture<>();
        private volatile boolean alive = true;

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            exit.join();
            return 0;
        }

        @Override
        public int exitValue() {
            if (alive) {
                throw new IllegalThreadStateException("Process is still running");
            }
            return 0;
        }

        @Override
        public void destroy() {
            finish();
        }

        @Override
        public Process destroyForcibly() {
            finish();
            return this;
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public CompletableFuture<Process> onExit() {
            return exit;
        }

        void finish() {
            alive = false;
            exit.complete(this);
        }
    }
}
