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
package org.apache.camel.component.micrometer.eventnotifier;

import io.micrometer.core.instrument.Timer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.HttpResponseAware;
import org.junit.jupiter.api.Test;

import static org.apache.camel.component.micrometer.MicrometerConstants.DEFAULT_CAMEL_EXCHANGE_EVENT_METER_NAME;
import static org.apache.camel.component.micrometer.MicrometerConstants.ENDPOINT_NAME;
import static org.apache.camel.component.micrometer.MicrometerConstants.ERROR_TYPE_TAG;
import static org.apache.camel.component.micrometer.MicrometerConstants.EVENT_TYPE_TAG;
import static org.apache.camel.component.micrometer.MicrometerConstants.FAILED_TAG;
import static org.apache.camel.component.micrometer.MicrometerConstants.ROUTE_ID_TAG;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class MicrometerExchangeEventNotifierErrorTypeTest extends AbstractMicrometerEventNotifierTest {

    @Override
    protected AbstractMicrometerEventNotifier<?> getEventNotifier() {
        return new MicrometerExchangeEventNotifier();
    }

    @Test
    public void testErrorType() {
        template.sendBody("direct:ok", "Hello");
        assertThrows(Exception.class, () -> template.sendBody("direct:fail", "Hello"));
        assertThrows(Exception.class, () -> template.sendBody("direct:http", "Hello"));

        // no error
        assertEquals(1, timer("ok", "ExchangeCompletedEvent", "false", "none").count());
        // the exception class name
        assertEquals(1, timer("fail", "ExchangeFailedEvent", "true", "java.lang.IllegalArgumentException").count());
        // the HTTP status code
        assertEquals(1, timer("http", "ExchangeFailedEvent", "true", "503").count());

        // the call to the endpoint that failed
        Timer sent = meterRegistry.find(DEFAULT_CAMEL_EXCHANGE_EVENT_METER_NAME)
                .tag(ROUTE_ID_TAG, "fail")
                .tag(EVENT_TYPE_TAG, "ExchangeSentEvent")
                .tag(ENDPOINT_NAME, "direct://boom")
                .tag(ERROR_TYPE_TAG, "java.lang.IllegalArgumentException")
                .timer();
        assertNotNull(sent);
        assertEquals(1, sent.count());
    }

    private Timer timer(String routeId, String eventType, String failed, String errorType) {
        Timer timer = meterRegistry.find(DEFAULT_CAMEL_EXCHANGE_EVENT_METER_NAME)
                .tag(ROUTE_ID_TAG, routeId)
                .tag(EVENT_TYPE_TAG, eventType)
                .tag(FAILED_TAG, failed)
                .tag(ERROR_TYPE_TAG, errorType)
                .timer();
        assertNotNull(timer, "No timer for route " + routeId + " with error type " + errorType);
        return timer;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:ok").routeId("ok").to("mock:result");
                from("direct:fail").routeId("fail").to("direct:boom");
                from("direct:boom").routeId("boom").throwException(new IllegalArgumentException("bad order"));
                from("direct:http").routeId("http").throwException(new MyHttpException(503));
            }
        };
    }

    private static final class MyHttpException extends Exception implements HttpResponseAware {
        private int code;

        private MyHttpException(int code) {
            super("HTTP operation failed with statusCode: " + code);
            this.code = code;
        }

        @Override
        public int getHttpResponseCode() {
            return code;
        }

        @Override
        public void setHttpResponseCode(int code) {
            this.code = code;
        }

        @Override
        public String getHttpResponseStatus() {
            return null;
        }

        @Override
        public void setHttpResponseStatus(String status) {
            // noop
        }
    }
}
