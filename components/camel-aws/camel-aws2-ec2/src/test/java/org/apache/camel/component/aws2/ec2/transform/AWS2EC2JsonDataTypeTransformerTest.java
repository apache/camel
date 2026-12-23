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
package org.apache.camel.component.aws2.ec2.transform;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataType;
import org.apache.camel.spi.Transformer;
import org.apache.camel.spi.TransformerKey;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.ec2.model.DescribeInstancesResponse;
import software.amazon.awssdk.services.ec2.model.Instance;
import software.amazon.awssdk.services.ec2.model.InstanceState;
import software.amazon.awssdk.services.ec2.model.InstanceStateChange;
import software.amazon.awssdk.services.ec2.model.Reservation;
import software.amazon.awssdk.services.ec2.model.RunInstancesResponse;
import software.amazon.awssdk.services.ec2.model.TerminateInstancesResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class AWS2EC2JsonDataTypeTransformerTest {

    private static final String TRANSFORMER_NAME = "aws2-ec2:application-json";

    private final DefaultCamelContext camelContext = new DefaultCamelContext();

    private final AWS2EC2JsonDataTypeTransformer transformer = new AWS2EC2JsonDataTypeTransformer();

    private Exchange transform(Object body) {
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setBody(body);
        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));
        return exchange;
    }

    @Test
    void shouldTransformDescribeInstancesResponse() throws Exception {
        DescribeInstancesResponse response = DescribeInstancesResponse.builder()
                .reservations(Reservation.builder()
                        .reservationId("r-1")
                        .ownerId("123456789012")
                        .instances(Instance.builder()
                                .instanceId("i-1")
                                .instanceType("t3.micro")
                                .launchTime(Instant.ofEpochSecond(1767323045L, 123_000_000))
                                .state(InstanceState.builder().code(16).name("running").build())
                                .build())
                        .build())
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        JsonArray reservations = json.getJsonArray("Reservations");
        assertEquals(1, reservations.size());
        JsonObject reservation = reservations.getJsonObject(0);
        assertEquals("r-1", reservation.getString("ReservationId"));
        assertEquals("123456789012", reservation.getString("OwnerId"));
        // the SDK leaves Groups unset: an auto-construct list is omitted
        assertFalse(reservation.containsKey("Groups"));
        JsonObject instance = reservation.getJsonArray("Instances").getJsonObject(0);
        assertEquals("i-1", instance.getString("InstanceId"));
        assertEquals("t3.micro", instance.getString("InstanceType"));
        assertEquals(1767323045123L, instance.getLong("LaunchTime"));
        assertEquals("running", instance.getJsonObject("State").getString("Name"));
        assertEquals(16, instance.getJsonObject("State").getInteger("Code"));
        assertFalse(instance.containsKey("Tags"));
        assertFalse(instance.containsKey("SecurityGroups"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformRunInstancesResponse() throws Exception {
        RunInstancesResponse response = RunInstancesResponse.builder()
                .reservationId("r-2")
                .ownerId("123456789012")
                .instances(Instance.builder().instanceId("i-2").instanceType("t3.micro").build())
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals("r-2", json.getString("ReservationId"));
        assertEquals("i-2", json.getJsonArray("Instances").getJsonObject(0).getString("InstanceId"));
        assertFalse(json.containsKey("Groups"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformTerminateInstancesResponse() throws Exception {
        TerminateInstancesResponse response = TerminateInstancesResponse.builder()
                .terminatingInstances(InstanceStateChange.builder()
                        .instanceId("i-1")
                        .currentState(InstanceState.builder().code(32).name("shutting-down").build())
                        .previousState(InstanceState.builder().code(16).name("running").build())
                        .build())
                .build();

        Exchange exchange = transform(response);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonObject json = (JsonObject) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        JsonArray terminating = json.getJsonArray("TerminatingInstances");
        assertEquals(1, terminating.size());
        JsonObject change = terminating.getJsonObject(0);
        assertEquals("i-1", change.getString("InstanceId"));
        assertEquals("shutting-down", change.getJsonObject("CurrentState").getString("Name"));
        assertEquals("running", change.getJsonObject("PreviousState").getString("Name"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldTransformListOfInstances() throws Exception {
        List<Instance> instances = List.of(
                Instance.builder().instanceId("i-1").build(),
                Instance.builder().instanceId("i-2").build());

        Exchange exchange = transform(instances);

        assertInstanceOf(String.class, exchange.getMessage().getBody());
        JsonArray json = (JsonArray) Jsoner.deserialize(exchange.getMessage().getBody(String.class));
        assertEquals(2, json.size());
        assertEquals("i-1", json.getJsonObject(0).getString("InstanceId"));
        assertEquals("i-2", json.getJsonObject(1).getString("InstanceId"));
        assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughString() {
        String json = "{\"key\":\"value\"}";

        Exchange exchange = transform(json);

        assertSame(json, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughBytes() {
        byte[] bytes = "{\"key\":\"value\"}".getBytes(StandardCharsets.UTF_8);

        Exchange exchange = transform(bytes);

        assertSame(bytes, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughInputStream() {
        ByteArrayInputStream stream = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8));

        Exchange exchange = transform(stream);

        assertSame(stream, exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldKeepContentTypeOnPassThrough() {
        ByteArrayInputStream stream = new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8));
        Exchange exchange = new DefaultExchange(camelContext);
        exchange.getMessage().setHeader(Exchange.CONTENT_TYPE, "text/plain");
        exchange.getMessage().setBody(stream);

        transformer.transform(exchange.getMessage(), DataType.ANY, new DataType(TRANSFORMER_NAME));

        assertSame(stream, exchange.getMessage().getBody());
        assertEquals("text/plain", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughNullBody() {
        Exchange exchange = transform(null);

        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }

    @Test
    void shouldPassThroughOtherBody() {
        for (Object body : List.of(Boolean.TRUE, Map.of("key", "value"), 42)) {
            Exchange exchange = transform(body);

            assertSame(body, exchange.getMessage().getBody());
            assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
        }
    }

    @Test
    void shouldLookupDataTypeTransformer() {
        Transformer resolved = camelContext.getTransformerRegistry().resolveTransformer(new TransformerKey(TRANSFORMER_NAME));

        assertNotNull(resolved);
        assertEquals(AWS2EC2JsonDataTypeTransformer.class, resolved.getClass());
    }

    @Test
    void theBodyTypesSayTheBody() {
        BodyTypes bodyTypes = AWS2EC2JsonDataTypeTransformer.class.getAnnotation(BodyTypes.class);
        assertEquals(List.of(Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.LIST, Carrier.POJO),
                List.of(bodyTypes.transformerIn().value()));
        assertEquals(Carrier.TEXT, bodyTypes.transformerOut().value()[0]);
        assertEquals(String.class.getCanonicalName(), bodyTypes.transformerOut().javaType());
        assertEquals("json", bodyTypes.transformerOut().format());

        DescribeInstancesResponse response = DescribeInstancesResponse.builder().build();
        List<Instance> instances = List.of(Instance.builder().instanceId("i-1").build());
        String json = "{\"key\":\"value\"}";
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayInputStream stream = new ByteArrayInputStream(bytes);
        Map<String, String> map = Map.of("key", "value");

        for (Object body : List.of(response, instances, json, bytes, stream, map)) {
            Exchange exchange = transform(body);
            if (body == json || body == bytes || body == stream || body == map) {
                assertSame(body, exchange.getMessage().getBody(), body.getClass().getName());
                assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
            } else {
                assertInstanceOf(String.class, exchange.getMessage().getBody(), body.getClass().getName());
                assertEquals("application/json", exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
            }
        }

        Exchange exchange = transform(null);
        assertNull(exchange.getMessage().getBody());
        assertNull(exchange.getMessage().getHeader(Exchange.CONTENT_TYPE));
    }
}
