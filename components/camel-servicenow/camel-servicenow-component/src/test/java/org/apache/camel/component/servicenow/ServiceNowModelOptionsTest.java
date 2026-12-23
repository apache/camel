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
package org.apache.camel.component.servicenow;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.component.servicenow.model.Incident;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Tests the models, requestModels and responseModels options of the endpoint URI and of the component configuration.
 */
class ServiceNowModelOptionsTest {

    private static final String URI = "servicenow:test?userName=user&password=password";

    private CamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    void tearDown() {
        context.stop();
    }

    private ServiceNowConfiguration configuration(String options) {
        return context.getEndpoint(URI + options, ServiceNowEndpoint.class).getConfiguration();
    }

    @Test
    void requestAndResponseModelPrefixesAreRead() {
        String incident = Incident.class.getName();

        ServiceNowConfiguration configuration = configuration(
                "&request-model.incident=" + incident + "&response-model.problem=" + incident);
        assertEquals(Incident.class, configuration.getRequestModel("incident"));
        assertEquals(Incident.class, configuration.getResponseModel("problem"));

        // the older form of the prefixes
        configuration = configuration(
                "&requestModel.incident=" + incident + "&responseModel.problem=" + incident + "&table=other");
        assertEquals(Incident.class, configuration.getRequestModel("incident"));
        assertEquals(Incident.class, configuration.getResponseModel("problem"));
    }

    @Test
    void everyModelOfTheUriIsKept() {
        String incident = Incident.class.getName();

        ServiceNowConfiguration configuration = configuration(
                "&model.incident=" + incident + "&model.problem=" + incident + "&model.change_request=" + incident);

        for (String table : new String[] { "incident", "problem", "change_request" }) {
            assertEquals(Incident.class, configuration.getRequestModel(table), table);
            assertEquals(Incident.class, configuration.getResponseModel(table), table);
        }
    }

    @Test
    void responseModelsSetterReplacesTheModelsAsTheRequestModelsSetter() {
        ServiceNowConfiguration configuration = new ServiceNowConfiguration();
        configuration.setRequestModels(Map.of("incident", Incident.class));
        configuration.setResponseModels(Map.of("incident", Incident.class));

        configuration.setRequestModels(Map.of("problem", Incident.class));
        configuration.setResponseModels(Map.of("problem", Incident.class));

        assertEquals(Map.of("problem", Incident.class), configuration.getRequestModels());
        assertEquals(Map.of("problem", Incident.class), configuration.getResponseModels());
    }

    @Test
    void endpointsDoNotChangeTheModelsOfTheComponent() {
        ServiceNowComponent component = context.getComponent("servicenow", ServiceNowComponent.class);
        component.getConfiguration().setModels(Map.of("incident", Incident.class));

        ServiceNowConfiguration first = configuration("&model.problem=" + Incident.class.getName());
        ServiceNowConfiguration second = configuration("&table=other");

        assertEquals(Incident.class, first.getRequestModel("problem"));
        assertEquals(Incident.class, first.getResponseModel("problem"));
        assertEquals(Incident.class, second.getRequestModel("incident"));
        assertNull(second.getRequestModel("problem"));
        assertNull(second.getResponseModel("problem"));
        assertEquals(Map.of("incident", Incident.class), component.getConfiguration().getRequestModels());
        assertEquals(Map.of("incident", Incident.class), component.getConfiguration().getResponseModels());
    }
}
