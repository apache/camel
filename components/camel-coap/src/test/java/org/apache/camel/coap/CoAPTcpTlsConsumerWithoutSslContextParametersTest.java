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
package org.apache.camel.coap;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A coaps+tcp consumer without sslContextParameters fails to start with a clear message.
 */
public class CoAPTcpTlsConsumerWithoutSslContextParametersTest extends CoAPTestSupport {

    @Test
    void consumerWithoutSslContextParametersFailsToStart() {
        Exception e = assertThrows(Exception.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                fromF("coaps+tcp://localhost:%d/hello", PORT.getPort()).setBody(constant("Hello"));
            }
        }));
        IllegalStateException cause = ObjectHelper.getException(IllegalStateException.class, e);
        assertNotNull(cause, "Expected an IllegalStateException, got: " + e);
        assertTrue(cause.getMessage().startsWith("The sslContextParameters option must be configured for a coaps+tcp"),
                cause.getMessage());
    }
}
