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
package org.apache.camel.component.a2a;

import org.apache.camel.Expression;
import org.apache.camel.component.a2a.model.AgentCard;
import org.apache.camel.component.a2a.model.SupportedInterface;
import org.apache.camel.component.a2a.util.A2AJsonMapper;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class A2AEndpointLifecycleTest {

    @Test
    void producerOnlyEndpointDoesNotCreateConsumerTaskStore() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            A2AEndpoint endpoint = endpoint(context, "producer-agent");
            endpoint.createProducer();

            endpoint.doStart();
            try {
                assertThat(endpoint.getTaskStore()).isNull();
                assertThat(endpoint.getHttpClient()).isNotNull();
                assertThat(endpoint.getResolvedCard().getName()).isEqualTo("producer-agent");
            } finally {
                endpoint.doStop();
            }
        }
    }

    @Test
    void consumerEndpointCreatesTaskStore() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            A2AEndpoint endpoint = endpoint(context, "consumer-agent");
            endpoint.createConsumer(exchange -> {
            });

            endpoint.doStart();
            try {
                assertThat(endpoint.getTaskStore()).isNotNull();
                assertThat(endpoint.getHttpClient()).isNotNull();
                assertThat(endpoint.getResolvedCard().getName()).isEqualTo("consumer-agent");
            } finally {
                endpoint.doStop();
            }
        }
    }

    @Test
    void simpleUsesConsumerBindingWhenEndpointAlsoHasAProducer() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();
            A2AEndpoint endpoint = endpoint(context, "stock");
            endpoint.getConfiguration().setProtocolBinding("JSONRPC");
            endpoint.getConfiguration().setAgentCard(AgentCard.builder().setUrl("https://example.com/stock").build());
            endpoint.createProducer();
            endpoint.createConsumer(exchange -> {
            });
            context.addEndpoint(endpoint.getEndpointUri(), endpoint);

            assertThat(endpoint.getResolvedCard().getSupportedInterfaces())
                    .extracting(SupportedInterface::getProtocolBinding).containsExactly("HTTP+JSON");
            Expression expression = context.resolveLanguage("simple").createExpression("${a2a:card}");
            String local = expression.evaluate(endpoint.createExchange(), String.class);
            String remote = expression.evaluate(new DefaultExchange(context), String.class);
            assertThat(A2AJsonMapper.instance().readValue(local, AgentCard.class).getSupportedInterfaces())
                    .extracting(SupportedInterface::getProtocolBinding).containsExactly("JSONRPC");
            assertThat(A2AJsonMapper.instance().readValue(remote, AgentCard.class).getSupportedInterfaces())
                    .extracting(SupportedInterface::getProtocolBinding).containsExactly("HTTP+JSON");
        }
    }

    private static A2AEndpoint endpoint(DefaultCamelContext context, String agentCardSource) {
        A2AComponent component = new A2AComponent();
        component.setCamelContext(context);
        A2AEndpoint endpoint = new A2AEndpoint("a2a:" + agentCardSource, component, new A2AConfiguration());
        endpoint.setAgentCardSource(agentCardSource);
        endpoint.setCamelContext(context);
        return endpoint;
    }
}
