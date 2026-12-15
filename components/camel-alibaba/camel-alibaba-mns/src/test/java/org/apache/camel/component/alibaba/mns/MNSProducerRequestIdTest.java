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
package org.apache.camel.component.alibaba.mns;

import com.aliyun.mns.client.CloudQueue;
import com.aliyun.mns.client.MNSClient;
import com.aliyun.mns.common.ServiceException;
import com.aliyun.mns.model.Message;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.mns.constants.MNSProperties;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID exchange property of an earlier call does not stay on the exchange after a failed call.
 */
class MNSProducerRequestIdTest extends CamelTestSupport {

    private final MNSClient mnsClient = mock(MNSClient.class);
    private final CloudQueue cloudQueue = mock(CloudQueue.class);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        when(mnsClient.getQueueRef("test-queue")).thenReturn(cloudQueue);
        context.getRegistry().bind("mnsClient", mnsClient);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:send")
                        .to("alibaba-mns:test-queue?operation=sendMessage&mnsClient=#mnsClient");
            }
        };
    }

    @Test
    void aFailedSendMessageRemovesTheRequestIdOfAnEarlierCall() {
        ServiceException error = new ServiceException("The queue does not exist", "request-2");
        when(cloudQueue.putMessage(any(Message.class))).thenThrow(error);

        Exchange exchange = template.send("direct:send", e -> {
            e.getMessage().setBody("hello mns");
            e.setProperty(MNSProperties.REQUEST_ID, "request-1");
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getProperty(MNSProperties.REQUEST_ID)).isNull();
    }
}
