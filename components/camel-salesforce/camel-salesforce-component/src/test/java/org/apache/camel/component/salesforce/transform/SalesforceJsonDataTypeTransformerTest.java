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
package org.apache.camel.component.salesforce.transform;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.camel.Exchange;
import org.apache.camel.component.salesforce.api.dto.CreateSObjectResult;
import org.apache.camel.component.salesforce.api.dto.GlobalObjects;
import org.apache.camel.component.salesforce.api.dto.Limits;
import org.apache.camel.component.salesforce.api.dto.PlatformEvent;
import org.apache.camel.component.salesforce.api.dto.SObject;
import org.apache.camel.component.salesforce.api.dto.approval.Approvals;
import org.apache.camel.component.salesforce.api.dto.bulk.JobInfo;
import org.apache.camel.component.salesforce.api.dto.bulk.OperationEnum;
import org.apache.camel.component.salesforce.api.dto.composite.SObjectCompositeResponse;
import org.apache.camel.component.salesforce.api.dto.composite.SObjectCompositeResult;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class SalesforceJsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "salesforce:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final SalesforceJsonDataTypeTransformer transformer = new SalesforceJsonDataTypeTransformer();

    private final ObjectMapper objectMapper = JsonMapper.builderWithJackson2Defaults().build();

    private static SObject sobject(String name) {
        SObject sobject = new SObject();
        sobject.setName(name);
        sobject.setLabel(name + " label");
        sobject.setCustom(false);
        return sobject;
    }

    private Exchange transform(Object body) throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    @Test
    void shouldTransformSObject() throws Exception {
        Exchange exchange = transform(sobject("Account"));

        Assertions.assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("Account", parsed.get("name").asString());
        Assertions.assertEquals("Account label", parsed.get("label").asString());
        Assertions.assertFalse(parsed.get("custom").asBoolean());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformGlobalObjects() throws Exception {
        GlobalObjects globalObjects = new GlobalObjects();
        globalObjects.setEncoding("UTF-8");
        globalObjects.setMaxBatchSize(200);
        globalObjects.setSobjects(List.of(sobject("Account")));

        Exchange exchange = transform(globalObjects);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("UTF-8", parsed.get("encoding").asString());
        Assertions.assertEquals(200, parsed.get("maxBatchSize").asInt());
        Assertions.assertEquals("Account", parsed.get("sobjects").get(0).get("name").asString());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformCreateSObjectResult() throws Exception {
        CreateSObjectResult result = new CreateSObjectResult();
        result.setId("001xx000003DGb2AAG");
        result.setSuccess(true);
        result.setErrors(List.of());

        Exchange exchange = transform(result);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("001xx000003DGb2AAG", parsed.get("id").asString());
        Assertions.assertTrue(parsed.get("success").asBoolean());
        Assertions.assertTrue(parsed.get("errors").isArray());
    }

    @Test
    void shouldTransformLimits() throws Exception {
        Limits limits = objectMapper.readValue(
                "{\"DailyApiRequests\":{\"Max\":15000,\"Remaining\":14999}}", Limits.class);

        Exchange exchange = transform(limits);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals(15000, parsed.get("dailyApiRequests").get("max").asInt());
        Assertions.assertEquals(14999, parsed.get("dailyApiRequests").get("remaining").asInt());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformApprovals() throws Exception {
        Approvals approvals = objectMapper.readValue(
                "{\"approvals\":{\"Account\":[{\"id\":\"04axx0000000001\",\"name\":\"Account_Approval\"}]}}",
                Approvals.class);

        Exchange exchange = transform(approvals);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("Account_Approval",
                parsed.get("approvals").get("Account").get(0).get("name").asString());
    }

    @Test
    void shouldTransformCompositeResponse() throws Exception {
        SObjectCompositeResponse response = new SObjectCompositeResponse(
                List.of(
                        new SObjectCompositeResult(Map.of("id", "001xx000003DGb2AAG"), Map.of(), 201, "refAccount")));

        Exchange exchange = transform(response);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        JsonNode result = parsed.get("compositeResponse").get(0);
        Assertions.assertEquals(201, result.get("httpStatusCode").asInt());
        Assertions.assertEquals("refAccount", result.get("referenceId").asString());
        Assertions.assertEquals("001xx000003DGb2AAG", result.get("body").get("id").asString());
    }

    @Test
    void shouldTransformPlatformEvent() throws Exception {
        PlatformEvent event = new PlatformEvent(ZonedDateTime.parse("2026-12-23T10:15:30Z"), "005xx0000012345");
        event.set("Order_Id__c", "12345");

        Exchange exchange = transform(event);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("005xx0000012345", parsed.get("createdById").asString());
        Assertions.assertEquals("12345", parsed.get("eventData").get("Order_Id__c").asString());
    }

    @Test
    void shouldTransformBulkJobInfo() throws Exception {
        JobInfo jobInfo = new JobInfo();
        jobInfo.setId("750xx0000000001");
        jobInfo.setOperation(OperationEnum.QUERY);
        jobInfo.setObject("Account");

        Exchange exchange = transform(jobInfo);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("750xx0000000001", parsed.get("id").asString());
        Assertions.assertEquals("Account", parsed.get("object").asString());
    }

    @Test
    void shouldTransformJsonNodePreservingFieldNames() throws Exception {
        JsonNode node = objectMapper.readTree("{\"name\":\"Account\",\"custom\":false}");

        Exchange exchange = transform(node);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isObject());
        Assertions.assertEquals("Account", parsed.get("name").asString());
        Assertions.assertFalse(parsed.get("custom").asBoolean());
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfSObjects() throws Exception {
        Exchange exchange = transform(List.of(sobject("Account"), sobject("Contact")));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals(2, parsed.size());
        Assertions.assertEquals("Account", parsed.get(0).get("name").asString());
        Assertions.assertEquals("Contact", parsed.get(1).get("name").asString());
    }

    @Test
    void shouldTransformEmptyList() throws Exception {
        Exchange exchange = transform(List.of());

        Assertions.assertEquals("[]", exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformIterable() throws Exception {
        Exchange exchange = transform(Set.of("Account"));

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertTrue(parsed.isArray());
        Assertions.assertEquals("Account", parsed.get(0).asString());
    }

    @Test
    void shouldTransformMap() throws Exception {
        Map<String, Object> map = new HashMap<>();
        map.put("name", "Account");
        map.put("custom", false);

        Exchange exchange = transform(map);

        JsonNode parsed = objectMapper.readTree(exchange.getMessage().getBody(String.class));
        Assertions.assertEquals("Account", parsed.get("name").asString());
        Assertions.assertFalse(parsed.get("custom").asBoolean());
    }

    @Test
    void shouldPassThroughString() throws Exception {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody("{\"name\":\"Account\"}");
        exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "text/plain");

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        Assertions.assertEquals("{\"name\":\"Account\"}", exchange.getMessage().getBody());
        Assertions.assertEquals("text/plain", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() throws Exception {
        byte[] bytes = "{\"name\":\"Account\"}".getBytes(StandardCharsets.UTF_8);
        Exchange exchange = transform(bytes);

        Assertions.assertSame(bytes, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughInputStream() throws Exception {
        InputStream stream = new ByteArrayInputStream("{\"name\":\"Account\"}".getBytes(StandardCharsets.UTF_8));
        Exchange exchange = transform(stream);

        Assertions.assertSame(stream, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNull() throws Exception {
        Exchange exchange = transform(null);

        Assertions.assertNull(exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughOtherTypes() throws Exception {
        Exchange exchange = transform(42);

        Assertions.assertEquals(42, exchange.getMessage().getBody());
        Assertions.assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPropagateSerializationFailure() {
        Map<String, Object> cyclic = new HashMap<>();
        cyclic.put("self", cyclic);
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(cyclic);

        Assertions.assertThrows(JacksonException.class,
                () -> transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME)));
    }

    @Test
    void shouldBeDiscoverableByName() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            Transformer found = context.getTransformerRegistry()
                    .resolveTransformer(new TransformerKey(DataType.ANY, new DataType(TRANSFORMER_NAME)));
            Assertions.assertInstanceOf(SalesforceJsonDataTypeTransformer.class, found);
        }
    }
}
