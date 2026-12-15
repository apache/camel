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
package org.apache.camel.component.alibaba.eventbridge;

import java.util.Map;

import com.aliyun.eventbridge.EventBridgeClient;
import com.aliyun.tea.TeaException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID header of an earlier call does not stay on the exchange after a failed call.
 */
class PutEventsRequestIdTest extends CamelTestSupport {

    @BindToRegistry("eventBridgeClient")
    EventBridgeClient eventBridgeClient = mock(EventBridgeClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:put")
                        .to("alibaba-eventbridge:putEvents?eventBusName=test-bus&eventSource=camel.test"
                            + "&eventType=TestEvent&eventBridgeClient=#eventBridgeClient");
            }
        };
    }

    @Test
    void aFailedPutEventsRemovesTheRequestIdOfAnEarlierCall() {
        TeaException error = new TeaException(Map.of("code", "EventBusNotExist", "message", "The event bus does not exist"));
        when(eventBridgeClient.putEvents(anyList())).thenThrow(error);

        Exchange exchange = template.send("direct:put", e -> {
            e.getMessage().setBody("{\"orderId\":\"123\"}");
            e.getMessage().setHeader(AlibabaEventBridgeHeaders.REQUEST_ID, "req-earlier");
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getMessage().getHeader(AlibabaEventBridgeHeaders.REQUEST_ID)).isNull();
    }
}
