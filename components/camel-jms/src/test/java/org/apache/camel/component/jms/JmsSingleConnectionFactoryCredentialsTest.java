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
package org.apache.camel.component.jms;

import jakarta.jms.Connection;
import jakarta.jms.ConnectionFactory;

import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jms.connection.CachingConnectionFactory;
import org.springframework.jms.connection.SingleConnectionFactory;
import org.springframework.jms.connection.UserCredentialsConnectionFactoryAdapter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A Spring SingleConnectionFactory, and so a CachingConnectionFactory, refuses to open a connection for given
 * credentials. Creating the endpoint fails and says what to do, instead of every connection failing later.
 */
public class JmsSingleConnectionFactoryCredentialsTest {

    private final ConnectionFactory target = new ActiveMQConnectionFactory("vm://0");
    private DefaultCamelContext context;
    private JmsComponent jms;

    @BeforeEach
    void createContext() {
        context = new DefaultCamelContext();
        jms = new JmsComponent();
        context.addComponent("jms", jms);
        context.build();
    }

    @AfterEach
    void closeContext() throws Exception {
        context.close();
    }

    private void assertCredentialsNotSupported(String type, String uri) {
        ResolveEndpointFailedException e
                = assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint(uri));
        String message = assertInstanceOf(IllegalArgumentException.class, e.getCause()).getMessage();
        assertTrue(message.contains("cannot be used with a " + type), message);
        assertTrue(message.contains("set the credentials on its target connection factory"), message);
        assertTrue(message.contains("spring.activemq.user"), message);
        assertTrue(message.contains("UserCredentialsConnectionFactoryAdapter"), message);
        assertFalse(message.contains("rider"), message);
    }

    @Test
    public void cachingConnectionFactoryWithCredentialsOfTheComponent() {
        jms.setConnectionFactory(new CachingConnectionFactory(target));
        jms.setUsername("camel");
        jms.setPassword("rider");

        assertCredentialsNotSupported("CachingConnectionFactory", "jms:queue:in");
    }

    @Test
    public void singleConnectionFactoryWithCredentialsOfTheEndpoint() {
        jms.setConnectionFactory(new SingleConnectionFactory(target));

        assertCredentialsNotSupported("SingleConnectionFactory", "jms:queue:in?username=camel&password=rider");
    }

    @Test
    public void cachingConnectionFactoryOfTheEndpoint() {
        context.getRegistry().bind("caching", new CachingConnectionFactory(target));
        jms.setConnectionFactory(target);
        jms.setUsername("camel");
        jms.setPassword("rider");

        assertCredentialsNotSupported("CachingConnectionFactory", "jms:queue:in?connectionFactory=#caching");
    }

    @Test
    public void withoutCredentialsTheConnectionFactoryIsUsedAsItIs() {
        CachingConnectionFactory caching = new CachingConnectionFactory(target);
        jms.setConnectionFactory(caching);

        assertSame(caching,
                context.getEndpoint("jms:queue:in", JmsEndpoint.class).getConfiguration().getConnectionFactory());
    }

    @Test
    public void emptyUsernameMeansNoCredentials() throws Exception {
        // such as username={{jms.user:}} in an environment without authentication
        ConnectionFactory broker = mock(ConnectionFactory.class);
        when(broker.createConnection()).thenReturn(mock(Connection.class));
        jms.setConnectionFactory(new CachingConnectionFactory(broker));
        jms.setUsername("");
        jms.setPassword("");

        context.getEndpoint("jms:queue:in", JmsEndpoint.class).getConfiguration().getConnectionFactory().createConnection();

        verify(broker).createConnection();
    }

    @Test
    public void credentialsOnTheTargetOfTheCachingConnectionFactory() throws Exception {
        ConnectionFactory broker = mock(ConnectionFactory.class);
        when(broker.createConnection("camel", "rider")).thenReturn(mock(Connection.class));
        UserCredentialsConnectionFactoryAdapter adapter = new UserCredentialsConnectionFactoryAdapter();
        adapter.setTargetConnectionFactory(broker);
        adapter.setUsername("camel");
        adapter.setPassword("rider");
        jms.setConnectionFactory(new CachingConnectionFactory(adapter));

        context.getEndpoint("jms:queue:in", JmsEndpoint.class).getConfiguration().getConnectionFactory().createConnection();

        verify(broker).createConnection("camel", "rider");
    }
}
