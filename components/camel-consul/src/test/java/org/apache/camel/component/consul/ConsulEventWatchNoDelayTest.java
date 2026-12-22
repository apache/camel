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
package org.apache.camel.component.consul;

import java.math.BigInteger;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.kiwiproject.consul.Consul;
import org.kiwiproject.consul.EventClient;
import org.kiwiproject.consul.async.EventResponseCallback;
import org.kiwiproject.consul.model.ImmutableEventResponse;
import org.kiwiproject.consul.option.QueryOptions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The event consumer runs the next blocking query at once: the query itself waits up to blockSeconds for an event.
 */
public class ConsulEventWatchNoDelayTest extends CamelTestSupport {

    private static final String EVENT = "camel-watch-no-delay";

    private final EventClient eventClient = mock(EventClient.class);
    private final List<EventResponseCallback> queries = new CopyOnWriteArrayList<>();

    @BindToRegistry("consul")
    public Consul consul() {
        Consul consul = mock(Consul.class);
        when(consul.eventClient()).thenReturn(eventClient);
        // the queries stay pending: the test answers them
        doAnswer(inv -> {
            queries.add(inv.getArgument(2));
            return null;
        }).when(eventClient).listEvents(eq(EVENT), any(QueryOptions.class), any(EventResponseCallback.class));
        return consul;
    }

    @Test
    public void testQueriesWithoutDelay() {
        // blockSeconds is 5 minutes: the first query must not wait for it
        verify(eventClient, timeout(10000).times(1)).listEvents(eq(EVENT), any(QueryOptions.class),
                any(EventResponseCallback.class));

        // and an answer starts the next query at once
        queries.get(0).onComplete(ImmutableEventResponse.builder().index(BigInteger.ONE).build());
        verify(eventClient, timeout(10000).times(2)).listEvents(eq(EVENT), any(QueryOptions.class),
                any(EventResponseCallback.class));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                fromF("consul:event?key=%s&blockSeconds=300&consulClient=#consul", EVENT)
                        .to("mock:event");
            }
        };
    }
}
