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
package org.apache.camel.component.opensearch;

import org.apache.camel.CamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.hc.core5.http.HttpHost;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests for the host address parsing in OpensearchComponent, including IPv6 support and scheme rejection.
 */
class OpensearchHostAddressParsingTest {

    private CamelContext context;

    @BeforeEach
    void start() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void stop() {
        context.stop();
    }

    @Test
    void ipv4WithPort() {
        OpensearchEndpoint endpoint = resolveEndpoint("192.168.1.1:9200");
        HttpHost host = endpoint.getConfiguration().getHostAddressesList().get(0);
        assertEquals("192.168.1.1", host.getHostName());
        assertEquals(9200, host.getPort());
    }

    @Test
    void ipv4WithoutPort() {
        OpensearchEndpoint endpoint = resolveEndpoint("192.168.1.1");
        HttpHost host = endpoint.getConfiguration().getHostAddressesList().get(0);
        assertEquals("192.168.1.1", host.getHostName());
        assertEquals(9200, host.getPort());
    }

    @Test
    void ipv6WithPort() {
        OpensearchEndpoint endpoint = resolveEndpoint("[::1]:9200");
        HttpHost host = endpoint.getConfiguration().getHostAddressesList().get(0);
        assertEquals("::1", host.getHostName());
        assertEquals(9200, host.getPort());
    }

    @Test
    void ipv6WithoutPort() {
        OpensearchEndpoint endpoint = resolveEndpoint("[::1]");
        HttpHost host = endpoint.getConfiguration().getHostAddressesList().get(0);
        assertEquals("::1", host.getHostName());
        assertEquals(9200, host.getPort());
    }

    @Test
    void ipv6FullAddress() {
        OpensearchEndpoint endpoint = resolveEndpoint("[2001:db8::1]:9300");
        HttpHost host = endpoint.getConfiguration().getHostAddressesList().get(0);
        assertEquals("2001:db8::1", host.getHostName());
        assertEquals(9300, host.getPort());
    }

    @Test
    void ipv6MissingClosingBracketThrows() {
        assertThrows(ResolveEndpointFailedException.class, () -> resolveEndpoint("[::1:9200"));
    }

    @Test
    void hostnameWithSchemeSlashThrows() {
        assertThrows(ResolveEndpointFailedException.class, () -> resolveEndpoint("http://localhost:9200"));
    }

    @Test
    void multipleHosts() {
        OpensearchEndpoint endpoint = resolveEndpoint("os1:9200,os2:9300");
        assertEquals(2, endpoint.getConfiguration().getHostAddressesList().size());
        assertEquals("os1", endpoint.getConfiguration().getHostAddressesList().get(0).getHostName());
        assertEquals(9200, endpoint.getConfiguration().getHostAddressesList().get(0).getPort());
        assertEquals("os2", endpoint.getConfiguration().getHostAddressesList().get(1).getHostName());
        assertEquals(9300, endpoint.getConfiguration().getHostAddressesList().get(1).getPort());
    }

    @Test
    void enableSslSetsHttpsScheme() {
        OpensearchEndpoint endpoint = context.getEndpoint(
                "opensearch:test?hostAddresses=os1:9200&enableSSL=true", OpensearchEndpoint.class);
        HttpHost host = endpoint.getConfiguration().getHostAddressesList().get(0);
        assertEquals("https", host.getSchemeName());
    }

    private OpensearchEndpoint resolveEndpoint(String hostAddresses) {
        return context.getEndpoint(
                "opensearch:test?hostAddresses=" + hostAddresses, OpensearchEndpoint.class);
    }
}
