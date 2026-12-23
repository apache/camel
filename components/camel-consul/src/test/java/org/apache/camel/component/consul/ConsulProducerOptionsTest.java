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

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.component.consul.endpoint.ConsulKeyValueActions;
import org.apache.camel.component.consul.endpoint.ConsulSessionActions;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.kiwiproject.consul.Consul;
import org.kiwiproject.consul.KeyValueClient;
import org.kiwiproject.consul.SessionClient;
import org.kiwiproject.consul.model.kv.ImmutableValue;
import org.kiwiproject.consul.model.kv.Value;
import org.kiwiproject.consul.option.ConsistencyMode;
import org.kiwiproject.consul.option.ImmutableQueryOptions;
import org.kiwiproject.consul.option.QueryOptions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The producers apply the datacenter option and the query options of the CamelConsulOptions header.
 */
public class ConsulProducerOptionsTest extends CamelTestSupport {

    private final KeyValueClient keyValueClient = mock(KeyValueClient.class);
    private final SessionClient sessionClient = mock(SessionClient.class);

    @BindToRegistry("consul")
    public Consul consul() {
        Consul consul = mock(Consul.class);
        when(consul.keyValueClient()).thenReturn(keyValueClient);
        when(consul.sessionClient()).thenReturn(sessionClient);
        return consul;
    }

    @Test
    public void testSessionUsesDatacenterOption() {
        String uri = "consul:session?consulClient=#consul&datacenter=dc2&action=" + ConsulSessionActions.LIST;

        send(uri, Map.of());
        verify(sessionClient).listSessions("dc2");

        // the header overrides the option
        send(uri, Map.of(ConsulConstants.CONSUL_DATACENTER, "dc3"));
        verify(sessionClient).listSessions("dc3");

        send("consul:session?consulClient=#consul&datacenter=dc2&action=" + ConsulSessionActions.DESTROY,
                Map.of(ConsulConstants.CONSUL_SESSION, "session-1"));
        verify(sessionClient).destroySession("session-1", "dc2");
    }

    @Test
    public void testGetValueAsStringUsesQueryOptions() {
        QueryOptions options = ImmutableQueryOptions.builder().datacenter("dc2").consistencyMode(ConsistencyMode.CONSISTENT)
                .build();
        when(keyValueClient.getValue("camel/key", options)).thenReturn(Optional.of(value("camel/key", "hello")));

        Exchange out = send("consul:kv?consulClient=#consul&key=camel/key&valueAsString=true&action="
                            + ConsulKeyValueActions.GET_VALUE,
                Map.of(ConsulConstants.CONSUL_OPTIONS, options));

        assertEquals("hello", out.getMessage().getBody());
        assertEquals(true, out.getMessage().getHeader(ConsulConstants.CONSUL_RESULT));
    }

    @Test
    public void testGetValuesAsStringUsesQueryOptions() {
        QueryOptions options = ImmutableQueryOptions.builder().datacenter("dc2").build();
        when(keyValueClient.getValues("camel", options))
                .thenReturn(List.of(value("camel/a", "a"), value("camel/b", null), value("camel/c", "c")));

        Exchange out = send("consul:kv?consulClient=#consul&key=camel&valueAsString=true&action="
                            + ConsulKeyValueActions.GET_VALUES,
                Map.of(ConsulConstants.CONSUL_OPTIONS, options));

        // as the client does, a key without value is left out
        assertEquals(List.of("a", "c"), out.getMessage().getBody());
    }

    private static Value value(String key, String value) {
        ImmutableValue.Builder builder = ImmutableValue.builder()
                .key(key)
                .createIndex(1)
                .modifyIndex(1)
                .lockIndex(0)
                .flags(0);
        if (value != null) {
            builder.value(Base64.getEncoder().encodeToString(value.getBytes()));
        }
        return builder.build();
    }

    private Exchange send(String uri, Map<String, Object> headers) {
        Exchange out = template.request(uri, e -> e.getMessage().setHeaders(headers));
        if (out.getException() != null) {
            throw new AssertionError("The exchange failed", out.getException());
        }
        return out;
    }
}
