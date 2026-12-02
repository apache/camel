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
package org.apache.camel.component.cyberark.vault;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

import com.sun.net.httpserver.HttpServer;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.vault.CyberArkVaultConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The camel.vault.cyberark.secrets option pre-populates the tracked secrets in the properties function so callers can
 * inspect them before the first apply() call.
 */
class CyberArkVaultPropertiesFunctionSecretsTest extends CamelTestSupport {

    private HttpServer conjur;

    @BeforeEach
    void startConjur() throws IOException {
        conjur = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        conjur.createContext("/authn/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, "access-token");
        });
        conjur.createContext("/secrets/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, "secret-value");
        });
        conjur.start();
    }

    @AfterEach
    void stopConjur() {
        if (conjur != null) {
            conjur.stop(0);
        }
    }

    @Test
    void secretsOptionPrePopulatesTrackedSecrets() throws Exception {
        CyberArkVaultConfiguration config = new CyberArkVaultConfiguration();
        config.setUrl("http://localhost:" + conjur.getAddress().getPort());
        config.setAccount("myaccount");
        config.setUsername("admin");
        config.setApiKey("my-api-key");
        config.setSecrets("db/password, app/token");
        context.getVaultConfiguration().setCyberArkVaultConfiguration(config);

        CyberArkVaultPropertiesFunction function = new CyberArkVaultPropertiesFunction();
        function.setCamelContext(context);
        function.start();
        try {
            // Before any apply() call, both secrets configured via camel.vault.cyberark.secrets must be tracked
            assertTrue(function.getSecrets().contains("db/password"),
                    "db/password must be tracked before any apply() call");
            assertTrue(function.getSecrets().contains("app/token"),
                    "app/token must be tracked before any apply() call");
        } finally {
            function.stop();
        }
    }

    private static void respond(com.sun.net.httpserver.HttpExchange exchange, int status, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
