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
package org.apache.camel.component.azure.key.vault;

import org.apache.camel.console.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AzureKeyVaultManagerDevConsoleTest extends CamelTestSupport {

    @Test
    void testAzureSecretsConsoleNoPropertiesFunction() {
        DevConsole con = PluginHelper.getDevConsoleResolver(context).resolveDevConsole("azure-secrets");
        assertNotNull(con);
        assertEquals("camel", con.getGroup());
        assertEquals("azure-secrets", con.getId());

        String text = (String) con.call(DevConsole.MediaType.TEXT);
        assertNotNull(text);

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        assertNotNull(out);
        assertTrue(out.isEmpty());
    }

    @Test
    void testConsoleLoginMethodWithAzureIdentityEnabled() throws Exception {
        // Register a stub properties function that reports azureIdentityEnabled=true
        // without making real Azure calls
        KeyVaultPropertiesFunction stubFunction = new KeyVaultPropertiesFunction() {
            @Override
            public boolean isAzureIdentityEnabled() {
                return true;
            }

            @Override
            protected void doStart() {
                // skip Azure credential resolution — we are testing the console, not the function
            }
        };
        stubFunction.setCamelContext(context);
        context.getPropertiesComponent().addPropertiesFunction(stubFunction);
        stubFunction.start();

        AzureKeyVaultManagerDevConsole con = new AzureKeyVaultManagerDevConsole();
        con.setCamelContext(context);
        con.start();

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        assertNotNull(out);
        assertEquals("Azure Identity", out.get("login"));

        con.stop();
    }

    @Test
    void testConsoleLoginMethodWithClientIdClientSecret() throws Exception {
        // Register a stub properties function that reports azureIdentityEnabled=false
        KeyVaultPropertiesFunction stubFunction = new KeyVaultPropertiesFunction() {
            @Override
            public boolean isAzureIdentityEnabled() {
                return false;
            }

            @Override
            protected void doStart() {
                // skip Azure credential resolution
            }
        };
        stubFunction.setCamelContext(context);
        context.getPropertiesComponent().addPropertiesFunction(stubFunction);
        stubFunction.start();

        AzureKeyVaultManagerDevConsole con = new AzureKeyVaultManagerDevConsole();
        con.setCamelContext(context);
        con.start();

        JsonObject out = (JsonObject) con.call(DevConsole.MediaType.JSON);
        assertNotNull(out);
        assertEquals("Client Id/Client Secret", out.get("login"));

        con.stop();
    }
}
