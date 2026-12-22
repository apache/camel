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
package org.apache.camel.component.jgroups.raft;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.jgroups.raft.utils.NopStateMachine;
import org.jgroups.JChannel;
import org.jgroups.raft.Options;
import org.jgroups.raft.RaftHandle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The timeout headers are used also without the offset and length headers. The set never completes, so the producer
 * waits for it until the timeout.
 */
class JGroupsRaftProducerTimeoutTest extends JGroupsRaftAbstractTest {

    private static final String CLUSTER_NAME = "JGroupsRaftProducerTimeoutTest";
    private static final byte[] BODY = "MESSAGE".getBytes();

    private final List<CompletableFuture<byte[]>> pending = new CopyOnWriteArrayList<>();
    private final List<int[]> offsetsAndLengths = new CopyOnWriteArrayList<>();

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                RaftHandle handle = new RaftHandle(new JChannel("raft.xml").name("A"), new NopStateMachine()) {
                    @Override
                    public CompletableFuture<byte[]> setAsync(byte[] buf, int offset, int length, Options options) {
                        offsetsAndLengths.add(new int[] { offset, length });
                        CompletableFuture<byte[]> future = new CompletableFuture<>();
                        pending.add(future);
                        return future;
                    }
                }.raftId("A");
                JGroupsRaftComponent component = new JGroupsRaftComponent();
                component.setRaftHandle(handle);
                context.addComponent("jgroups-raft", component);

                from("direct:start").to("jgroups-raft:" + CLUSTER_NAME);
            }
        };
    }

    /**
     * Releases a producer that waits without a timeout, so the Camel context can stop.
     */
    @AfterEach
    void completePendingSets() {
        pending.forEach(future -> future.complete(new byte[0]));
    }

    @Test
    void shouldUseTimeoutWithoutOffsetAndLength() {
        Exchange result = sendAndAwait(exchange -> {
            exchange.getIn().setBody(BODY);
            exchange.getIn().setHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_TIMEOUT, 100L);
            exchange.getIn().setHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_TIMEUNIT, TimeUnit.MILLISECONDS);
        });

        assertInstanceOf(TimeoutException.class, result.getException(), String.valueOf(result.getException()));
        assertEquals(1, offsetsAndLengths.size());
        assertArrayEquals(new int[] { 0, BODY.length }, offsetsAndLengths.get(0));
    }

    @Test
    void shouldUseTimeoutWithOffsetAndLength() {
        Exchange result = sendAndAwait(exchange -> {
            exchange.getIn().setBody(BODY);
            exchange.getIn().setHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_OFFSET, 1);
            exchange.getIn().setHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_LENGTH, 3);
            exchange.getIn().setHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_TIMEOUT, 100L);
            exchange.getIn().setHeader(JGroupsRaftConstants.HEADER_JGROUPSRAFT_SET_TIMEUNIT, TimeUnit.MILLISECONDS);
        });

        assertInstanceOf(TimeoutException.class, result.getException(), String.valueOf(result.getException()));
        assertEquals(1, offsetsAndLengths.size());
        assertArrayEquals(new int[] { 1, 3 }, offsetsAndLengths.get(0));
    }

    private Exchange sendAndAwait(Processor processor) {
        CompletableFuture<Exchange> future = template.asyncSend("direct:start", processor);
        // without the timeout, the producer would wait for the set forever
        await().atMost(20, TimeUnit.SECONDS).until(future::isDone);
        Exchange result = future.join();
        assertNotNull(result);
        return result;
    }
}
