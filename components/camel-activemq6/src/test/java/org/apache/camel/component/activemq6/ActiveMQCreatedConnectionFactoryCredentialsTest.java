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
package org.apache.camel.component.activemq6;

import jakarta.jms.ConnectionFactory;

import org.apache.activemq.ActiveMQConnectionFactory;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.jms.JmsConfiguration;
import org.apache.camel.component.jms.JmsEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.messaginghub.pooled.jms.JmsPoolConnectionFactory;
import org.springframework.jms.connection.CachingConnectionFactory;
import org.springframework.jms.connection.SingleConnectionFactory;
import org.springframework.jms.connection.UserCredentialsConnectionFactoryAdapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The connection factory that the component creates authenticates with the credentials itself. The endpoint does not
 * wrap it with the credentials again, as a SingleConnectionFactory refuses to open a connection for given credentials.
 */
public class ActiveMQCreatedConnectionFactoryCredentialsTest {

    private DefaultCamelContext context;
    private ActiveMQComponent activemq;

    @BeforeEach
    void createContext() {
        context = new DefaultCamelContext();
        activemq = new ActiveMQComponent();
        activemq.setBrokerURL("tcp://localhost:1");
        context.addComponent("activemq", activemq);
        context.build();
    }

    @AfterEach
    void closeContext() throws Exception {
        context.close();
    }

    private ConnectionFactory connectionFactory(String uri) {
        return context.getEndpoint(uri, JmsEndpoint.class).getConfiguration().getConnectionFactory();
    }

    private static void assertCredentials(String username, String password, Object connectionFactory) {
        ActiveMQConnectionFactory acf = assertInstanceOf(ActiveMQConnectionFactory.class, connectionFactory);
        assertEquals(username, acf.getUserName());
        assertEquals(password, acf.getPassword());
    }

    private static Object singleTarget(ConnectionFactory connectionFactory) {
        return assertInstanceOf(SingleConnectionFactory.class, connectionFactory).getTargetConnectionFactory();
    }

    @Test
    public void singleConnectionWithCredentialsOfTheComponent() {
        activemq.setUseSingleConnection(true);
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        assertCredentials("camel", "rider", singleTarget(connectionFactory("activemq:queue:in")));
    }

    @Test
    public void singleConnectionWithCredentialsOfTheEndpoint() {
        activemq.setUseSingleConnection(true);
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        assertCredentials("other", "secret",
                singleTarget(connectionFactory("activemq:queue:in?username=other&password=secret")));
        // the credentials of one endpoint do not leak into the next one
        assertCredentials("camel", "rider", singleTarget(connectionFactory("activemq:queue:out")));
    }

    @Test
    public void singleConnectionWithRotatedPassword() {
        activemq.setUseSingleConnection(true);
        activemq.setUsername("camel");
        activemq.setPassword("rider");
        assertCredentials("camel", "rider", singleTarget(connectionFactory("activemq:queue:before")));

        activemq.setPassword("rotated");

        assertCredentials("camel", "rotated", singleTarget(connectionFactory("activemq:queue:after")));
    }

    @Test
    public void pooledConnection() {
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        JmsPoolConnectionFactory pool
                = assertInstanceOf(JmsPoolConnectionFactory.class, connectionFactory("activemq:queue:in"));
        assertCredentials("camel", "rider", pool.getConnectionFactory());
    }

    @Test
    public void plainConnection() {
        activemq.setUsePooledConnection(false);
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        assertCredentials("camel", "rider", connectionFactory("activemq:queue:in"));
    }

    @Test
    public void singleConnectionOfTheEndpoint() {
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        assertCredentials("camel", "rider",
                singleTarget(connectionFactory("activemq:queue:in?useSingleConnection=true")));
        assertCredentials("other", "secret", singleTarget(
                connectionFactory("activemq:queue:other?useSingleConnection=true&username=other&password=secret")));
        // the option of one endpoint does not leak into the next one
        assertInstanceOf(JmsPoolConnectionFactory.class, connectionFactory("activemq:queue:out"));
    }

    @Test
    public void plainConnectionOfTheEndpoint() {
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        assertCredentials("camel", "rider", connectionFactory("activemq:queue:in?usePooledConnection=false"));
        assertCredentials("other", "secret",
                connectionFactory("activemq:queue:other?usePooledConnection=false&username=other&password=secret"));
        // the option of one endpoint does not leak into the next one
        assertInstanceOf(JmsPoolConnectionFactory.class, connectionFactory("activemq:queue:out"));
    }

    @Test
    public void endpointTurnsOffTheSingleConnectionOfTheComponent() {
        activemq.setUseSingleConnection(true);
        activemq.setUsername("camel");
        activemq.setPassword("rider");

        JmsPoolConnectionFactory pool = assertInstanceOf(JmsPoolConnectionFactory.class,
                connectionFactory("activemq:queue:in?useSingleConnection=false"));
        assertCredentials("camel", "rider", pool.getConnectionFactory());
    }

    @Test
    public void connectionOptionsOfTheEndpointWithoutCredentials() {
        assertCredentials(null, null, singleTarget(
                context.getEndpoint("activemq:queue:single?useSingleConnection=true", JmsEndpoint.class).getConfiguration()
                        .getOrCreateConnectionFactory()));
        assertCredentials(null, null,
                context.getEndpoint("activemq:queue:plain?usePooledConnection=false", JmsEndpoint.class).getConfiguration()
                        .getOrCreateConnectionFactory());
    }

    @Test
    public void connectionOptionsOfTheEndpointDoNotReplaceTheSharedConnectionFactory() {
        activemq.setUsername("camel");
        activemq.setPassword("rider");
        ConnectionFactory shared = activemq.getOrCreateConnectionFactory();

        assertSame(shared, connectionFactory("activemq:queue:single?useSingleConnection=true"));
        assertSame(shared, connectionFactory("activemq:queue:plain?usePooledConnection=false"));
    }

    @Test
    public void connectionOptionsOfTheEndpointAreUnknownWithoutAnActiveMQConfiguration() {
        activemq.setConfiguration(new JmsConfiguration());

        for (String option : new String[] { "useSingleConnection", "usePooledConnection" }) {
            ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                    () -> context.getEndpoint("activemq:queue:in?" + option + "=true"));
            assertTrue(e.getMessage().contains("Unknown parameters=[{" + option + "=true}]"), e.getMessage());
        }
    }

    @Test
    public void sharedConnectionFactoryWithOtherCredentialsIsWrapped() {
        activemq.setUsername("camel");
        activemq.setPassword("rider");
        // the component creates the connection factory for all of its endpoints, with the credentials it has now
        ConnectionFactory shared = activemq.getOrCreateConnectionFactory();
        assertSame(shared, connectionFactory("activemq:queue:before"));

        assertInstanceOf(UserCredentialsConnectionFactoryAdapter.class,
                connectionFactory("activemq:queue:otherUser?username=other&password=rider"));
        activemq.setPassword("rotated");
        assertInstanceOf(UserCredentialsConnectionFactoryAdapter.class, connectionFactory("activemq:queue:after"));
    }

    private String credentialsNotSupportedMessage(String uri) {
        ResolveEndpointFailedException e
                = assertThrows(ResolveEndpointFailedException.class, () -> context.getEndpoint(uri));
        return assertInstanceOf(IllegalArgumentException.class, e.getCause()).getMessage();
    }

    @Test
    public void sharedSingleConnectionWithOtherCredentialsIsRefused() {
        activemq.setUseSingleConnection(true);
        activemq.setUsername("camel");
        activemq.setPassword("rider");
        ConnectionFactory shared = activemq.getOrCreateConnectionFactory();
        assertSame(shared, connectionFactory("activemq:queue:in"));

        // the user has no target connection factory to set the credentials on
        String message = credentialsNotSupportedMessage("activemq:queue:out?username=other&password=secret");
        assertTrue(message.contains("use the credentials of the component"), message);
    }

    @Test
    public void connectionFactoryOfTheEndpointIsNotTakenForTheCreatedOne() {
        activemq.setUsername("camel");
        activemq.setPassword("rider");
        activemq.getOrCreateConnectionFactory();
        context.getRegistry().bind("caching", new CachingConnectionFactory(new ActiveMQConnectionFactory("tcp://localhost:1")));

        String message = credentialsNotSupportedMessage("activemq:queue:in?connectionFactory=#caching");
        assertTrue(message.contains("cannot be used with a CachingConnectionFactory"), message);
    }

    @Test
    public void credentialsWinOverTheOnesInTheBrokerURL() {
        activemq.setUsePooledConnection(false);
        activemq.setBrokerURL("tcp://localhost:1?jms.userName=url&jms.password=urlSecret");

        assertCredentials("url", "urlSecret",
                context.getEndpoint("activemq:queue:url", JmsEndpoint.class).getConfiguration().getOrCreateConnectionFactory());
        assertCredentials("camel", "rider", connectionFactory("activemq:queue:in?username=camel&password=rider"));
    }

    @Test
    public void emptyUsernameMeansNoCredentials() {
        // such as username={{jms.user:}} in an environment without authentication
        activemq.setUsePooledConnection(false);
        activemq.setUsername("");
        activemq.setPassword("");
        assertCredentials(null, null, connectionFactory("activemq:queue:in"));

        activemq.setBrokerURL("tcp://localhost:1?jms.userName=url&jms.password=urlSecret");
        assertCredentials("url", "urlSecret", connectionFactory("activemq:queue:url"));
    }
}
