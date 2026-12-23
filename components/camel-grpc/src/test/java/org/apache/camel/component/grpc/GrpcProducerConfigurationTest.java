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
package org.apache.camel.component.grpc;

import org.apache.camel.Endpoint;
import org.apache.camel.Producer;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GrpcProducerConfigurationTest extends CamelTestSupport {
    @Test
    void emptyHostPort() {
        assertThrows(IllegalArgumentException.class,
                () -> template.requestBody("grpc:/org.apache.camel.component.grpc.PingPong"));
    }

    @Test
    void emptyPort() {
        assertThrows(IllegalArgumentException.class,
                () -> template.requestBody("grpc:localhost/org.apache.camel.component.grpc.PingPong"));
    }

    @Test
    void invalidPort() {
        assertThrows(IllegalArgumentException.class,
                () -> template.requestBody("grpc:localhost:0/org.apache.camel.component.grpc.PingPong"));
    }

    @Test
    void googleAuthenticationWithoutServiceAccountResource() throws Exception {
        // the channel is set up with TLS, which is mandatory for GOOGLE authentication, but
        // serviceAccountResource is not given, so starting the producer must report that option as missing
        Endpoint endpoint = context.getEndpoint("grpc://localhost:1101/org.apache.camel.component.grpc.PingPong"
                                                + "?authenticationType=GOOGLE&negotiationType=TLS"
                                                + "&keyCertChainResource=file:src/test/resources/certs/client.pem"
                                                + "&keyResource=file:src/test/resources/certs/client.key");

        Producer producer = endpoint.createProducer();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, producer::start);
        assertEquals("serviceAccountResource must be specified", e.getMessage());
    }

    @Test
    void googleAuthenticationWithServerOnlyTls() throws Exception {
        // GOOGLE authentication needs TLS, but not a client certificate: the producer must get past the TLS setup
        // without keyCertChainResource and keyResource, and only then report the missing serviceAccountResource
        Endpoint endpoint = context.getEndpoint("grpc://localhost:1101/org.apache.camel.component.grpc.PingPong"
                                                + "?authenticationType=GOOGLE&negotiationType=TLS");

        Producer producer = endpoint.createProducer();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, producer::start);
        assertEquals("serviceAccountResource must be specified", e.getMessage());
    }

    @Test
    void tlsWithClientCertificateWithoutKey() throws Exception {
        Endpoint endpoint = context.getEndpoint("grpc://localhost:1101/org.apache.camel.component.grpc.PingPong"
                                                + "?negotiationType=TLS"
                                                + "&keyCertChainResource=file:src/test/resources/certs/client.pem");

        Producer producer = endpoint.createProducer();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, producer::start);
        assertTrue(e.getMessage().contains("keyResource"), e.getMessage());
    }

    @Test
    void tlsWithClientKeyWithoutCertificate() throws Exception {
        Endpoint endpoint = context.getEndpoint("grpc://localhost:1101/org.apache.camel.component.grpc.PingPong"
                                                + "?negotiationType=TLS"
                                                + "&keyResource=file:src/test/resources/certs/client.key");

        Producer producer = endpoint.createProducer();

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, producer::start);
        assertTrue(e.getMessage().contains("keyCertChainResource"), e.getMessage());
    }

    @Test
    void streamingWithoutStreamRepliesTo() {
        // the error must name the streamRepliesTo option, which the user has to set
        Endpoint endpoint = context.getEndpoint("grpc://localhost:1101/org.apache.camel.component.grpc.PingPong"
                                                + "?producerStrategy=STREAMING");

        IllegalStateException e = assertThrows(IllegalStateException.class, endpoint::createProducer);
        assertEquals("The streamRepliesTo property is mandatory when using the STREAMING mode", e.getMessage());
    }
}
