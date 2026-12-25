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
package org.apache.camel.component.lumberjack;

import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies how the host and the port are read from the endpoint URI, including an IPv6 address literal in brackets.
 */
public class LumberjackEndpointUriTest extends CamelTestSupport {

    @Test
    public void hostAndPort() {
        LumberjackEndpoint endpoint = context.getEndpoint("lumberjack:localhost:5045", LumberjackEndpoint.class);
        assertEquals("localhost", endpoint.getHost());
        assertEquals(5045, endpoint.getPort());
    }

    @Test
    public void hostWithDefaultPort() {
        LumberjackEndpoint endpoint = context.getEndpoint("lumberjack:0.0.0.0", LumberjackEndpoint.class);
        assertEquals("0.0.0.0", endpoint.getHost());
        assertEquals(LumberjackComponent.DEFAULT_PORT, endpoint.getPort());
    }

    @Test
    public void ipv6HostAndPort() {
        LumberjackEndpoint endpoint = context.getEndpoint("lumberjack:[::1]:5046", LumberjackEndpoint.class);
        assertEquals("::1", endpoint.getHost());
        assertEquals(5046, endpoint.getPort());
    }

    @Test
    public void ipv6HostWithDefaultPort() {
        LumberjackEndpoint endpoint = context.getEndpoint("lumberjack:[::]", LumberjackEndpoint.class);
        assertEquals("::", endpoint.getHost());
        assertEquals(LumberjackComponent.DEFAULT_PORT, endpoint.getPort());
    }

    @Test
    public void ipv6HostWithoutBracketsGivesClearError() {
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("lumberjack:fe80::1:5044"));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("enclose an IPv6 address in brackets"), cause.getMessage());
    }
}
