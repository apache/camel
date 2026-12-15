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
package org.apache.camel.component.netty.http;

import org.apache.camel.FailedToStartRouteException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NettyHttpTwoRoutesValidateBootstrapConfigurationTest extends BaseNettyTestSupport {

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testTwoRoutes() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:http://0.0.0.0:{{port}}/foo?reconnect=false")
                        .to("mock:foo")
                        .transform().constant("Bye World");

                // we cannot have a 2nd route on same port with different option that the 1st route
                from("netty-http:http://0.0.0.0:{{port}}/bar?reconnect=true")
                        .to("mock:bar")
                        .transform().constant("Bye Camel");
            }
        });
        assertFailsToStart();
    }

    @Test
    public void testDifferentMaxHeaderSize() throws Exception {
        addTwoRoutes("http", "", "?maxHeaderSize=16384");
        String message = assertFailsToStart();
        assertTrue(message.contains("maxHeaderSize=8192"), message);
        assertTrue(message.contains("maxHeaderSize=16384"), message);
    }

    @Test
    public void testDifferentChunkedMaxContentLength() throws Exception {
        addTwoRoutes("http", "?chunkedMaxContentLength=1024", "?chunkedMaxContentLength=2048");
        String message = assertFailsToStart();
        assertTrue(message.contains("chunkedMaxContentLength=1024"), message);
        assertTrue(message.contains("chunkedMaxContentLength=2048"), message);
    }

    @Test
    public void testDifferentEnabledProtocols() throws Exception {
        addTwoRoutes("http", "?enabledProtocols=TLSv1.2,TLSv1.3", "?enabledProtocols=TLSv1.3");
        String message = assertFailsToStart();
        assertTrue(message.contains("enabledProtocols='TLSv1.3'"), message);
    }

    @Test
    public void testTrustStoreOnlyOnSecondRoute() throws Exception {
        String ssl = "?ssl=true&passphrase=changeit&keyStoreResource=jsse/localhost.p12";
        addTwoRoutes("https", ssl, ssl + "&trustStoreResource=jsse/localhost.p12");
        String message = assertFailsToStart();
        assertTrue(message.contains("trustStoreResource='null'"), message);
        // the passphrase is not part of the message
        assertFalse(message.contains("changeit"), message);
    }

    @Test
    public void testIdenticalOptions() throws Exception {
        String options = "?maxHeaderSize=16384&chunkedMaxContentLength=2048&enabledProtocols=TLSv1.3";
        addTwoRoutes("http", options, options);
        context.start();

        assertEquals("Bye World", template.requestBody("netty-http:http://localhost:{{port}}/foo", "Hello", String.class));
        assertEquals("Bye Camel", template.requestBody("netty-http:http://localhost:{{port}}/bar", "Hello", String.class));
    }

    private void addTwoRoutes(String scheme, String fooOptions, String barOptions) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("netty-http:" + scheme + "://0.0.0.0:{{port}}/foo" + fooOptions)
                        .to("mock:foo")
                        .transform().constant("Bye World");

                from("netty-http:" + scheme + "://0.0.0.0:{{port}}/bar" + barOptions)
                        .to("mock:bar")
                        .transform().constant("Bye Camel");
            }
        });
    }

    private String assertFailsToStart() {
        FailedToStartRouteException e = assertThrows(FailedToStartRouteException.class,
                () -> context.start(),
                "Should have thrown exception");
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
        String message = e.getCause().getMessage();
        assertTrue(message.startsWith("Bootstrap configuration must be identical when adding additional consumer"), message);
        return message;
    }

}
