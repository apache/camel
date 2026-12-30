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
package org.apache.camel.component.fhir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import ca.uhn.fhir.rest.api.EncodingEnum;
import ca.uhn.fhir.rest.client.api.IGenericClient;
import ca.uhn.fhir.rest.client.api.ServerValidationModeEnum;
import com.sun.net.httpserver.HttpServer;
import org.apache.camel.impl.DefaultCamelContext;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * The options that are set on the component must reach its endpoints.
 */
public class FhirComponentOptionsTest {

    private static final String URI = "fhir:read/resourceById?resourceClass=Patient&stringId=1";

    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private DefaultCamelContext context;
    private HttpServer server;
    private String serverUrl;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            byte[] body = "{\"resourceType\":\"Patient\",\"id\":\"1\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/fhir+json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        serverUrl = "http://" + server.getAddress().getHostString() + ":" + server.getAddress().getPort() + "/fhir";
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void stop() {
        context.stop();
        server.stop(0);
    }

    @Test
    void theAccessTokenOfTheComponentIsSent() {
        FhirConfiguration configuration = componentConfiguration();
        configuration.setAccessToken("mytoken");

        assertInstanceOf(Patient.class, readPatient(URI));
        assertEquals(List.of("Bearer mytoken"), authorizations);
    }

    @Test
    void theUsernameAndPasswordOfTheComponentAreSent() {
        FhirConfiguration configuration = componentConfiguration();
        configuration.setUsername("scott");
        configuration.setPassword("tiger");

        readPatient(URI);
        assertEquals(List.of("Basic c2NvdHQ6dGlnZXI="), authorizations);
    }

    @Test
    void theEndpointWinsOverTheComponent() {
        FhirConfiguration configuration = componentConfiguration();
        configuration.setAccessToken("mytoken");

        readPatient(URI + "&accessToken=other");
        assertEquals(List.of("Bearer other"), authorizations);
    }

    @Test
    void allOptionsReachTheEndpoint() {
        FhirConfiguration configuration = componentConfiguration();
        configuration.setProxyHost("proxy");
        configuration.setProxyPort(3128);
        configuration.setProxyUser("scott");
        configuration.setProxyPassword("tiger");
        configuration.setConnectionTimeout(1000);
        configuration.setSocketTimeout(2000);
        configuration.setEncoding("JSON");
        configuration.setSessionCookie("a=b");
        configuration.setPrettyPrint(true);

        FhirConfiguration actual = context.getEndpoint(URI, FhirEndpoint.class).getConfiguration();
        assertNotSame(configuration, actual);
        assertEquals(serverUrl, actual.getServerUrl());
        assertEquals("proxy", actual.getProxyHost());
        assertEquals(3128, actual.getProxyPort());
        assertEquals("scott", actual.getProxyUser());
        assertEquals("tiger", actual.getProxyPassword());
        assertEquals(1000, actual.getConnectionTimeout());
        assertEquals(2000, actual.getSocketTimeout());
        assertEquals(EncodingEnum.JSON, actual.getEncoding());
        assertEquals("a=b", actual.getSessionCookie());
        assertTrue(actual.isPrettyPrint());
        assertEquals(ServerValidationModeEnum.NEVER, actual.getValidationMode());
    }

    @Test
    void theClientOfTheComponentIsUsed() {
        IGenericClient client = mock(IGenericClient.class);
        componentConfiguration().setClient(client);

        assertSame(client, context.getEndpoint(URI, FhirEndpoint.class).getClient());
    }

    private FhirConfiguration componentConfiguration() {
        FhirConfiguration configuration = new FhirConfiguration();
        configuration.setServerUrl(serverUrl);
        configuration.setValidationMode("NEVER");
        context.getComponent("fhir", FhirComponent.class).setConfiguration(configuration);
        return configuration;
    }

    private Object readPatient(String uri) {
        return context.createProducerTemplate().requestBody(uri, (Object) null);
    }
}
