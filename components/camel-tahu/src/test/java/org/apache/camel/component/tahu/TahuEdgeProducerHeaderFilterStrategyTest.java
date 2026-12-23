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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.HeaderFilterStrategy;
import org.eclipse.tahu.message.SparkplugBPayloadDecoder;
import org.eclipse.tahu.message.model.Metric;
import org.eclipse.tahu.message.model.Metric.MetricBuilder;
import org.eclipse.tahu.message.model.MetricDataType;
import org.eclipse.tahu.message.model.SparkplugBPayload;
import org.eclipse.tahu.message.model.SparkplugBPayloadMap;
import org.eclipse.tahu.model.MetricDataTypeMap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The headerFilterStrategy option of an Edge Node endpoint decides which headers become metrics.
 */
class TahuEdgeProducerHeaderFilterStrategyTest {

    private static final String NDATA = "spBv1.0/FilterGroup/NDATA/FilterNode";

    private FakeMqttBroker broker;
    private CamelContext context;

    @AfterEach
    void stopEdgeNode() throws Exception {
        if (context != null) {
            context.close();
        }
        if (broker != null) {
            broker.close();
        }
    }

    @Test
    void customStrategyFiltersMetricHeaders() throws Exception {
        // filters only the secret metric header
        HeaderFilterStrategy strategy = new HeaderFilterStrategy() {
            @Override
            public boolean applyFilterToCamelHeaders(String headerName, Object headerValue, Exchange exchange) {
                return (TahuConstants.METRIC_HEADER_PREFIX + "secret").equals(headerName);
            }

            @Override
            public boolean applyFilterToExternalHeaders(String headerName, Object headerValue, Exchange exchange) {
                return false;
            }
        };
        context = new DefaultCamelContext();
        context.getRegistry().bind("myFilter", strategy);

        SparkplugBPayload payload = publish("&headerFilterStrategy=#myFilter");

        // without the fix the strategy of the endpoint was never applied, and the secret header became a metric
        assertEquals(7, metricValue(payload, "level"));
        assertNull(metric(payload, "secret"), () -> "metrics: " + payload.getMetrics());
    }

    @Test
    void withoutStrategyEveryMetricHeaderIsPublished() throws Exception {
        context = new DefaultCamelContext();

        SparkplugBPayload payload = publish("");

        assertEquals(7, metricValue(payload, "level"));
        assertEquals(42, metricValue(payload, "secret"));
    }

    private SparkplugBPayload publish(String options) throws Exception {
        broker = new FakeMqttBroker();
        TahuEdgeEndpoint endpoint = context.getEndpoint(
                "tahu-edge:FilterGroup/FilterNode?servers=Mqtt:tcp://localhost:" + broker.getPort() + options,
                TahuEdgeEndpoint.class);
        endpoint.setMetricDataTypePayloadMap(new SparkplugBPayloadMap.SparkplugBPayloadMapBuilder()
                .addMetric(new MetricBuilder("level", MetricDataType.Int32, 0).createMetric())
                .addMetric(new MetricBuilder("secret", MetricDataType.Int32, 0).createMetric())
                .createPayload());
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:node").to(endpoint);
            }
        });
        context.start();
        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> broker.getPublishedTopics().contains("spBv1.0/FilterGroup/NBIRTH/FilterNode"));

        Map<String, Object> headers = new HashMap<>();
        headers.put(TahuConstants.METRIC_HEADER_PREFIX + "level", 7);
        headers.put(TahuConstants.METRIC_HEADER_PREFIX + "secret", 42);
        ProducerTemplate template = context.createProducerTemplate();
        template.sendBodyAndHeaders("direct:node", null, headers);

        await().atMost(20, TimeUnit.SECONDS)
                .until(() -> broker.getPublished().stream().anyMatch(p -> NDATA.equals(p.topic())));
        byte[] bytes = broker.getPublished().stream().filter(p -> NDATA.equals(p.topic())).findFirst().orElseThrow()
                .payload();
        // the data types of the metrics are only in the birth message
        MetricDataTypeMap dataTypes = new MetricDataTypeMap();
        dataTypes.addMetricDataType("level", MetricDataType.Int32);
        dataTypes.addMetricDataType("secret", MetricDataType.Int32);
        return new SparkplugBPayloadDecoder().buildFromByteArray(bytes, dataTypes);
    }

    private static Metric metric(SparkplugBPayload payload, String name) {
        List<Metric> metrics = payload.getMetrics();
        return metrics.stream().filter(m -> name.equals(m.getName())).findFirst().orElse(null);
    }

    private static int metricValue(SparkplugBPayload payload, String name) {
        Metric metric = metric(payload, name);
        if (metric == null) {
            throw new AssertionError("no " + name + " metric: " + payload.getMetrics());
        }
        return ((Number) metric.getValue()).intValue();
    }
}
