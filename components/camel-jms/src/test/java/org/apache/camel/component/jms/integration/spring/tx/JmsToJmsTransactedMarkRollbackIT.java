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
package org.apache.camel.component.jms.integration.spring.tx;

import org.apache.activemq.artemis.api.core.QueueConfiguration;
import org.apache.activemq.artemis.api.core.RoutingType;
import org.apache.activemq.artemis.api.core.SimpleString;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.infra.artemis.services.ArtemisService;
import org.apache.camel.test.infra.artemis.services.ArtemisVMService;
import org.apache.camel.test.spring.junit6.CamelSpringTestSupport;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Tags;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.context.support.ClassPathXmlApplicationContext;

import static org.junit.jupiter.api.Assertions.assertEquals;

@Tags({ @Tag("not-parallel"), @Tag("spring"), @Tag("tx") })
public final class JmsToJmsTransactedMarkRollbackIT extends CamelSpringTestSupport {

    private static final String DLQ_NAME = "DLQ." + JmsToJmsTransactedMarkRollbackIT.class.getSimpleName();
    // 1 initial delivery + 6 redeliveries
    private static final int MAX_DELIVERY_ATTEMPTS = 7;

    // The broker redelivers a rolled back message up to its maxDeliveryAttempts, which is 10 by default. Set it to
    // the number of deliveries the test expects, so that the broker stops exactly there instead of the test relying
    // on the assertion to be evaluated before further redeliveries arrive. The message is then moved to a dedicated
    // dead letter queue, so that it is not dropped with a warning by the broker.
    @Order(0)
    @RegisterExtension
    public static ArtemisService service = createArtemisService();

    static ArtemisService createArtemisService() {
        ArtemisVMService svc = new ArtemisVMService();
        svc.customConfiguration(cfg -> {
            cfg.getAddressSettings().values()
                    .forEach(s -> {
                        s.setMaxDeliveryAttempts(MAX_DELIVERY_ATTEMPTS);
                        s.setDeadLetterAddress(SimpleString.of(DLQ_NAME));
                    });
            cfg.addQueueConfiguration(
                    QueueConfiguration.of(DLQ_NAME).setRoutingType(RoutingType.ANYCAST));
        });
        return svc;
    }

    /**
     * Used by spring xml configurations
     *
     * @return
     */
    public static String getServiceAddress() {
        return service.serviceAddress();
    }

    @Override
    protected ClassPathXmlApplicationContext createApplicationContext() {
        return new ClassPathXmlApplicationContext(
                "/org/apache/camel/component/jms/integration/spring/tx/JmsToJmsTransactedMarkRollbackIT.xml");
    }

    @Test
    public void testJmsToJmsTestRollbackDueToMarkRollbackOnly() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("activemq:queue:JmsToJmsTransactedMarkRollbackIT")
                        .transacted()
                        .to("mock:start")
                        .to("activemq:queue:JmsToJmsTransactedMarkRollbackIT.reply")
                        .markRollbackOnly();

                from("activemq:queue:JmsToJmsTransactedMarkRollbackIT.reply").to("log:bar").to("mock:bar");
            }
        });
        context.start();

        MockEndpoint bar = getMockEndpoint("mock:bar");
        bar.expectedMessageCount(0);

        MockEndpoint start = getMockEndpoint("mock:start");
        start.expectedMessageCount(MAX_DELIVERY_ATTEMPTS);
        // guard against extra redeliveries arriving after the expected count is reached
        start.setAssertPeriod(2000);

        template.sendBody("activemq:queue:JmsToJmsTransactedMarkRollbackIT", "Hello World");

        MockEndpoint.assertIsSatisfied(context);

        // after the last delivery attempt the message is moved to the DLQ in the JMS broker
        Object body = consumer.receiveBody("activemq:queue:" + DLQ_NAME, 10000);
        assertEquals("Hello World", body);
    }
}
