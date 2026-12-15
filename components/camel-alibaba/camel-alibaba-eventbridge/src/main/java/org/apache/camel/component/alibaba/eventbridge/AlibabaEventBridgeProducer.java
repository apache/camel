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

import java.io.IOException;
import java.util.List;

import com.aliyun.eventbridge.EventBridgeClient;
import com.aliyun.eventbridge.models.CloudEvent;
import com.aliyun.eventbridge.models.PutEventsResponse;
import com.aliyun.tea.TeaUnretryableException;
import org.apache.camel.Exchange;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeHeaders;
import org.apache.camel.component.alibaba.eventbridge.constants.AlibabaEventBridgeOperations;
import org.apache.camel.component.alibaba.eventbridge.models.ClientConfigurations;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;

public class AlibabaEventBridgeProducer extends DefaultProducer {

    public AlibabaEventBridgeProducer(AlibabaEventBridgeEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        // the request ID of an earlier call must not stay, also when this one fails
        exchange.getMessage().removeHeader(AlibabaEventBridgeHeaders.REQUEST_ID);
        AlibabaEventBridgeEndpoint endpoint = getEndpoint();
        ClientConfigurations configuration = AlibabaEventBridgeUtils.createClientConfigurations(endpoint, exchange);

        if (ObjectHelper.isEmpty(configuration.operation())) {
            throw new IllegalArgumentException("Operation name not found");
        }

        EventBridgeClient eventBridgeClient = endpoint.initClient();

        switch (configuration.operation()) {
            case AlibabaEventBridgeOperations.PUT_EVENTS -> putEvents(exchange, configuration, eventBridgeClient);
            default -> throw new UnsupportedOperationException("Unsupported operation: " + configuration.operation());
        }
    }

    private void putEvents(Exchange exchange, ClientConfigurations configuration, EventBridgeClient eventBridgeClient)
            throws IOException {
        AlibabaEventBridgeEndpoint endpoint = getEndpoint();
        List<CloudEvent> events = AlibabaEventBridgeUtils.resolveCloudEvents(
                exchange, configuration, endpoint.getEventSourceCache(), eventBridgeClient);
        if (events.isEmpty()) {
            throw new IllegalArgumentException("At least one event is required for putEvents");
        }

        PutEventsResponse response;
        try {
            response = eventBridgeClient.putEvents(events);
        } catch (TeaUnretryableException e) {
            if (e.getMessage() != null || e.getCause() != null) {
                throw e;
            }
            throw new IOException(AlibabaEventBridgeUtils.toErrorMessage(AlibabaEventBridgeOperations.PUT_EVENTS, e), e);
        }
        exchange.getMessage().setBody(AlibabaEventBridgeUtils.toPutEventsMap(response));
        if (ObjectHelper.isNotEmpty(response.getRequestId())) {
            exchange.getMessage().setHeader(AlibabaEventBridgeHeaders.REQUEST_ID, response.getRequestId());
        }
    }

    @Override
    public AlibabaEventBridgeEndpoint getEndpoint() {
        return (AlibabaEventBridgeEndpoint) super.getEndpoint();
    }
}
