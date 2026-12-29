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

import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.CamelContext;
import org.apache.camel.component.jms.JmsComponent;
import org.apache.camel.component.jms.JmsConfiguration;
import org.apache.camel.component.jms.JmsEndpoint;
import org.apache.camel.component.jms.QueueBrowseStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.component.PropertyConfigurerSupport;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;
import org.apache.camel.util.URISupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.connection.SingleConnectionFactory;

/**
 * The ActiveMQ 6.x Component.
 */
@Component("activemq6")
public class ActiveMQComponent extends JmsComponent {

    private static final Logger LOG = LoggerFactory.getLogger(ActiveMQComponent.class);

    private final CopyOnWriteArrayList<SingleConnectionFactory> singleConnectionFactoryList = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Object> pooledConnectionFactoryServiceList = new CopyOnWriteArrayList<>();
    private boolean embedded;

    public ActiveMQComponent() {
    }

    public ActiveMQComponent(CamelContext context) {
        super(context);
    }

    public ActiveMQComponent(ActiveMQConfiguration configuration) {
        setConfiguration(configuration);
    }

    /**
     * Creates an <a href="http://camel.apache.org/activemq.html">ActiveMQ Component</a>
     *
     * @return the created component
     */
    public static ActiveMQComponent activeMQComponent() {
        return new ActiveMQComponent();
    }

    /**
     * Creates an <a href="http://camel.apache.org/activemq.html">ActiveMQ Component</a> connecting to the given
     * <a href="http://activemq.apache.org/configuring-transports.html">broker URL</a>
     *
     * @param  brokerURL the URL to connect to
     * @return           the created component
     */
    public static ActiveMQComponent activeMQComponent(String brokerURL) {
        ActiveMQComponent answer = new ActiveMQComponent();
        if (answer.getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            activeMQConfiguration.setBrokerURL(brokerURL);
        }

        return answer;
    }

    public boolean isEmbedded() {
        return embedded;
    }

    /**
     * Whether to connect to an embedded, in-memory and non-persistent ActiveMQ Classic broker, for development and
     * testing. When true, brokerURL is set to vm://localhost?broker.persistent=false: the vm transport of the ActiveMQ
     * client starts a broker named localhost in the JVM on the first connection. This needs the
     * org.apache.activemq:activemq-broker JAR on the classpath. Setting it to false does not change brokerURL.
     */
    @Metadata(label = "common",
              description = "Whether to connect to an embedded, in-memory and non-persistent ActiveMQ Classic broker, for"
                            + " development and testing. When true, brokerURL is set to vm://localhost?broker.persistent=false:"
                            + " the vm transport of the ActiveMQ client starts a broker named localhost in the JVM on the first"
                            + " connection. This needs the org.apache.activemq:activemq-broker JAR on the classpath. Setting it"
                            + " to false does not change brokerURL.")
    public void setEmbedded(boolean embedded) {
        this.embedded = embedded;
        if (embedded) {
            setBrokerURL("vm://localhost?broker.persistent=false");
            LOG.info("Using embedded in-memory ActiveMQ broker (you must have activemq-broker JAR added as dependency)");
        }
    }

    public String getBrokerURL() {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            return activeMQConfiguration.getBrokerURL();
        }
        return null;
    }

    /**
     * The URL of the ActiveMQ Classic broker that the component creates its ActiveMQConnectionFactory with, such as
     * tcp://localhost:61616, ssl://host:61617 or failover:(tcp://host1:61616,tcp://host2:61616). Options of the
     * connection factory can be added to the query with the jms. prefix, for example jms.prefetchPolicy.all=10. When
     * not set, the default of the ActiveMQ client is used: failover://tcp://localhost:61616, where the host and port
     * come from the JVM system properties AMQ_HOST and AMQ_PORT (or org.apache.activemq.AMQ_HOST and
     * org.apache.activemq.AMQ_PORT), and the whole tcp URL from BROKER_BIND_URL (or
     * org.apache.activemq.BROKER_BIND_URL). When you set a connectionFactory, the component does not create one, and
     * this URL is set only on an ActiveMQConnectionFactory that is set directly or inside a Spring
     * CachingConnectionFactory or DelegatingConnectionFactory.
     */
    @Metadata(label = "common",
              description = "The URL of the ActiveMQ Classic broker that the component creates its"
                            + " ActiveMQConnectionFactory with, such as tcp://localhost:61616, ssl://host:61617 or"
                            + " failover:(tcp://host1:61616,tcp://host2:61616). Options of the connection factory can be added to the query with the jms. prefix, for example"
                            + " jms.prefetchPolicy.all=10. When not set, the default of the ActiveMQ client is used:"
                            + " failover://tcp://localhost:61616, where the host and port come from the JVM system properties"
                            + " AMQ_HOST and AMQ_PORT (or org.apache.activemq.AMQ_HOST and org.apache.activemq.AMQ_PORT), and"
                            + " the whole tcp URL from BROKER_BIND_URL (or org.apache.activemq.BROKER_BIND_URL). When you set"
                            + " a connectionFactory, the component does not create one, and this URL is set only on an"
                            + " ActiveMQConnectionFactory that is set directly or inside a Spring CachingConnectionFactory or"
                            + " DelegatingConnectionFactory.")
    public void setBrokerURL(String brokerURL) {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            activeMQConfiguration.setBrokerURL(brokerURL);
        }
    }

    /**
     * Whether the ActiveMQConnectionFactory that the component creates deserializes the body of a JMS ObjectMessage of
     * any class (trustAllPackages of the ActiveMQ client). When false, the client deserializes only primitive and basic
     * java.lang types and classes of the trusted packages (org.apache.activemq, org.fusesource.hawtbuf and
     * com.thoughtworks.xstream.mapper by default, or the list in the JVM system property
     * org.apache.activemq.SERIALIZABLE_PACKAGES), and fails on other classes. Java deserialization of untrusted data
     * can run code, so enable this only when you trust every sender. Camel reads an ObjectMessage only with
     * objectMessageEnabled. Not used when a connectionFactory is set.
     */
    @Metadata(defaultValue = "false", label = "advanced", security = "insecure:serialization",
              description = "Whether the ActiveMQConnectionFactory that the component creates deserializes the body of a"
                            + " JMS ObjectMessage of any class (trustAllPackages of the ActiveMQ client). When false, the client"
                            + " deserializes only primitive and basic java.lang types and classes of the trusted packages"
                            + " (org.apache.activemq, org.fusesource.hawtbuf and com.thoughtworks.xstream.mapper by default, or"
                            + " the list in the JVM system property org.apache.activemq.SERIALIZABLE_PACKAGES), and fails on"
                            + " other classes. Java deserialization of untrusted data can run code, so enable this only when"
                            + " you trust every sender. Camel reads an ObjectMessage only with objectMessageEnabled. Not used"
                            + " when a connectionFactory is set.")
    public void setTrustAllPackages(boolean trustAllPackages) {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            activeMQConfiguration.setTrustAllPackages(trustAllPackages);
        }
    }

    public boolean isTrustAllPackages() {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            return activeMQConfiguration.isTrustAllPackages();
        }
        return false;
    }

    /**
     * Whether the ActiveMQConnectionFactory that the component creates is wrapped in a pooled-jms
     * JmsPoolConnectionFactory, which keeps JMS connections and sessions open and reuses them. Each endpoint gets its
     * own pool, with the defaults of pooled-jms. This needs the org.messaginghub:pooled-jms JAR on the classpath,
     * otherwise creating the connection factory fails. When false, and useSingleConnection is false, the plain
     * ActiveMQConnectionFactory is used, and the Spring JmsTemplate of a producer opens and closes a connection,
     * session and producer for every message it sends. useSingleConnection takes precedence over this option. Not used
     * when a connectionFactory is set.
     */
    @Metadata(defaultValue = "true", label = "common",
              description = "Whether the ActiveMQConnectionFactory that the component creates is wrapped in a pooled-jms"
                            + " JmsPoolConnectionFactory, which keeps JMS connections and sessions open and reuses them. Each"
                            + " endpoint gets its own pool, with the defaults of pooled-jms. This needs the"
                            + " org.messaginghub:pooled-jms JAR on the classpath, otherwise creating the connection factory"
                            + " fails. When false, and useSingleConnection is false, the plain ActiveMQConnectionFactory is used,"
                            + " and the Spring JmsTemplate of a producer opens and closes a connection, session and producer for"
                            + " every message it sends. useSingleConnection takes precedence over this option. Not used when a"
                            + " connectionFactory is set.")
    public void setUsePooledConnection(boolean usePooledConnection) {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            activeMQConfiguration.setUsePooledConnection(usePooledConnection);
        }
    }

    public boolean isUsePooledConnection() {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            return activeMQConfiguration.isUsePooledConnection();
        }
        return true;
    }

    /**
     * Whether the ActiveMQConnectionFactory that the component creates is wrapped in a Spring SingleConnectionFactory,
     * so that each endpoint uses one shared JMS connection that stays open, and opens a new session and producer for
     * every message it sends. Takes precedence over usePooledConnection. It cannot be combined with clientId: the
     * shared connection refuses to set a client ID. Not used when a connectionFactory is set.
     */
    @Metadata(defaultValue = "false", label = "common",
              description = "Whether the ActiveMQConnectionFactory that the component creates is wrapped in a Spring"
                            + " SingleConnectionFactory, so that each endpoint uses one shared JMS connection that stays open,"
                            + " and opens a new session and producer for every message it sends. Takes precedence over"
                            + " usePooledConnection. It cannot be combined with clientId: the shared connection refuses to set a"
                            + " client ID. Not used when a connectionFactory is set.")
    public void setUseSingleConnection(boolean useSingleConnection) {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            activeMQConfiguration.setUseSingleConnection(useSingleConnection);
        }
    }

    public boolean isUseSingleConnection() {
        if (getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            return activeMQConfiguration.isUseSingleConnection();
        }
        return false;
    }

    @Override
    protected void configureConnectionFactoryOptions(JmsEndpoint endpoint, Map<String, Object> parameters) throws Exception {
        // with another configuration the options stay in the parameters, and are reported as unknown
        if (endpoint.getConfiguration() instanceof ActiveMQConfiguration activeMQConfiguration) {
            Object useSingleConnection = parameters.remove("useSingleConnection");
            if (useSingleConnection != null) {
                activeMQConfiguration.setUseSingleConnection(
                        PropertyConfigurerSupport.property(getCamelContext(), boolean.class, useSingleConnection));
            }
            Object usePooledConnection = parameters.remove("usePooledConnection");
            if (usePooledConnection != null) {
                activeMQConfiguration.setUsePooledConnection(
                        PropertyConfigurerSupport.property(getCamelContext(), boolean.class, usePooledConnection));
            }
        }
    }

    protected void addPooledConnectionFactoryService(Object pooledConnectionFactoryService) {
        pooledConnectionFactoryServiceList.add(pooledConnectionFactoryService);
    }

    protected void addSingleConnectionFactory(SingleConnectionFactory singleConnectionFactory) {
        singleConnectionFactoryList.add(singleConnectionFactory);
    }

    @Override
    protected String convertPathToActualDestination(String path, Map<String, Object> parameters) {
        // support ActiveMQ destination options using the destination. prefix
        // http://activemq.apache.org/destination-options.html
        Map<String, Object> options = PropertiesHelper.extractProperties(parameters, "destination.");

        String query = URISupport.createQueryString(options);

        // if we have destination options then append them to the destination
        // name
        if (ObjectHelper.isNotEmpty(query)) {
            return path + "?" + query;
        } else {
            return path;
        }
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        // use OriginalDestinationPropagateStrategy by default if no custom
        // strategy has been set
        if (getMessageCreatedStrategy() == null) {
            setMessageCreatedStrategy(new OriginalDestinationPropagateStrategy());
        }
    }

    @Override
    protected void doStop() throws Exception {
        // close the connections of the connection factories that the endpoints created, but keep the factories usable:
        // the endpoints keep them, and open new connections when the component is started again
        for (Object s : pooledConnectionFactoryServiceList) {
            invokePooledConnectionFactory(s, "clear");
        }
        for (SingleConnectionFactory s : singleConnectionFactoryList) {
            try {
                s.resetConnection();
            } catch (Exception e) {
                LOG.debug("Error resetting the connection of {}. This exception is ignored.", s, e);
            }
        }

        super.doStop();
    }

    @Override
    protected void doShutdown() throws Exception {
        for (Object s : pooledConnectionFactoryServiceList) {
            invokePooledConnectionFactory(s, "stop");
        }
        pooledConnectionFactoryServiceList.clear();

        for (SingleConnectionFactory s : singleConnectionFactoryList) {
            try {
                s.destroy();
            } catch (Exception e) {
                LOG.debug("Error destroying {}. This exception is ignored.", s, e);
            }
        }
        singleConnectionFactoryList.clear();

        super.doShutdown();
    }

    private static void invokePooledConnectionFactory(Object pooledConnectionFactory, String method) {
        try {
            // invoke the method if it exists
            Method m = pooledConnectionFactory.getClass().getMethod(method);
            org.apache.camel.support.ObjectHelper.invokeMethod(m, pooledConnectionFactory);
        } catch (NoSuchMethodException e) {
            // the connection factory does not have this method
        } catch (Exception e) {
            LOG.debug("Error invoking {} on {}. This exception is ignored.", method, pooledConnectionFactory, e);
        }
    }

    /**
     * Configuration of ActiveMQ
     */
    @Override
    public void setConfiguration(JmsConfiguration configuration) {
        if (configuration instanceof ActiveMQConfiguration activeMQConfiguration) {
            activeMQConfiguration.setActiveMQComponent(this);
        }
        super.setConfiguration(configuration);
    }

    @Override
    protected JmsConfiguration createConfiguration() {
        ActiveMQConfiguration answer = new ActiveMQConfiguration();
        answer.setActiveMQComponent(this);
        return answer;
    }

    @Override
    protected JmsEndpoint createTemporaryTopicEndpoint(
            String uri, JmsComponent component, String subject, JmsConfiguration configuration) {
        return new ActiveMQTemporaryTopicEndpoint(uri, component, subject, configuration);
    }

    @Override
    protected JmsEndpoint createTopicEndpoint(
            String uri, JmsComponent component, String subject, JmsConfiguration configuration) {
        return new ActiveMQEndpoint(uri, component, subject, true, configuration);
    }

    @Override
    protected JmsEndpoint createTemporaryQueueEndpoint(
            String uri, JmsComponent component, String subject, JmsConfiguration configuration,
            QueueBrowseStrategy queueBrowseStrategy) {
        return new ActiveMQTemporaryQueueEndpoint(uri, component, subject, configuration, queueBrowseStrategy);
    }

    @Override
    protected JmsEndpoint createQueueEndpoint(
            String uri, JmsComponent component, String subject, JmsConfiguration configuration,
            QueueBrowseStrategy queueBrowseStrategy) {
        return new ActiveMQQueueEndpoint(uri, component, subject, configuration, queueBrowseStrategy);
    }
}
