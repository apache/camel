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
package org.apache.camel.opentelemetry.metrics.eventnotifier;

import java.util.List;

import io.opentelemetry.sdk.metrics.data.PointData;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.opentelemetry.metrics.AbstractOpenTelemetryTestSupport;
import org.junit.jupiter.api.Test;

import static io.opentelemetry.api.common.AttributeKey.stringKey;
import static org.apache.camel.opentelemetry.metrics.OpenTelemetryConstants.DEFAULT_CAMEL_EXCHANGE_ELAPSED_TIMER;
import static org.apache.camel.opentelemetry.metrics.OpenTelemetryConstants.ERROR_TYPE_ATTRIBUTE;
import static org.apache.camel.opentelemetry.metrics.OpenTelemetryConstants.FAILED_ATTRIBUTE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class OpenTelemetryExchangeEventNotifierErrorTypeTest extends AbstractOpenTelemetryTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        OpenTelemetryExchangeEventNotifier eventNotifier = new OpenTelemetryExchangeEventNotifier();
        eventNotifier.setMeter(otelExtension.getOpenTelemetry().getMeter("meterTest"));
        context.getManagementStrategy().addEventNotifier(eventNotifier);
        eventNotifier.init();
        return context;
    }

    @Test
    public void testErrorType() {
        template.sendBody("direct:ok", "Hello");
        assertThrows(Exception.class, () -> template.sendBody("direct:fail", "Hello"));

        List<PointData> ok = getAllPointDataForRouteId(DEFAULT_CAMEL_EXCHANGE_ELAPSED_TIMER, "ok");
        assertEquals(1, ok.size());
        assertEquals("false", ok.get(0).getAttributes().get(stringKey(FAILED_ATTRIBUTE)));
        // only set when the exchange failed
        assertNull(ok.get(0).getAttributes().get(stringKey(ERROR_TYPE_ATTRIBUTE)));

        List<PointData> fail = getAllPointDataForRouteId(DEFAULT_CAMEL_EXCHANGE_ELAPSED_TIMER, "fail");
        assertEquals(1, fail.size());
        assertEquals("true", fail.get(0).getAttributes().get(stringKey(FAILED_ATTRIBUTE)));
        assertEquals("java.lang.IllegalArgumentException",
                fail.get(0).getAttributes().get(stringKey(ERROR_TYPE_ATTRIBUTE)));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:ok").routeId("ok").to("mock:result");
                from("direct:fail").routeId("fail").throwException(new IllegalArgumentException("bad order"));
            }
        };
    }
}
