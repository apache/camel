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
package org.apache.camel.component.platform.http.main;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.KeyStore;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.main.Main;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A global SSL configuration for clients only (camel.ssl without a key store) does not turn on TLS for the embedded
 * HTTP servers, as a server needs a certificate.
 */
class MainHttpServerGlobalSslTest {

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @RegisterExtension
    AvailablePortFinder.Port managementPort = AvailablePortFinder.find();

    private Main main;

    @AfterEach
    void stopMain() {
        if (main != null) {
            main.stop();
        }
    }

    @Test
    void trustStoreOnlyServesWithoutTls() throws Exception {
        createMain("camel.ssl.trustStore", "#bean:myTrust").start();

        assertEquals(200, get(port.getPort(), "/hello"));
        assertEquals(200, get(managementPort.getPort(), "/observe/info"));
    }

    @Test
    void endpointIdentificationOnlyServesWithoutTls() throws Exception {
        createMain("camel.ssl.endpointIdentificationAlgorithm", "HTTPS").start();

        assertEquals(200, get(port.getPort(), "/hello"));
        assertEquals(200, get(managementPort.getPort(), "/observe/info"));
    }

    @Test
    void trustStoreOnlyDoesNotTurnOffTheTlsThatIsAskedFor() throws Exception {
        createMain("camel.ssl.trustStore", "#bean:myTrust",
                "camel.server.useGlobalSslContextParameters", "true",
                "camel.management.useGlobalSslContextParameters", "true").start();

        // there is no certificate, so no connection works, and least of all one without TLS
        assertThrows(IOException.class, () -> get(port.getPort(), "/hello"));
        assertThrows(IOException.class, () -> get(managementPort.getPort(), "/observe/info"));
    }

    private Main createMain(String... properties) throws Exception {
        KeyStore trust = KeyStore.getInstance("PKCS12");
        trust.load(null, null);

        main = new Main();
        main.bind("myTrust", trust);
        main.configure().addRoutesBuilder(new RouteBuilder() {
            @Override
            public void configure() {
                from("platform-http:/hello").setBody().constant("Hello");
            }
        });
        main.addOverrideProperty("camel.ssl.enabled", "true");
        main.addOverrideProperty("camel.server.enabled", "true");
        main.addOverrideProperty("camel.server.port", Integer.toString(port.getPort()));
        main.addOverrideProperty("camel.management.enabled", "true");
        main.addOverrideProperty("camel.management.port", Integer.toString(managementPort.getPort()));
        main.addOverrideProperty("camel.management.infoEnabled", "true");
        for (int i = 0; i < properties.length; i += 2) {
            main.addOverrideProperty(properties[i], properties[i + 1]);
        }
        return main;
    }

    private static int get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create("http://localhost:" + port + path)).build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
    }
}
