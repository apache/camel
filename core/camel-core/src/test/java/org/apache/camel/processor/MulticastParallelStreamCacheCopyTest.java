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
package org.apache.camel.processor;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.StreamCache;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.DataTypeAware;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies stream cache copying behavior for parallel Multicast branches (CAMEL-28421): rewinding before copy when
 * onPrepare reads the body, preserving DataType on copied bodies, rewinding copied stream caches after onPrepare, and
 * releasing copies registered on the parent exchange when a subsequent branch fails to copy.
 */
public class MulticastParallelStreamCacheCopyTest extends ContextTestSupport {

    private static final int SPOOL_THRESHOLD = 1024;
    private final AtomicInteger onPrepareCalls = new AtomicInteger();
    private final AtomicReference<StreamCache> secondBranchCopy = new AtomicReference<>();
    private final AtomicInteger secondBranchAvailableDuringThirdOnPrepare = new AtomicInteger(-1);

    @Test
    public void testOnPrepareThatReadsTheBody() throws Exception {
        String body = "<order>Hello World</order>";
        getMockEndpoint("mock:x").expectedBodiesReceived(body);
        getMockEndpoint("mock:y").expectedBodiesReceived(body);

        template.sendBody("direct:onPrepare", new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testOnPrepareThatReadsASpooledBody() throws Exception {
        String body = "0123456789".repeat(SPOOL_THRESHOLD);
        getMockEndpoint("mock:x").expectedBodiesReceived(body);
        getMockEndpoint("mock:y").expectedBodiesReceived(body);

        template.sendBody("direct:onPrepare",
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))));

        assertMockEndpointsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
    }

    @Test
    public void testPreservesDataType() throws Exception {
        String body = "<order>Hello World</order>";
        getMockEndpoint("mock:x").expectedBodiesReceived(body);
        getMockEndpoint("mock:x").expectedHeaderReceived("dataType", "xml:Order");
        getMockEndpoint("mock:y").expectedBodiesReceived(body);
        getMockEndpoint("mock:y").expectedHeaderReceived("dataType", "xml:Order");

        template.sendBody("direct:dataType",
                new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII))));

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testCopyRewoundAfterOnPrepareBeforeAnyBranchRuns() throws Exception {
        String body = "<order>Hello World</order>";
        onPrepareCalls.set(0);
        secondBranchCopy.set(null);
        secondBranchAvailableDuringThirdOnPrepare.set(-1);

        getMockEndpoint("mock:x").expectedBodiesReceived(body);
        getMockEndpoint("mock:y").expectedBodiesReceived(body);
        getMockEndpoint("mock:z").expectedBodiesReceived(body);

        template.sendBody("direct:onPrepareRewindCheck",
                new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)));

        assertMockEndpointsSatisfied();
        assertNotNull(secondBranchCopy.get());
        // Verified during branch 2's onPrepare (before any branch runs or StreamCachingAdvice resets anything)
        assertEquals(body.length(), secondBranchAvailableDuringThirdOnPrepare.get());
    }

    @Test
    public void testCopyOfABranchThatIsNeverSentIsReleased() throws Exception {
        String body = "0123456789".repeat(SPOOL_THRESHOLD);
        getMockEndpoint("mock:x").expectedMessageCount(0);
        getMockEndpoint("mock:y").expectedMessageCount(0);
        getMockEndpoint("mock:z").expectedMessageCount(0);

        assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:failingThirdCopy",
                        new BufferedInputStream(new ByteArrayInputStream(body.getBytes(StandardCharsets.US_ASCII)))));

        assertMockEndpointsSatisfied();
        await().atMost(10, TimeUnit.SECONDS).until(() -> spoolFiles() == 0);
    }

    private long spoolFiles() throws IOException {
        Path dir = testDirectory();
        if (!Files.exists(dir)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.count();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                context.setStreamCaching(true);
                context.setUseDataType(true);
                context.getStreamCachingStrategy().setSpoolEnabled(true);
                context.getStreamCachingStrategy().setSpoolDirectory(testDirectory().toFile());
                context.getStreamCachingStrategy().setSpoolThreshold(SPOOL_THRESHOLD);

                from("direct:onPrepare")
                        .multicast().parallelProcessing()
                        .onPrepare(e -> e.getIn().getBody(InputStream.class).readAllBytes())
                        .to("direct:x", "direct:y");

                from("direct:onPrepareRewindCheck")
                        .multicast().parallelProcessing()
                        .onPrepare(e -> {
                            int call = onPrepareCalls.getAndIncrement();
                            if (call == 1) {
                                secondBranchCopy.set(e.getIn().getBody(StreamCache.class));
                            } else if (call == 2) {
                                StreamCache previousCopy = secondBranchCopy.get();
                                secondBranchAvailableDuringThirdOnPrepare.set(((InputStream) previousCopy).available());
                            }
                            e.getIn().getBody(InputStream.class).readAllBytes();
                        })
                        .to("direct:x", "direct:y", "direct:z");

                from("direct:failingThirdCopy")
                        .process(e -> {
                            StreamCache original = e.getIn().getBody(StreamCache.class);
                            AtomicInteger copies = new AtomicInteger();
                            e.getIn().setBody(new StreamCache() {
                                @Override
                                public void reset() {
                                    original.reset();
                                }

                                @Override
                                public void writeTo(OutputStream os) throws IOException {
                                    original.writeTo(os);
                                }

                                @Override
                                public StreamCache copy(Exchange exchange) throws IOException {
                                    if (copies.incrementAndGet() == 2) {
                                        throw new IOException("Simulated copy failure on third branch");
                                    }
                                    return original.copy(exchange);
                                }

                                @Override
                                public boolean inMemory() {
                                    return original.inMemory();
                                }

                                @Override
                                public long length() {
                                    return original.length();
                                }

                                @Override
                                public long position() {
                                    return original.position();
                                }
                            });
                        })
                        .multicast().parallelProcessing()
                        .to("direct:x", "direct:y", "direct:z");

                from("direct:dataType")
                        .process(e -> ((DataTypeAware) e.getIn()).setDataType(new DataType("xml:Order")))
                        .multicast().parallelProcessing()
                        .to("direct:x", "direct:y");

                from("direct:x")
                        .process(e -> e.getMessage().setHeader("dataType",
                                String.valueOf(((DataTypeAware) e.getIn()).getDataType())))
                        .convertBodyTo(String.class)
                        .to("mock:x");

                from("direct:y")
                        .process(e -> e.getMessage().setHeader("dataType",
                                String.valueOf(((DataTypeAware) e.getIn()).getDataType())))
                        .convertBodyTo(String.class)
                        .to("mock:y");

                from("direct:z")
                        .process(e -> e.getMessage().setHeader("dataType",
                                String.valueOf(((DataTypeAware) e.getIn()).getDataType())))
                        .convertBodyTo(String.class)
                        .to("mock:z");
            }
        };
    }
}
