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
package org.apache.camel.component.amqp;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.CatalogCamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.jms.JmsConfiguration;
import org.apache.camel.component.jms.JmsEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.apache.qpid.jms.JmsConnectionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The includeAmqpAnnotations option with an AMQPConfiguration and with a plain JmsConfiguration, and the metadata of
 * the component options. No broker is needed, as no connection is opened.
 */
public class AMQPIncludeAmqpAnnotationsTest {

    private CamelContext context;

    @BeforeEach
    public void createContext() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    public void stopContext() {
        context.stop();
    }

    @Test
    public void testEndpointOptionWithAmqpConfiguration() {
        context.addComponent("amqp-test", new AMQPComponent(new JmsConnectionFactory("amqp://localhost:5672")));

        JmsEndpoint endpoint = context.getEndpoint("amqp-test:queue:foo?includeAmqpAnnotations=true", JmsEndpoint.class);
        AMQPConfiguration configuration = assertInstanceOf(AMQPConfiguration.class, endpoint.getConfiguration());
        assertTrue(configuration.isIncludeAmqpAnnotations());
    }

    @Test
    public void testEndpointOptionWithPlainJmsConfiguration() {
        context.addComponent("amqp-test",
                new AMQPComponent(new JmsConfiguration(new JmsConnectionFactory("amqp://localhost:5672"))));

        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("amqp-test:queue:foo?includeAmqpAnnotations=true"));
        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(cause.getMessage().contains("includeAmqpAnnotations"), cause.getMessage());
        assertTrue(cause.getMessage().contains(JmsConfiguration.class.getName()), cause.getMessage());

        // false is the default, and needs no AMQPConfiguration
        JmsEndpoint endpoint = context.getEndpoint("amqp-test:queue:bar?includeAmqpAnnotations=false", JmsEndpoint.class);
        assertFalse(endpoint.getConfiguration() instanceof AMQPConfiguration);
    }

    @Test
    public void testComponentOptionWithPlainJmsConfiguration() {
        AMQPComponent component
                = new AMQPComponent(new JmsConfiguration(new JmsConnectionFactory("amqp://localhost:5672")));

        IllegalArgumentException e
                = assertThrows(IllegalArgumentException.class, () -> component.setIncludeAmqpAnnotations(true));
        assertTrue(e.getMessage().contains("includeAmqpAnnotations"), e.getMessage());

        component.setIncludeAmqpAnnotations(false);
        assertFalse(component.isIncludeAmqpAnnotations());
    }

    @Test
    public void testComponentOptionMetadata() throws Exception {
        JsonObject json
                = (JsonObject) Jsoner.deserialize(((CatalogCamelContext) context).getComponentParameterJsonSchema("amqp"));
        Map<String, Object> options = json.getMap("componentProperties");

        assertEquals("consumer,advanced", option(options, "includeAmqpAnnotations").getString("label"));

        assertEquals("localhost", option(options, "host").get("defaultValue"));
        assertEquals(5672, option(options, "port").getInteger("defaultValue"));
        assertEquals(Boolean.TRUE, option(options, "useTopicPrefix").getBoolean("defaultValue"));

        for (String name : new String[] {
                "useSsl", "keyStoreLocation", "keyStoreType", "keyStorePassword", "trustStoreLocation", "trustStoreType",
                "trustStorePassword" }) {
            assertEquals("security", option(options, name).getString("label"), name);
        }
    }

    private static JsonObject option(Map<String, Object> options, String name) {
        return (JsonObject) options.get(name);
    }
}
