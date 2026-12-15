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
package org.apache.camel.component.solr;

import java.util.Arrays;
import java.util.List;

import org.apache.camel.CamelContext;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.solr.client.solrj.SolrClient;
import org.apache.solr.client.solrj.impl.HttpJdkSolrClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The username and password options must be set together for the client that Camel creates, and the metadata of the
 * component (labels, defaults, category) as Camel reads it at runtime. The CamelContext is not started in most tests,
 * so that looking up the endpoint does not start it, and the test calls {@link SolrEndpoint#createSolrClient()}, which
 * the endpoint calls at startup.
 */
public class SolrCredentialsAndMetadataTest {

    @Test
    public void usernameWithoutPasswordFails() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://localhost:8983?username=admin", SolrEndpoint.class);
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::createSolrClient);
            assertTrue(e.getMessage().contains("The username option is set, but the password option is not"),
                    e.getMessage());
        }
    }

    @Test
    public void passwordOfTheComponentWithoutUsernameFails() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrComponent component = new SolrComponent(context);
            component.setPassword("secret");
            context.addComponent("solr", component);

            SolrEndpoint endpoint = context.getEndpoint("solr://localhost:8983", SolrEndpoint.class);
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::createSolrClient);
            assertTrue(e.getMessage().contains("The password option is set, but the username option is not"),
                    e.getMessage());
        }
    }

    @Test
    public void userInfoWithoutPasswordFails() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrEndpoint endpoint = context.getEndpoint("solr://admin@localhost:8983", SolrEndpoint.class);
            assertEquals("admin", endpoint.getConfiguration().getUsername());
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, endpoint::createSolrClient);
            assertTrue(e.getMessage().contains("The username option is set, but the password option is not"),
                    e.getMessage());
        }
    }

    @Test
    public void routeWithUsernameWithoutPasswordFailsAtStartup() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to("solr://localhost:8983?username=admin");
                }
            });

            Exception e = assertThrows(Exception.class, context::start);
            IllegalArgumentException cause = ObjectHelper.getException(IllegalArgumentException.class, e);
            assertNotNull(cause, "Expected an IllegalArgumentException as cause of " + e);
            assertTrue(cause.getMessage().contains("password option is not"), cause.getMessage());
        }
    }

    @Test
    public void usernameOfTheComponentAndPasswordOfTheEndpointCreateTheClient() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SolrComponent component = new SolrComponent(context);
            component.setUsername("admin");
            context.addComponent("solr", component);

            SolrEndpoint endpoint = context.getEndpoint("solr://localhost:8983?password=secret", SolrEndpoint.class);
            try (SolrClient client = endpoint.createSolrClient()) {
                assertInstanceOf(HttpJdkSolrClient.class, client);
            }
        }
    }

    @Test
    public void usernameWithoutPasswordIsNotCheckedForASolrClientThatIsSet() throws Exception {
        try (CamelContext context = new DefaultCamelContext();
             SolrClient solrClient = new HttpJdkSolrClient.Builder("http://localhost:8983/solr").build()) {
            context.getRegistry().bind("mySolrClient", solrClient);
            SolrEndpoint endpoint = context.getEndpoint("solr://localhost:8983?username=admin&solrClient=#mySolrClient",
                    SolrEndpoint.class);
            assertDoesNotThrow(endpoint::start);
            assertSame(solrClient, endpoint.getSolrClient());
            endpoint.stop();
        }
    }

    @Test
    public void componentPortDefaultsTo8983() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            assertEquals(8983, new SolrComponent(context).getPort());
            JsonObject port = option(schema(context), "componentProperties", "port");
            assertEquals("8983", port.getString("defaultValue"));
        }
    }

    @Test
    public void endpointTimeoutsShowTheDefaultsOfTheComponent() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JsonObject properties = schema(context).getMap("properties");
            assertEquals(String.valueOf(SolrConstants.DEFAULT_REQUEST_TIMEOUT),
                    option(properties, "requestTimeout").getString("defaultValue"));
            assertEquals(String.valueOf(SolrConstants.DEFAULT_CONNECT_TIMEOUT),
                    option(properties, "connectionTimeout").getString("defaultValue"));

            SolrEndpoint endpoint = context.getEndpoint("solr://localhost:8983", SolrEndpoint.class);
            assertEquals((long) SolrConstants.DEFAULT_REQUEST_TIMEOUT, endpoint.getConfiguration().getRequestTimeout());
            assertEquals((long) SolrConstants.DEFAULT_CONNECT_TIMEOUT, endpoint.getConfiguration().getConnectionTimeout());
        }
    }

    @Test
    public void everyEndpointOptionHasTheProducerLabel() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JsonObject properties = schema(context).getMap("properties");
            for (String name : properties.keySet()) {
                List<String> labels = Arrays.asList(option(properties, name).getString("label").split(","));
                assertTrue(labels.contains("producer"), name + " has the label " + labels);
            }
            for (String name : new String[] {
                    "username", "password", "enableSSL", "certificatePath", "sslContextParameters" }) {
                assertEquals("producer,security", option(properties, name).getString("label"), name);
            }
            assertEquals("producer,advanced", option(properties, "solrClient").getString("label"));
        }
    }

    @Test
    public void categoryIsOnlySearch() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JsonObject component = schema(context).getMap("component");
            assertEquals("search", component.getString("label"));
            assertEquals("solr:host:port/basePath", component.getString("syntax"));
        }
    }

    private static JsonObject option(JsonObject options, String name) {
        return options.getMap(name);
    }

    private static JsonObject option(JsonObject schema, String section, String name) {
        JsonObject options = schema.getMap(section);
        return options.getMap(name);
    }

    private static JsonObject schema(CamelContext context) throws Exception {
        String json = ((CatalogCamelContext) context).getComponentParameterJsonSchema("solr");
        return (JsonObject) Jsoner.deserialize(json);
    }
}
