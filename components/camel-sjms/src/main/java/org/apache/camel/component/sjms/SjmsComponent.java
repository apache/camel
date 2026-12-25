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
package org.apache.camel.component.sjms;

import java.util.Map;
import java.util.concurrent.ExecutorService;

import jakarta.jms.ConnectionFactory;
import jakarta.jms.ExceptionListener;

import org.apache.camel.CamelException;
import org.apache.camel.Endpoint;
import org.apache.camel.ExchangePattern;
import org.apache.camel.component.sjms.jms.DefaultDestinationCreationStrategy;
import org.apache.camel.component.sjms.jms.DefaultJmsKeyFormatStrategy;
import org.apache.camel.component.sjms.jms.DestinationCreationStrategy;
import org.apache.camel.component.sjms.jms.JmsKeyFormatStrategy;
import org.apache.camel.component.sjms.jms.MessageCreatedStrategy;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HeaderFilterStrategyComponent;

@Component("sjms")
public class SjmsComponent extends HeaderFilterStrategyComponent {

    private ExecutorService asyncStartStopExecutorService;

    @Metadata(label = "common", autowired = true,
              description = "The JMS ConnectionFactory that creates the JMS connections; set it on the component or on the"
                            + " endpoint. The producer opens and closes a connection for each message it sends, so use a pooling"
                            + " ConnectionFactory for producers.")
    private ConnectionFactory connectionFactory;
    @Metadata(description = "The JMS client ID that the consumers set on their JMS connection (Connection.setClientID), for the"
                            + " endpoints that do not set their own. The JMS provider allows a client ID on one connection at a"
                            + " time, so set it on the component only when it has a single consumer endpoint. A durable topic"
                            + " subscription that is not shared needs it. A request/reply producer sets it, with the suffix"
                            + " .CamelReplyManager, on the connection of its reply consumer.")
    private String clientId;
    @Metadata(label = "advanced",
              description = "The strategy that encodes the names of Camel headers into names that JMS allows for message"
                            + " properties when sending, and decodes them when receiving. The default replaces a dot with _DOT_ and"
                            + " a hyphen with _HYPHEN_, and back. Refer to a custom"
                            + " org.apache.camel.component.sjms.jms.JmsKeyFormatStrategy with the # notation. It is the default of"
                            + " the endpoints, which can set their own.")
    private JmsKeyFormatStrategy jmsKeyFormatStrategy = new DefaultJmsKeyFormatStrategy();
    @Metadata(label = "advanced",
              description = "A custom DestinationCreationStrategy that creates the jakarta.jms.Destination for a destination"
                            + " name, and the temporary queue for the replies of request/reply. The default calls"
                            + " Session.createQueue, Session.createTopic or Session.createTemporaryQueue.")
    private DestinationCreationStrategy destinationCreationStrategy = new DefaultDestinationCreationStrategy();
    @Metadata(label = "advanced",
              description = "A MessageCreatedStrategy that Camel calls each time it creates a jakarta.jms.Message to send (also"
                            + " for the replies of the consumer), to change the message before it is sent.")
    private MessageCreatedStrategy messageCreatedStrategy;
    @Metadata(defaultValue = "5000", label = "advanced", javaType = "java.time.Duration",
              description = "The time in millis between the attempts of the consumer (and of the reply consumer of a"
                            + " request/reply producer) to reconnect after its JMS connection failed. The first attempt is made 1"
                            + " second after the failure, and the attempts go on until one succeeds or the consumer stops.")
    private long recoveryInterval = 5000;
    @Metadata(defaultValue = "1000", label = "advanced", javaType = "java.time.Duration",
              description = "How often, in millis, a request/reply (InOut) producer checks for requests whose requestTimeout has"
                            + " passed, and fails them with an ExchangeTimedOutException. Lower it to react sooner to a timeout.")
    private long requestTimeoutCheckerInterval = 1000L;
    @Metadata(label = "advanced", defaultValue = "1",
              description = "The maximum number of threads, per request/reply (InOut) producer, that continue routing the"
                            + " exchanges whose reply did not arrive within the requestTimeout (they continue with an"
                            + " ExchangeTimedOutException). Must be at least 1.")
    private int replyToOnTimeoutMaxConcurrentConsumers = 1;
    @Metadata(label = "advanced",
              description = "A jakarta.jms.ExceptionListener that the consumer (and the reply consumer of a request/reply"
                            + " producer) notifies when its JMS connection fails, or when a JMSException occurs while it handles a"
                            + " message. The consumer reconnects by itself (see recoveryInterval).")
    private ExceptionListener exceptionListener;
    @Metadata(label = "advanced,security",
              description = "Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied as a defense-in-depth"
                            + " check on the class of the body returned by jakarta.jms.ObjectMessage.getObject()."
                            + " The pattern is evaluated after the JMS provider has deserialized the payload, so this option"
                            + " alone does not prevent gadget-chain execution that happens inside the provider's ObjectInputStream;"
                            + " to block such attacks, also configure the JMS provider's own deserialization filter and/or"
                            + " the JVM-wide -Djdk.serialFilter. When this option is not set and no JVM-wide filter is configured,"
                            + " a conservative default filter denying java.net.** and otherwise allowing java.**, javax.**"
                            + " and org.apache.camel.** is applied.")
    private String deserializationFilter;
    @Metadata(label = "advanced", security = "insecure:serialization",
              description = "Whether to enable sending and receiving JMS ObjectMessage."
                            + " By default this is disabled because Java object serialization is a known source of security"
                            + " vulnerabilities. Enable this option only if you trust the source of the messages and need"
                            + " to send or receive Java serialized objects via JMS. When disabled, Camel will refuse to"
                            + " create or read JMS ObjectMessage instances. Options that rely on ObjectMessage internally"
                            + " (such as transferException) require this option to be enabled.")
    private boolean objectMessageEnabled;

    public SjmsComponent() {
    }

    protected SjmsComponent(Class<? extends Endpoint> endpointClass) {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        validateMepAndReplyTo(parameters);

        SjmsEndpoint endpoint = createSjmsEndpoint(uri, remaining);
        endpoint.setConnectionFactory(connectionFactory);
        endpoint.setDestinationCreationStrategy(destinationCreationStrategy);
        endpoint.setRecoveryInterval(recoveryInterval);
        endpoint.setMessageCreatedStrategy(messageCreatedStrategy);
        endpoint.setClientId(clientId);
        endpoint.setExceptionListener(exceptionListener);
        endpoint.setDeserializationFilter(deserializationFilter);
        endpoint.setObjectMessageEnabled(objectMessageEnabled);
        if (jmsKeyFormatStrategy != null) {
            endpoint.setJmsKeyFormatStrategy(jmsKeyFormatStrategy);
        }
        if (getHeaderFilterStrategy() != null) {
            endpoint.setHeaderFilterStrategy(getHeaderFilterStrategy());
        }
        setProperties(endpoint, parameters);
        return endpoint;
    }

    protected SjmsEndpoint createSjmsEndpoint(String uri, String remaining) {
        return new SjmsEndpoint(uri, this, remaining);
    }

    /**
     * Helper method used to verify that when there is a replyTo value we are using the InOut MEP. If namedReplyTo is
     * defined and the MEP is InOnly the endpoint won't be expecting a reply so throw an error to alert the user.
     *
     * @param  parameters {@link Endpoint} parameters
     * @throws Exception  throws a {@link CamelException} when MEP equals InOnly and replyTo is defined.
     */
    private static void validateMepAndReplyTo(Map<String, Object> parameters) throws Exception {
        boolean replyToSet = parameters.containsKey("replyTo");
        boolean mepSet = parameters.containsKey("exchangePattern");
        if (replyToSet && mepSet) {
            if (!parameters.get("exchangePattern").equals(ExchangePattern.InOut.toString())) {
                String replyTo = (String) parameters.get("replyTo");
                ExchangePattern mep = ExchangePattern.valueOf((String) parameters.get("exchangePattern"));
                throw new CamelException(
                        "Setting parameter replyTo=" + replyTo
                                         + " requires a MEP of type InOut. Parameter exchangePattern is set to " + mep);
            }
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        if (asyncStartStopExecutorService != null) {
            getCamelContext().getExecutorServiceManager().shutdownNow(asyncStartStopExecutorService);
            asyncStartStopExecutorService = null;
        }
        super.doShutdown();
    }

    protected ExecutorService getAsyncStartStopExecutorService() {
        lock.lock();
        try {
            if (asyncStartStopExecutorService == null) {
                // use a cached thread pool for async start tasks as they can run for a while, and we need a dedicated thread
                // for each task, and the thread pool will shrink when no more tasks running
                asyncStartStopExecutorService
                        = getCamelContext().getExecutorServiceManager().newCachedThreadPool(this, "AsyncStartStopListener");
            }
            return asyncStartStopExecutorService;
        } finally {
            lock.unlock();
        }
    }

    /**
     * The JMS ConnectionFactory that creates the JMS connections; set it on the component or on the endpoint. The
     * producer opens and closes a connection for each message it sends, so use a pooling ConnectionFactory for
     * producers.
     */
    public void setConnectionFactory(ConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public ConnectionFactory getConnectionFactory() {
        return connectionFactory;
    }

    /**
     * A jakarta.jms.ExceptionListener that the consumer (and the reply consumer of a request/reply producer) notifies
     * when its JMS connection fails, or when a JMSException occurs while it handles a message. The consumer reconnects
     * by itself (see recoveryInterval).
     */
    public void setExceptionListener(ExceptionListener exceptionListener) {
        this.exceptionListener = exceptionListener;
    }

    public ExceptionListener getExceptionListener() {
        return exceptionListener;
    }

    /**
     * The strategy that encodes the names of Camel headers into names that JMS allows for message properties when
     * sending, and decodes them when receiving. The default replaces a dot with _DOT_ and a hyphen with _HYPHEN_, and
     * back. Refer to a custom org.apache.camel.component.sjms.jms.JmsKeyFormatStrategy with the # notation. It is the
     * default of the endpoints, which can set their own.
     */
    public void setJmsKeyFormatStrategy(JmsKeyFormatStrategy jmsKeyFormatStrategy) {
        this.jmsKeyFormatStrategy = jmsKeyFormatStrategy;
    }

    public JmsKeyFormatStrategy getJmsKeyFormatStrategy() {
        return jmsKeyFormatStrategy;
    }

    public DestinationCreationStrategy getDestinationCreationStrategy() {
        return destinationCreationStrategy;
    }

    /**
     * A custom DestinationCreationStrategy that creates the jakarta.jms.Destination for a destination name, and the
     * temporary queue for the replies of request/reply. The default calls Session.createQueue, Session.createTopic or
     * Session.createTemporaryQueue.
     */
    public void setDestinationCreationStrategy(DestinationCreationStrategy destinationCreationStrategy) {
        this.destinationCreationStrategy = destinationCreationStrategy;
    }

    public MessageCreatedStrategy getMessageCreatedStrategy() {
        return messageCreatedStrategy;
    }

    /**
     * A MessageCreatedStrategy that Camel calls each time it creates a jakarta.jms.Message to send (also for the
     * replies of the consumer), to change the message before it is sent.
     */
    public void setMessageCreatedStrategy(MessageCreatedStrategy messageCreatedStrategy) {
        this.messageCreatedStrategy = messageCreatedStrategy;
    }

    public String getClientId() {
        return clientId;
    }

    /**
     * The JMS client ID that the consumers set on their JMS connection (Connection.setClientID), for the endpoints that
     * do not set their own. The JMS provider allows a client ID on one connection at a time, so set it on the component
     * only when it has a single consumer endpoint. A durable topic subscription that is not shared needs it. A
     * request/reply producer sets it, with the suffix .CamelReplyManager, on the connection of its reply consumer.
     */
    public void setClientId(String clientId) {
        this.clientId = clientId;
    }

    public long getRecoveryInterval() {
        return recoveryInterval;
    }

    /**
     * The time in millis between the attempts of the consumer (and of the reply consumer of a request/reply producer)
     * to reconnect after its JMS connection failed. The first attempt is made 1 second after the failure, and the
     * attempts go on until one succeeds or the consumer stops.
     */
    public void setRecoveryInterval(long recoveryInterval) {
        this.recoveryInterval = recoveryInterval;
    }

    public long getRequestTimeoutCheckerInterval() {
        return requestTimeoutCheckerInterval;
    }

    /**
     * How often, in millis, a request/reply (InOut) producer checks for requests whose requestTimeout has passed, and
     * fails them with an ExchangeTimedOutException. Lower it to react sooner to a timeout.
     */
    public void setRequestTimeoutCheckerInterval(long requestTimeoutCheckerInterval) {
        this.requestTimeoutCheckerInterval = requestTimeoutCheckerInterval;
    }

    public int getReplyToOnTimeoutMaxConcurrentConsumers() {
        return replyToOnTimeoutMaxConcurrentConsumers;
    }

    /**
     * The maximum number of threads, per request/reply (InOut) producer, that continue routing the exchanges whose
     * reply did not arrive within the requestTimeout (they continue with an ExchangeTimedOutException). Must be at
     * least 1.
     */
    public void setReplyToOnTimeoutMaxConcurrentConsumers(int replyToOnTimeoutMaxConcurrentConsumers) {
        this.replyToOnTimeoutMaxConcurrentConsumers = replyToOnTimeoutMaxConcurrentConsumers;
    }

    public String getDeserializationFilter() {
        return deserializationFilter;
    }

    /**
     * Sets an ObjectInputFilter pattern (jdk.serialFilter syntax) applied as a defense-in-depth check on the class of
     * the body returned by jakarta.jms.ObjectMessage.getObject(). The pattern is evaluated after the JMS provider has
     * deserialized the payload, so this option alone does not prevent gadget-chain execution that happens inside the
     * provider's ObjectInputStream; to block such attacks, also configure the JMS provider's own deserialization filter
     * and/or the JVM-wide -Djdk.serialFilter. When this option is not set and no JVM-wide filter is configured, a
     * conservative default filter denying java.net.** and otherwise allowing java.**, javax.** and org.apache.camel.**
     * is applied.
     */
    public void setDeserializationFilter(String deserializationFilter) {
        this.deserializationFilter = deserializationFilter;
    }

    public boolean isObjectMessageEnabled() {
        return objectMessageEnabled;
    }

    /**
     * Whether to enable sending and receiving JMS ObjectMessage. By default this is disabled because Java object
     * serialization is a known source of security vulnerabilities. Enable this option only if you trust the source of
     * the messages and need to send or receive Java serialized objects via JMS. When disabled, Camel will refuse to
     * create or read JMS ObjectMessage instances. Options that rely on ObjectMessage internally (such as
     * transferException) require this option to be enabled.
     */
    public void setObjectMessageEnabled(boolean objectMessageEnabled) {
        this.objectMessageEnabled = objectMessageEnabled;
    }
}
