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
package org.apache.camel.component.kafka;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.CamelContext;
import org.apache.camel.ExtendedStartupListener;
import org.apache.camel.SSLContextParametersAware;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.support.PropertyBindingSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base class for the Kafka components, holding the component options that are not tied to a specific Kafka client: the
 * poll exception strategy, the backoff used when creating a consumer, global SSL, and the deferred start of consumers
 * until the CamelContext is started.
 */
public abstract class AbstractKafkaComponent extends HealthCheckComponent
        implements SSLContextParametersAware, ExtendedStartupListener {

    private static final Logger LOG = LoggerFactory.getLogger(AbstractKafkaComponent.class);

    private final List<Runnable> pendingConsumers = new CopyOnWriteArrayList<>();
    private final Lock pendingConsumersLock = new ReentrantLock();
    // whether the CamelContext has been started since this component was started, which a CamelContext that resumes
    // does not notify again
    private boolean pendingConsumersStarted;

    @Metadata(label = "security", defaultValue = "false",
              description = "Whether to use the global SSL context parameters of the CamelContext when the endpoint has no"
                            + " sslContextParameters.")
    private boolean useGlobalSslContextParameters;
    @Metadata(autowired = true, label = "consumer,advanced",
              description = "A custom PollExceptionStrategy that decides how the consumer handles an exception thrown while"
                            + " polling records, instead of pollOnError. One instance is shared by all consumer threads;"
                            + " pollExceptionStrategyFactory takes precedence. Only used by the kafka component.")
    private PollExceptionStrategy pollExceptionStrategy;
    @Metadata(label = "consumer,advanced",
              description = "The maximum number of attempts to create and subscribe the Kafka consumer of a consumer thread"
                            + " (also when it is created again after a reconnect), after which Camel gives up and terminates"
                            + " that consumer thread. Creating the consumer fails both for temporary causes, such as a broker"
                            + " host name that cannot be resolved yet, and for lasting ones, such as an invalid configuration,"
                            + " and the Kafka client does not tell them apart. 0 (the default) or a negative value retries"
                            + " forever. To try again after Camel gave up, restart the route.")
    private int createConsumerBackoffMaxAttempts;
    @Metadata(label = "consumer,advanced", defaultValue = "5000",
              description = "The delay in milliseconds between two attempts to create the Kafka consumer (see"
                            + " createConsumerBackoffMaxAttempts).")
    private long createConsumerBackoffInterval = 5000;

    protected AbstractKafkaComponent() {
    }

    protected AbstractKafkaComponent(CamelContext context) {
        super(context);
    }

    /**
     * Completes the configuration of a new endpoint: sets the global SSL context parameters when the endpoint has none,
     * and adds the additional properties of the endpoint uri, with their values resolved (#bean / #class etc).
     *
     * @param configuration                the configuration of the endpoint
     * @param endpointAdditionalProperties the properties of the endpoint uri with the additionalProperties. prefix
     */
    protected void configureEndpoint(
            KafkaClientConfiguration configuration, Map<String, Object> endpointAdditionalProperties) {
        if (configuration.getSslContextParameters() == null) {
            configuration.setSslContextParameters(retrieveGlobalSslContextParameters());
        }

        if (!endpointAdditionalProperties.isEmpty()) {
            Map<String, Object> map = new HashMap<>();
            // resolve parameter values from the values (#bean / #class etc)
            PropertyBindingSupport.bindProperties(getCamelContext(), map, endpointAdditionalProperties);
            // overwrite the additional properties from the endpoint
            configuration.getAdditionalProperties().putAll(map);
        }
    }

    /**
     * Resolves the values of the additional properties of the component configuration (#bean / #class etc).
     */
    protected void bindAdditionalProperties(KafkaClientConfiguration configuration) {
        Map<String, Object> map = new HashMap<>();
        PropertyBindingSupport.bindProperties(getCamelContext(), map, configuration.getAdditionalProperties());
        configuration.setAdditionalProperties(map);
    }

    /**
     * Starts the task once the CamelContext is started, so that a consumer does not process messages before the
     * CamelContext is fully started.
     */
    public void pendingConsumer(Runnable task) {
        pendingConsumers.add(task);
    }

    /**
     * Starts the task now if the CamelContext has been started, or else once the CamelContext is started, so that a
     * consumer does not process messages before the CamelContext is fully started.
     * <p/>
     * Unlike checking only whether the CamelContext is started, this also starts at once a consumer that is started
     * while the CamelContext resumes (a suspend of the CamelContext stops the consumers that cannot be suspended, and
     * its resume starts them again), as the CamelContext does not notify that it is started again after a resume.
     */
    public void startConsumer(Runnable task) {
        pendingConsumersLock.lock();
        try {
            // the CamelContext is also checked, as a component added with addComponent to a started CamelContext is
            // not notified that the CamelContext started
            if (pendingConsumersStarted || getCamelContext().isStarted()) {
                task.run();
            } else {
                pendingConsumers.add(task);
            }
        } finally {
            pendingConsumersLock.unlock();
        }
    }

    @Override
    public boolean isUseGlobalSslContextParameters() {
        return this.useGlobalSslContextParameters;
    }

    /**
     * Whether to use the global SSL context parameters of the CamelContext when the endpoint has no
     * sslContextParameters.
     */
    @Override
    public void setUseGlobalSslContextParameters(boolean useGlobalSslContextParameters) {
        this.useGlobalSslContextParameters = useGlobalSslContextParameters;
    }

    public PollExceptionStrategy getPollExceptionStrategy() {
        return pollExceptionStrategy;
    }

    /**
     * A custom PollExceptionStrategy that decides how the consumer handles an exception thrown while polling records,
     * instead of pollOnError. One instance is shared by all consumer threads; pollExceptionStrategyFactory takes
     * precedence. Only used by the kafka component.
     */
    public void setPollExceptionStrategy(PollExceptionStrategy pollExceptionStrategy) {
        this.pollExceptionStrategy = pollExceptionStrategy;
    }

    public int getCreateConsumerBackoffMaxAttempts() {
        return createConsumerBackoffMaxAttempts;
    }

    /**
     * The maximum number of attempts to create and subscribe the Kafka consumer of a consumer thread (also when it is
     * created again after a reconnect), after which Camel gives up and terminates that consumer thread. Creating the
     * consumer fails both for temporary causes, such as a broker host name that cannot be resolved yet, and for lasting
     * ones, such as an invalid configuration, and the Kafka client does not tell them apart. 0 (the default) or a
     * negative value retries forever. To try again after Camel gave up, restart the route.
     */
    public void setCreateConsumerBackoffMaxAttempts(int createConsumerBackoffMaxAttempts) {
        this.createConsumerBackoffMaxAttempts = createConsumerBackoffMaxAttempts;
    }

    public long getCreateConsumerBackoffInterval() {
        return createConsumerBackoffInterval;
    }

    /**
     * The delay in milliseconds between two attempts to create the Kafka consumer (see
     * createConsumerBackoffMaxAttempts).
     */
    public void setCreateConsumerBackoffInterval(long createConsumerBackoffInterval) {
        this.createConsumerBackoffInterval = createConsumerBackoffInterval;
    }

    @Override
    public void onCamelContextStarted(CamelContext context, boolean alreadyStarted) throws Exception {
        if (alreadyStarted) {
            startPendingConsumers();
        }
    }

    @Override
    public void onCamelContextFullyStarted(CamelContext context, boolean alreadyStarted) throws Exception {
        startPendingConsumers();
    }

    private void startPendingConsumers() {
        pendingConsumersLock.lock();
        try {
            pendingConsumersStarted = true;
            if (!pendingConsumers.isEmpty()) {
                LOG.info("Starting {} pending Kafka consumers as CamelContext is fully started", pendingConsumers.size());
                pendingConsumers.forEach(Runnable::run);
                pendingConsumers.clear();
            }
        } finally {
            pendingConsumersLock.unlock();
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        pendingConsumersLock.lock();
        try {
            // the consumers started after the CamelContext is started again wait for it
            pendingConsumersStarted = false;
        } finally {
            pendingConsumersLock.unlock();
        }
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();
        pendingConsumers.clear();
    }

}
