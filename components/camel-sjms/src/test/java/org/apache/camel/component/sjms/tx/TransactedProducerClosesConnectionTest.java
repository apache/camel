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
package org.apache.camel.component.sjms.tx;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;
import jakarta.jms.JMSContext;
import jakarta.jms.JMSException;

import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.apache.camel.CamelContext;
import org.apache.camel.CamelExecutionException;
import org.apache.camel.RollbackExchangeException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.sjms.SjmsComponent;
import org.apache.camel.test.infra.artemis.services.ArtemisService;
import org.apache.camel.test.infra.artemis.services.ArtemisServiceFactory;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A transacted (or CLIENT_ACKNOWLEDGE) producer creates a connection for each message, and closes it with the session
 * when the exchange is done, after the commit or the rollback.
 */
class TransactedProducerClosesConnectionTest extends CamelTestSupport {

    @RegisterExtension
    static ArtemisService service = ArtemisServiceFactory.createSingletonVMService();

    private static final String QUEUE = "test.queue.TransactedProducerClosesConnectionTest";

    private final CountingConnectionFactory countingFactory = new CountingConnectionFactory();

    @Test
    void transactedProducerClosesTheConnectionAfterCommitAndRollback() throws Exception {
        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedBodiesReceived("Hello 1", "Hello 3");

        template.sendBody("direct:transacted", "Hello 1");
        assertThrows(CamelExecutionException.class,
                () -> template.sendBodyAndHeader("direct:transacted", "Hello 2", "fail", true));
        template.sendBody("direct:transacted", "Hello 3");

        // the rolled back message is not sent
        MockEndpoint.assertIsSatisfied(context);

        assertEquals(3, countingFactory.created.get());
        await().atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> assertEquals(countingFactory.created.get(), countingFactory.closed.get()));
    }

    @Test
    void clientAcknowledgeProducerClosesTheConnection() throws Exception {
        MockEndpoint result = getMockEndpoint("mock:result");
        result.expectedBodiesReceived("Hello 1", "Hello 2");

        template.sendBody("direct:clientAck", "Hello 1");
        template.sendBody("direct:clientAck", "Hello 2");

        MockEndpoint.assertIsSatisfied(context);

        assertEquals(2, countingFactory.created.get());
        await().atMost(10, TimeUnit.SECONDS)
                .untilAsserted(() -> assertEquals(countingFactory.created.get(), countingFactory.closed.get()));
    }

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext camelContext = super.createCamelContext();

        countingFactory.delegate = new ActiveMQConnectionFactory(service.serviceAddress());
        SjmsComponent counting = new SjmsComponent();
        counting.setConnectionFactory(countingFactory);
        camelContext.addComponent("sjmscounting", counting);

        SjmsComponent component = new SjmsComponent();
        component.setConnectionFactory(new ActiveMQConnectionFactory(service.serviceAddress()));
        camelContext.addComponent("sjms", component);
        return camelContext;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:transacted")
                        .to("sjmscounting:queue:" + QUEUE + "?transacted=true")
                        .filter(header("fail"))
                        .process(e -> {
                            throw new RollbackExchangeException(e);
                        });

                from("direct:clientAck")
                        .to("sjmscounting:queue:" + QUEUE + "?acknowledgementMode=CLIENT_ACKNOWLEDGE");

                from("sjms:queue:" + QUEUE).to("mock:result");
            }
        };
    }

    /**
     * Counts the connections that are created and closed.
     */
    private static final class CountingConnectionFactory implements ConnectionFactory {

        private final AtomicInteger created = new AtomicInteger();
        private final AtomicInteger closed = new AtomicInteger();
        private volatile ConnectionFactory delegate;

        @Override
        public Connection createConnection() throws JMSException {
            return count(delegate.createConnection());
        }

        @Override
        public Connection createConnection(String userName, String password) throws JMSException {
            return count(delegate.createConnection(userName, password));
        }

        private Connection count(Connection connection) {
            created.incrementAndGet();
            AtomicInteger closes = new AtomicInteger();
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] { Connection.class },
                    (proxy, method, args) -> {
                        if ("close".equals(method.getName()) && closes.getAndIncrement() == 0) {
                            closed.incrementAndGet();
                        }
                        try {
                            return method.invoke(connection, args);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
        }

        @Override
        public JMSContext createContext() {
            return delegate.createContext();
        }

        @Override
        public JMSContext createContext(String userName, String password) {
            return delegate.createContext(userName, password);
        }

        @Override
        public JMSContext createContext(String userName, String password, int sessionMode) {
            return delegate.createContext(userName, password, sessionMode);
        }

        @Override
        public JMSContext createContext(int sessionMode) {
            return delegate.createContext(sessionMode);
        }
    }
}
