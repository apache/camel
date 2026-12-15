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
package org.apache.camel;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The functionGraphClient option is an endpoint option of the catalog, and the generated configurer sets it, so that it
 * is not bound by reflection.
 */
class FunctionGraphClientOptionTest {

    @Test
    void functionGraphClientIsAnAdvancedEndpointOption() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            JsonObject schema = (JsonObject) Jsoner.deserialize(
                    ((CatalogCamelContext) context).getComponentParameterJsonSchema("hwcloud-functiongraph"));
            JsonObject properties = schema.getMap("properties");
            JsonObject option = properties.getMap("functionGraphClient");
            assertNotNull(option, "functionGraphClient is not an endpoint option");
            assertEquals("advanced", option.getString("label"));
            assertEquals("com.huaweicloud.sdk.functiongraph.v2.FunctionGraphClient", option.getString("javaType"));
        }
    }

    @Test
    void generatedConfigurerSetsTheClient() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            FunctionGraphEndpoint endpoint = context.getEndpoint(
                    "hwcloud-functiongraph:invokeFunction?region=cn-north-4&projectId=project", FunctionGraphEndpoint.class);
            FunctionGraphMockClient client = new FunctionGraphMockClient(null);
            PropertyConfigurer configurer = endpoint.getComponent().getEndpointPropertyConfigurer();

            assertTrue(configurer.configure(context, endpoint, "functionGraphClient", client, true));
            assertSame(client, endpoint.getFunctionGraphClient());
        }
    }
}
