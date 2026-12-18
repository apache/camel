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

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Message;
import org.apache.camel.component.servicenow.model.Incident;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests how the request and response model type is resolved from the {@code CamelServiceNowModel},
 * {@code CamelServiceNowRequestModel} and {@code CamelServiceNowResponseModel} headers, without calling a ServiceNow
 * instance. A header that holds a {@link Class} is used as-is; a header that holds a class name is matched against the
 * models the route declared; a name that matches no declared model falls back to the per-table model or to a Map.
 */
public class ServiceNowModelHeaderResolutionTest {

    private CamelContext context;

    @BeforeEach
    public void setUp() {
        context = new DefaultCamelContext();
        context.start();
    }

    @AfterEach
    public void tearDown() {
        context.stop();
    }

    private AbstractServiceNowProcessor processor(Map<String, Class<?>> models) {
        ServiceNowEndpoint endpoint
                = context.getEndpoint("servicenow:myinstance?userName=user&password=pwd", ServiceNowEndpoint.class);
        if (models != null) {
            endpoint.getConfiguration().setModels(models);
        }
        return new AbstractServiceNowProcessor(endpoint) {
        };
    }

    private Message message() {
        return new DefaultExchange(context).getIn();
    }

    private static Map<String, Class<?>> models(Class<?> type) {
        Map<String, Class<?>> models = new HashMap<>();
        models.put("incident", type);
        return models;
    }

    @Test
    public void classHeaderSelectsThatClass() {
        AbstractServiceNowProcessor processor = processor(null);

        Message request = message();
        request.setHeader(ServiceNowConstants.REQUEST_MODEL, Incident.class);
        assertEquals(Incident.class, processor.getRequestModel(request, "incident"));

        Message response = message();
        response.setHeader(ServiceNowConstants.RESPONSE_MODEL, Incident.class);
        assertEquals(Incident.class, processor.getResponseModel(response, "incident"));

        Message both = message();
        both.setHeader(ServiceNowConstants.MODEL, Incident.class);
        assertEquals(Incident.class, processor.getRequestModel(both, "incident"));
        assertEquals(Incident.class, processor.getResponseModel(both, "incident"));
    }

    @Test
    public void classNameHeaderMatchingDeclaredModelResolvesToIt() {
        AbstractServiceNowProcessor processor = processor(models(Incident.class));

        Message fullyQualified = message();
        fullyQualified.setHeader(ServiceNowConstants.REQUEST_MODEL, Incident.class.getName());
        assertEquals(Incident.class, processor.getRequestModel(fullyQualified, "incident"));

        Message simple = message();
        simple.setHeader(ServiceNowConstants.RESPONSE_MODEL, Incident.class.getSimpleName());
        assertEquals(Incident.class, processor.getResponseModel(simple, "incident"));

        Message viaModel = message();
        viaModel.setHeader(ServiceNowConstants.MODEL, Incident.class.getName());
        assertEquals(Incident.class, processor.getRequestModel(viaModel, "incident"));
        assertEquals(Incident.class, processor.getResponseModel(viaModel, "incident"));
    }

    @Test
    public void classNameHeaderNotAmongDeclaredModelsFallsBack() {
        AbstractServiceNowProcessor processor = processor(null);

        Message request = message();
        request.setHeader(ServiceNowConstants.REQUEST_MODEL, Incident.class.getName());
        assertEquals(Map.class, processor.getRequestModel(request, null));
        assertEquals(Map.class, processor.getRequestModel(request, "incident"));

        Message response = message();
        response.setHeader(ServiceNowConstants.RESPONSE_MODEL, Incident.class.getName());
        assertEquals(Map.class, processor.getResponseModel(response, null));
        assertEquals(Map.class, processor.getResponseModel(response, "incident"));
    }

    @Test
    public void declaredModelsResolveWhenNoHeader() {
        AbstractServiceNowProcessor processor = processor(models(Incident.class));

        Message request = message();
        assertEquals(Incident.class, processor.getRequestModel(request, "incident"));
        assertEquals(Incident.class, processor.getResponseModel(request, "incident"));
        assertEquals(Map.class, processor.getRequestModel(request, "change_request"));
    }
}
