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
package org.apache.camel.component.tahu;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.eclipse.tahu.message.model.Metric.MetricBuilder;
import org.eclipse.tahu.message.model.MetricDataType;
import org.eclipse.tahu.message.model.SparkplugBPayloadMap;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The device IDs of an Edge Node endpoint: the deviceIds option is optional, as an Edge Node without Devices is.
 */
class TahuEdgeProducerDeviceIdsTest {

    @Test
    void deviceIdListIsEmptyWithoutDeviceIds() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            TahuEdgeEndpoint endpoint = context.getEndpoint("tahu-edge:NoDevices/Node", TahuEdgeEndpoint.class);
            assertEquals(List.of(), endpoint.getDeviceIdList());

            endpoint.setDeviceIds("");
            assertEquals(List.of(), endpoint.getDeviceIdList());

            endpoint.setDeviceIds(" ");
            assertEquals(List.of(), endpoint.getDeviceIdList());

            endpoint.setDeviceIds("D1,,D2");
            assertEquals(List.of("D1", "D2"), endpoint.getDeviceIdList());
        }
    }

    @Test
    void edgeNodeWithoutDeviceIdsPublishesItsBirthMessage() throws Exception {
        try (FakeMqttBroker broker = new FakeMqttBroker(); CamelContext context = new DefaultCamelContext()) {
            TahuEdgeEndpoint endpoint = context.getEndpoint(
                    "tahu-edge:NoDevices/Node?servers=Mqtt:tcp://localhost:" + broker.getPort(),
                    TahuEdgeEndpoint.class);
            endpoint.setMetricDataTypePayloadMap(new SparkplugBPayloadMap.SparkplugBPayloadMapBuilder()
                    .addMetric(new MetricBuilder("level", MetricDataType.Int32, 0).createMetric()).createPayload());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:node").to(endpoint);
                }
            });
            context.start();

            await().atMost(20, TimeUnit.SECONDS)
                    .until(() -> broker.getPublishedTopics().contains("spBv1.0/NoDevices/NBIRTH/Node"));
        }
    }
}
