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
package org.apache.camel.component.aws2.cw;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.cloudwatch.model.DescribeAlarmsForMetricResponse;
import software.amazon.awssdk.services.cloudwatch.model.DescribeAlarmsResponse;
import software.amazon.awssdk.services.cloudwatch.model.DimensionFilter;
import software.amazon.awssdk.services.cloudwatch.model.ListMetricsResponse;
import software.amazon.awssdk.services.cloudwatch.model.StandardUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class CwComponentTest extends CamelTestSupport {

    @BindToRegistry("now")
    public static final Instant NOW = Instant.now();

    public static final Instant LATER = Instant.ofEpochMilli(NOW.getNano() + 1);

    @BindToRegistry("amazonCwClient")
    private CloudWatchClientMock cloudWatchClient = new CloudWatchClientMock();

    @EndpointInject("mock:result")
    private MockEndpoint mock;

    @Test
    public void sendMetricFromHeaderValues() throws Exception {
        mock.expectedMessageCount(1);
        template.send("direct:start", new Processor() {
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(Cw2Constants.METRIC_NAMESPACE, "camel.apache.org/overridden");
                exchange.getIn().setHeader(Cw2Constants.METRIC_NAME, "OverriddenMetric");
                exchange.getIn().setHeader(Cw2Constants.METRIC_VALUE, Double.valueOf(3));
                exchange.getIn().setHeader(Cw2Constants.METRIC_UNIT, StandardUnit.BYTES.toString());
                exchange.getIn().setHeader(Cw2Constants.METRIC_TIMESTAMP, LATER);
            }
        });

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void listMetrics() throws Exception {
        Exchange exchange = template.send("direct:listMetrics", ExchangePattern.InOut, new Processor() {
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(Cw2Constants.METRIC_NAMESPACE, "TestNamespace");
            }
        });

        ListMetricsResponse response = exchange.getMessage().getBody(ListMetricsResponse.class);
        assertNotNull(response);
        assertEquals(2, response.metrics().size());
        assertEquals("TestMetric", response.metrics().get(0).metricName());
        assertFalse(exchange.getMessage().getHeader(Cw2Constants.IS_TRUNCATED, Boolean.class));
    }

    @Test
    public void listMetricsKeepsANullDimensionValueToMatchAnyValue() {
        Map<String, String> dimensions = new HashMap<>();
        dimensions.put("InstanceId", null);
        Exchange exchange = template.send("direct:listMetrics", ExchangePattern.InOut, e -> {
            e.getIn().setHeader(Cw2Constants.METRIC_NAMESPACE, "TestNamespace");
            e.getIn().setHeader(Cw2Constants.METRIC_DIMENSIONS, dimensions);
        });

        assertNull(exchange.getException(), "a null value is a filter on the name only, not an error");
        DimensionFilter filter = cloudWatchClient.getLastListMetricsRequest().dimensions().get(0);
        assertEquals("InstanceId", filter.name());
        assertNull(filter.value(), "no value is sent, so the filter matches any value of the dimension");
    }

    @Test
    public void describeAlarms() throws Exception {
        Exchange exchange = template.send("direct:describeAlarms", ExchangePattern.InOut, new Processor() {
            public void process(Exchange exchange) {
                // No headers needed for basic describe alarms
            }
        });

        DescribeAlarmsResponse response = exchange.getMessage().getBody(DescribeAlarmsResponse.class);
        assertNotNull(response);
        assertEquals(1, response.metricAlarms().size());
        assertEquals("TestAlarm", response.metricAlarms().get(0).alarmName());
        assertFalse(exchange.getMessage().getHeader(Cw2Constants.IS_TRUNCATED, Boolean.class));
    }

    @Test
    public void describeAlarmsForMetric() throws Exception {
        Exchange exchange = template.send("direct:describeAlarmsForMetric", ExchangePattern.InOut, new Processor() {
            public void process(Exchange exchange) {
                exchange.getIn().setHeader(Cw2Constants.METRIC_NAMESPACE, "TestNamespace");
                exchange.getIn().setHeader(Cw2Constants.METRIC_NAME, "TestMetric");
            }
        });

        DescribeAlarmsForMetricResponse response = exchange.getMessage().getBody(DescribeAlarmsForMetricResponse.class);
        assertNotNull(response);
        assertEquals(1, response.metricAlarms().size());
        assertEquals("TestAlarmForMetric", response.metricAlarms().get(0).alarmName());
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").to(
                        "aws2-cw://camel.apache.org/test?amazonCwClient=#amazonCwClient&name=testMetric&unit=BYTES&timestamp=#now")
                        .to("mock:result");

                from("direct:listMetrics").to(
                        "aws2-cw://camel.apache.org/test?amazonCwClient=#amazonCwClient&operation=listMetrics");

                from("direct:describeAlarms").to(
                        "aws2-cw://camel.apache.org/test?amazonCwClient=#amazonCwClient&operation=describeAlarms");

                from("direct:describeAlarmsForMetric").to(
                        "aws2-cw://camel.apache.org/test?amazonCwClient=#amazonCwClient&operation=describeAlarmsForMetric");
            }
        };
    }
}
