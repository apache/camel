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
package org.apache.camel.support.processor.idempotent;

import java.nio.file.Path;

import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Conformance tests of the idempotent consumer model of {@code camel verify} (design/verify.adoc, CAMEL-28215): whether
 * a repository survives a crash, and whether it says it keeps its keys only in memory ({@link InMemoryStrategy}). A
 * crash does not stop the repository, so the first instance is still running when a new instance, as after the restart,
 * is started. The route with a crash is in {@code IdempotentConsumerCrashConformanceTest} of camel-core.
 */
class IdempotentRepositoryCrashConformanceTest {

    @TempDir
    Path dir;

    private IdempotentRepository first;
    private IdempotentRepository second;

    @AfterEach
    void stop() {
        if (first != null) {
            first.stop();
        }
        if (second != null) {
            second.stop();
        }
    }

    /**
     * Model: idempotent consumer, crash. Step: a file repository survives a crash: the key is written to the file when
     * it is added, so a new instance on the same file has it. It does not implement {@link InMemoryStrategy}.
     */
    @Test
    void fileRepositoryKeepsTheKeyForANewInstanceOnTheSameFile() {
        Path store = dir.resolve("store.dat");
        first = FileIdempotentRepository.fileIdempotentRepository(store.toFile());
        assertThat(first).isNotInstanceOf(InMemoryStrategy.class);
        first.start();
        assertThat(first.add("B")).isTrue();

        second = FileIdempotentRepository.fileIdempotentRepository(store.toFile());
        second.start();

        assertThat(second.contains("B")).isTrue();
        assertThat(second.add("B")).as("the key is a duplicate for the new instance").isFalse();
    }

    /**
     * Model: idempotent consumer, crash. Step: a memory repository does not survive a crash: a new instance does not
     * have the key. {@link KeyValueIdempotentRepository} with no repository set keeps its keys in memory, and says so.
     */
    @Test
    void memoryRepositoryDoesNotKeepTheKeyForANewInstance() {
        first = new KeyValueIdempotentRepository();
        assertThat(first).isInstanceOfSatisfying(InMemoryStrategy.class, s -> assertThat(s.isInMemory()).isTrue());
        first.start();
        assertThat(first.add("B")).isTrue();

        second = new KeyValueIdempotentRepository();
        second.start();

        assertThat(second.contains("B")).isFalse();
        assertThat(second.add("B")).as("the key is new for the new instance").isTrue();
    }
}
