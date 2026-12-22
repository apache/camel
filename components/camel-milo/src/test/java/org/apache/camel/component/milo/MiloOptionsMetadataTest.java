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
package org.apache.camel.component.milo;

import java.io.InputStream;

import org.apache.camel.component.milo.browse.MiloBrowseEndpoint;
import org.apache.camel.component.milo.client.MiloClientConfiguration;
import org.apache.camel.component.milo.client.MiloClientEndpoint;
import org.apache.camel.component.milo.client.MonitorFilterType;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.eclipse.milo.opcua.stack.core.types.builtin.NodeId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The metadata of the options of the milo components matches the code: defaults and consumer/producer labels.
 */
class MiloOptionsMetadataTest {

    @Test
    void browseDefaultsMatchTheCode() throws Exception {
        final JsonObject properties = endpointProperties("browse/milo-browse.json");
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            final MiloBrowseEndpoint endpoint
                    = context.getEndpoint("milo-browse:opc.tcp://localhost:4840", MiloBrowseEndpoint.class);

            final String nodeDefault = option(properties, "node").getString("defaultValue");
            assertEquals(endpoint.getNode(), nodeDefault);
            // the default can be parsed as a node ID
            assertNotNull(NodeId.parse(nodeDefault));

            // the filter has no default: without it, all nodes are kept
            assertNull(endpoint.getFilter());
            assertFalse(option(properties, "filter").containsKey("defaultValue"));
        }

        assertEquals(new MiloClientConfiguration().getKeyStoreType(),
                option(properties, "keyStoreType").getString("defaultValue"));
    }

    @Test
    void clientDefaultsAndLabelsMatchTheCode() throws Exception {
        final JsonObject properties = endpointProperties("client/milo-client.json");

        assertEquals(new MiloClientConfiguration().getKeyStoreType(),
                option(properties, "keyStoreType").getString("defaultValue"));

        for (String consumerOption : new String[] {
                "samplingInterval", "queueSize", "omitNullValues", "monitorFilterType", "dataChangeFilterDeadbandType",
                "dataChangeFilterDeadbandValue", "dataChangeFilterTrigger" }) {
            assertEquals("consumer", option(properties, consumerOption).getString("label"), consumerOption);
        }
        for (String producerOption : new String[] { "method", "defaultAwaitWrites" }) {
            assertEquals("producer", option(properties, producerOption).getString("label"), producerOption);
        }
    }

    @Test
    void serverDefaultsMatchTheCode() throws Exception {
        final JsonObject properties = componentProperties("server/milo-server.json");

        assertEquals("localhost", option(properties, "bindAddresses").getString("defaultValue"));
        assertEquals("Apache Camel Milo Server", option(properties, "applicationName").getString("defaultValue"));
        assertEquals("urn:org:apache:camel:milo:server", option(properties, "applicationUri").getString("defaultValue"));
        assertEquals("urn:org:apache:camel:milo", option(properties, "productUri").getString("defaultValue"));
        assertEquals("Basic256Sha256", option(properties, "usernameSecurityPolicyUri").getString("defaultValue"));
    }

    @Test
    void endpointMonitorFilterTypeIsTheOneOfTheMonitorFilterConfiguration() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            final MiloClientEndpoint endpoint = context.getEndpoint(
                    "milo-client:opc.tcp://localhost:4840?node=RAW(ns=1;s=item)&monitorFilterType=dataChangeFilter",
                    MiloClientEndpoint.class);
            assertEquals(MonitorFilterType.dataChangeFilter, endpoint.getMonitorFilterType());

            endpoint.setMonitorFilterType(null);
            // the consumer uses the monitor filter configuration
            assertNull(endpoint.getMonitorFilterConfiguration().getMonitorFilterType());
            endpoint.setMonitorFilterType(MonitorFilterType.dataChangeFilter);
            assertEquals(MonitorFilterType.dataChangeFilter, endpoint.getMonitorFilterConfiguration().getMonitorFilterType());
        }
    }

    private static JsonObject endpointProperties(String name) throws Exception {
        return (JsonObject) metadata(name).get("properties");
    }

    private static JsonObject componentProperties(String name) throws Exception {
        return (JsonObject) metadata(name).get("componentProperties");
    }

    private static JsonObject option(JsonObject properties, String name) {
        final JsonObject option = (JsonObject) properties.get(name);
        assertNotNull(option, name);
        return option;
    }

    private static JsonObject metadata(String name) throws Exception {
        try (InputStream is = MiloOptionsMetadataTest.class
                .getResourceAsStream("/META-INF/org/apache/camel/component/milo/" + name)) {
            assertNotNull(is, name);
            return (JsonObject) Jsoner.deserialize(IOHelper.loadText(is));
        }
    }
}
