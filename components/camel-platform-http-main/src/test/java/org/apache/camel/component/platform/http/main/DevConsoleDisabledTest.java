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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelContext;
import org.apache.camel.console.DevConsoleRegistry;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.console.DefaultDevConsoleRegistry;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.test.AvailablePortFinder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * When the management server has the developer console enabled but the CamelContext has not, /q/dev answers with a hint
 * and must stop there: no console is called.
 */
class DevConsoleDisabledTest {

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    private final CountingDevConsole console = new CountingDevConsole();
    private CamelContext camelContext;
    private ManagementHttpServer server;

    @BeforeEach
    void setUp() {
        camelContext = new DefaultCamelContext();
        // dev console is NOT enabled on the CamelContext
        camelContext.setDevConsole(false);

        DefaultDevConsoleRegistry registry = new DefaultDevConsoleRegistry(camelContext);
        registry.register(console);
        camelContext.getCamelContextExtension().addContextPlugin(DevConsoleRegistry.class, registry);

        camelContext.start();

        server = new ManagementHttpServer();
        server.setCamelContext(camelContext);
        server.setHost("localhost");
        server.setPort(port.getPort());
        server.setPath("/");
        server.setDevConsoleEnabled(true);
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
        if (camelContext != null) {
            camelContext.stop();
        }
    }

    @Test
    void testDevConsoleNotEnabledOnCamelContext() throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create("http://localhost:" + port.getPort() + "/q/dev/counting"))
                .build();

        HttpResponse<String> response = HttpClient.newBuilder().build().send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .isEqualTo("Developer Console is not enabled on CamelContext."
                           + " Set camel.main.devConsoleEnabled=true in application.properties");
        assertThat(console.calls).hasValue(0);
    }

    private static class CountingDevConsole extends AbstractDevConsole {

        private final AtomicInteger calls = new AtomicInteger();

        CountingDevConsole() {
            super("camel", "counting", "Counting", "Counts how often it is called");
        }

        @Override
        protected String doCallText(Map<String, Object> options) {
            calls.incrementAndGet();
            return "called";
        }

        @Override
        protected Map<String, Object> doCallJson(Map<String, Object> options) {
            calls.incrementAndGet();
            return Map.of("called", true);
        }
    }
}
