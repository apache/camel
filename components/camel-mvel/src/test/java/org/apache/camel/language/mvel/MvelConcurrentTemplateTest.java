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
package org.apache.camel.language.mvel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.camel.component.mvel.MvelEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Concurrent exchanges on an endpoint whose template is not compiled yet must all use the compiled template.
 */
public class MvelConcurrentTemplateTest extends CamelTestSupport {

    private static final int LINES = 500;
    private static final int THREADS = 8;
    private static final int ROUNDS = 30;

    @TempDir
    Path dir;

    @Test
    public void testConcurrentExchangesOnFreshTemplate() throws Exception {
        StringBuilder sb = new StringBuilder();
        StringBuilder expected = new StringBuilder();
        for (int i = 0; i < LINES; i++) {
            sb.append("line ").append(i).append(" @{body} @{header.foo}\n");
            expected.append("line ").append(i).append(" hello bar\n");
        }
        Path file = dir.resolve("concurrent.mvel");
        Files.writeString(file, sb.toString());

        String uri = "mvel:file:" + file.toAbsolutePath();
        MvelEndpoint endpoint = context.getEndpoint(uri, MvelEndpoint.class);

        List<Throwable> failures = new CopyOnWriteArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(THREADS);
        try {
            for (int round = 0; round < ROUNDS && failures.isEmpty(); round++) {
                // forget the compiled template so the next exchanges compile it again at the same time
                endpoint.clearContentCache();
                CyclicBarrier barrier = new CyclicBarrier(THREADS);
                List<Future<?>> futures = new ArrayList<>();
                for (int t = 0; t < THREADS; t++) {
                    futures.add(executor.submit(() -> {
                        try {
                            barrier.await(10, TimeUnit.SECONDS);
                            String out = template.requestBodyAndHeader(endpoint, "hello", "foo", "bar", String.class);
                            assertEquals(expected.toString(), out);
                        } catch (Throwable e) {
                            failures.add(e);
                        }
                    }));
                }
                for (Future<?> f : futures) {
                    f.get(30, TimeUnit.SECONDS);
                }
            }
        } finally {
            executor.shutdownNow();
        }

        assertTrue(failures.isEmpty(), () -> "Exchanges failed: " + failures);
    }
}
