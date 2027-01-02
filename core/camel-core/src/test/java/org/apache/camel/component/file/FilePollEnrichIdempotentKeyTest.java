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
package org.apache.camel.component.file;

import java.util.concurrent.TimeUnit;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The aggregation strategy returns the original exchange, which does not have the idempotent key of the polled file, or
 * has the key of another file. The key of the polled file must still be the one that is added or removed when the
 * original exchange completes.
 */
public class FilePollEnrichIdempotentKeyTest extends ContextTestSupport {

    private final KeyValueIdempotentRepository repo = new KeyValueIdempotentRepository();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @BeforeEach
    public void bindRepository() {
        repo.start();
        context.getRegistry().bind("repo", repo);
    }

    @Test
    public void testFailedFileIsPolledAgain() throws Exception {
        addRoute("direct:enrich", "");
        template.sendBodyAndHeader(fileUri("data"), "Hello World", Exchange.FILE_NAME, "hello.txt");

        Exchange failed = template.request("direct:enrich", e -> e.getMessage().setHeader("fail", true));
        assertEquals("Forced", failed.getException().getMessage());
        assertFalse(repo.contains("hello.txt-data"), "the key must be removed, so the file can be polled again");
        assertFileExists(testFile("data/hello.txt"));

        Exchange retried = template.request("direct:enrich", e -> {
        });
        assertNull(retried.getException());
        assertFileExists(testFile("data/.camel/hello.txt"));
        assertTrue(repo.contains("hello.txt-data"));
    }

    @Test
    public void testKeyOfTheOuterFileIsNotUsed() throws Exception {
        // the original exchange is from a file consumer, and has the key of its own file
        addRoute(fileUri("outer?initialDelay=0&delay=10&idempotent=true&idempotentKey=${file:name}-outer"),
                "&idempotentEager=false");
        template.sendBodyAndHeader(fileUri("data"), "Hello World", Exchange.FILE_NAME, "hello.txt");
        template.sendBodyAndHeader(fileUri("outer"), "Outer", Exchange.FILE_NAME, "outer.txt");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertFileExists(testFile("data/.camel/hello.txt")));
        // the key is added before the file is moved
        assertTrue(repo.contains("hello.txt-data"), "the key of the polled file must be added");
        assertFalse(repo.contains("outer.txt-outer"), "the key of the outer file belongs to another repository");
    }

    private void addRoute(String from, String options) throws Exception {
        String uri = fileUri("data?initialDelay=0&delay=10&idempotent=true&idempotentRepository=#repo"
                             + "&idempotentKey=${file:name}-data" + options);
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(from).pollEnrich(uri, 10000, (oldExchange, newExchange) -> oldExchange)
                        .process(e -> {
                            if (e.getMessage().getHeader("fail", false, boolean.class)) {
                                throw new IllegalArgumentException("Forced");
                            }
                        });
            }
        });
        context.start();
    }
}
