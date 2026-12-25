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
package org.apache.camel.component.aws2.sqs;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.BindToRegistry;
import org.apache.camel.EndpointInject;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.sqs.model.SendMessageRequest;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A header whose value cannot be sent as a message attribute does not count for the limit of 10 message attributes.
 */
class SqsProducerHeaderLimitTest extends CamelTestSupport {

    @BindToRegistry("client")
    AmazonSQSClientMock mock = new AmazonSQSClientMock();

    @EndpointInject("direct:start")
    private ProducerTemplate template;

    @Test
    void headerThatCannotBeSentDoesNotFailTheExchange() {
        Map<String, Object> headers = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            headers.put("header" + i, "value" + i);
        }
        // a Map is not sent as a message attribute; the name sorts after the other headers
        headers.put("zzz", Map.of("key", "value"));

        template.sendBodyAndHeaders("direct:start", "Hello", headers);

        List<SendMessageRequest> sent = mock.getSendMessageRequests();
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).messageAttributes()).hasSize(10).doesNotContainKey("zzz");
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start")
                        .to("aws2-sqs://camel-1?amazonSQSClient=#client&messageHeaderExceededLimit=FAIL"
                            + "&queueUrl=https://sqs.eu-west-1.amazonaws.com/123456789012/camel-1");
            }
        };
    }
}
