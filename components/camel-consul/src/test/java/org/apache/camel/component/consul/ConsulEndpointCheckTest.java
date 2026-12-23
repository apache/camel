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

import org.apache.camel.Endpoint;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The checks of the endpoint and of the consumer.
 */
public class ConsulEndpointCheckTest extends CamelTestSupport {

    @Test
    public void testUnknownApiEndpointFails() {
        // a typo must not silently give a kv endpoint
        ResolveEndpointFailedException e
                = assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint("consul:kvv"));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().startsWith("Unknown Consul API: kvv."), cause.getMessage());
    }

    @Test
    public void testConsumerWithoutKeyNamesTheKeyOption() {
        Endpoint endpoint = context.getEndpoint("consul:event");

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> endpoint.createConsumer(exchange -> {
                }));
        // the consumer does not read the CamelConsulKey header: the message names the key option
        assertTrue(e.getMessage().startsWith("key must be specified on: consul://event"), e.getMessage());
    }
}
