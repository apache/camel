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
package org.apache.camel.component.reactive.streams;

import java.util.Map;
import java.util.Objects;

import org.apache.camel.Endpoint;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.component.reactive.streams.api.CamelReactiveStreamsService;
import org.apache.camel.component.reactive.streams.engine.ReactiveStreamsEngineConfiguration;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.service.ServiceHelper;

/**
 * The Camel reactive-streams component.
 */
@Component("reactive-streams")
public class ReactiveStreamsComponent extends DefaultComponent {
    @Metadata(label = "common", defaultValue = "CamelReactiveStreamsWorker",
              description = "The name of the worker thread pool of the built-in engine, used in the names of its threads."
                            + " The pool calls onNext, onError and onComplete of the external Subscribers of the streams."
                            + " Not used when reactiveStreamsEngineConfiguration is set, when the engine is a bean of the"
                            + " registry, or with another engine (see serviceType), such as reactor or rxjava.")
    private String threadPoolName = "CamelReactiveStreamsWorker";
    @Metadata(label = "common", defaultValue = "10",
              description = "The core number of threads of the worker thread pool of the built-in engine. The pool"
                            + " creates threads up to this number before queuing additional tasks. It is capped at "
                            + "threadPoolMaxSize. Not used when reactiveStreamsEngineConfiguration is set, when the engine"
                            + " is a bean of the registry, or with another engine (see serviceType).")
    private int threadPoolMinSize = 10;
    @Metadata(label = "common", defaultValue = "10",
              description = "The maximum number of threads of the worker thread pool of the built-in engine. It must not"
                            + " be lower than threadPoolMinSize. Threads above threadPoolMinSize are only started when"
                            + " the task queue of the pool is full. Idle threads stop after the keep alive time of the"
                            + " default thread pool profile (60 seconds by default). Not used when"
                            + " reactiveStreamsEngineConfiguration is set,"
                            + " when the engine is a bean of the registry, or with another engine (see serviceType).")
    private int threadPoolMaxSize = 10;
    @Metadata(label = "producer", defaultValue = "BUFFER",
              description = "The default backpressure strategy of the streams that routes publish to: what the Publisher"
                            + " of a stream does with the exchanges sent to it while a Subscriber has not requested them"
                            + " yet with request(n). BUFFER keeps all of them, OLDEST keeps only the oldest one and"
                            + " discards the newer ones, LATEST keeps only the newest one and discards the older one."
                            + " A discarded exchange fails with ReactiveStreamsDiscardedException. An endpoint can set"
                            + " its own strategy.")
    private ReactiveStreamsBackpressureStrategy backpressureStrategy = ReactiveStreamsBackpressureStrategy.BUFFER;
    @Metadata(label = "advanced",
              description = "The name of the reactive streams engine (CamelReactiveStreamsService) to use: a"
                            + " CamelReactiveStreamsService or CamelReactiveStreamsServiceFactory bean with this name in"
                            + " the registry, or else the factory registered under this name on the classpath, such as"
                            + " reactor (camel-reactor) or rxjava (camel-rxjava). When not set, the only"
                            + " CamelReactiveStreamsService or CamelReactiveStreamsServiceFactory bean of the registry"
                            + " is used, or else the built-in engine (default-service).")
    private String serviceType;
    @Metadata(label = "advanced",
              description = "The configuration of the worker thread pool of the built-in engine: its name, core and"
                            + " maximum number of threads. When set, the threadPoolName, threadPoolMinSize and"
                            + " threadPoolMaxSize options are not used.")
    private ReactiveStreamsEngineConfiguration reactiveStreamsEngineConfiguration;

    private CamelReactiveStreamsService service;

    public ReactiveStreamsComponent() {
    }

    // ****************************************
    // Lifecycle/Implementation
    // ****************************************

    @Override
    protected void doStart() throws Exception {
        // force creation of ReactiveStreamsService
        getReactiveStreamsService();

        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        ServiceHelper.stopService(service);

        super.doStop();
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        ReactiveStreamsEndpoint endpoint = new ReactiveStreamsEndpoint(uri, this);
        endpoint.setStream(remaining);

        setProperties(endpoint, parameters);

        if (endpoint.getBackpressureStrategy() == null) {
            endpoint.setBackpressureStrategy(this.backpressureStrategy);
        }

        return endpoint;
    }

    // ****************************************
    // Properties
    // ****************************************

    public ReactiveStreamsEngineConfiguration getReactiveStreamsEngineConfiguration() {
        return reactiveStreamsEngineConfiguration;
    }

    /**
     * The configuration of the worker thread pool of the built-in engine: its name, core and maximum number of threads.
     * When set, the threadPoolName, threadPoolMinSize and threadPoolMaxSize options are not used.
     */
    public void setReactiveStreamsEngineConfiguration(ReactiveStreamsEngineConfiguration reactiveStreamsEngineConfiguration) {
        this.reactiveStreamsEngineConfiguration = reactiveStreamsEngineConfiguration;
    }

    public ReactiveStreamsBackpressureStrategy getBackpressureStrategy() {
        return backpressureStrategy;
    }

    /**
     * The default backpressure strategy of the streams that routes publish to: what the Publisher of a stream does with
     * the exchanges sent to it while a Subscriber has not requested them yet with request(n). BUFFER keeps all of them,
     * OLDEST keeps only the oldest one and discards the newer ones, LATEST keeps only the newest one and discards the
     * older one. A discarded exchange fails with ReactiveStreamsDiscardedException. An endpoint can set its own
     * strategy.
     */
    public void setBackpressureStrategy(
            ReactiveStreamsBackpressureStrategy backpressureStrategy) {
        this.backpressureStrategy = Objects.requireNonNull(backpressureStrategy);
    }

    public String getServiceType() {
        return serviceType;
    }

    /**
     * The name of the reactive streams engine (CamelReactiveStreamsService) to use: a CamelReactiveStreamsService or
     * CamelReactiveStreamsServiceFactory bean with this name in the registry, or else the factory registered under this
     * name on the classpath, such as reactor (camel-reactor) or rxjava (camel-rxjava). When not set, the only
     * CamelReactiveStreamsService or CamelReactiveStreamsServiceFactory bean of the registry is used, or else the
     * built-in engine (default-service).
     */
    public void setServiceType(String serviceType) {
        this.serviceType = serviceType;
    }

    public String getThreadPoolName() {
        return threadPoolName;
    }

    /**
     * The name of the worker thread pool of the built-in engine, used in the names of its threads. The pool calls
     * onNext, onError and onComplete of the external Subscribers of the streams. Not used when
     * reactiveStreamsEngineConfiguration is set, when the engine is a bean of the registry, or with another engine (see
     * serviceType), such as reactor or rxjava.
     */
    public void setThreadPoolName(String threadPoolName) {
        this.threadPoolName = threadPoolName;
    }

    public int getThreadPoolMinSize() {
        return threadPoolMinSize;
    }

    /**
     * The core number of threads of the worker thread pool of the built-in engine. The pool creates threads up to this
     * number before queuing additional tasks. It is capped at threadPoolMaxSize. Not used when
     * reactiveStreamsEngineConfiguration is set, when the engine is a bean of the registry, or with another engine (see
     * serviceType).
     */
    public void setThreadPoolMinSize(int threadPoolMinSize) {
        this.threadPoolMinSize = threadPoolMinSize;
    }

    public int getThreadPoolMaxSize() {
        return threadPoolMaxSize;
    }

    /**
     * The maximum number of threads of the worker thread pool of the built-in engine. It must not be lower than
     * threadPoolMinSize. Threads above threadPoolMinSize are only started when the task queue of the pool is full. Idle
     * threads stop after the keep alive time of the default thread pool profile (60 seconds by default). Not used when
     * reactiveStreamsEngineConfiguration is set, when the engine is a bean of the registry, or with another engine (see
     * serviceType).
     */
    public void setThreadPoolMaxSize(int threadPoolMaxSize) {
        this.threadPoolMaxSize = threadPoolMaxSize;
    }

    /**
     * Lazy creation of the CamelReactiveStreamsService
     *
     * @return the reactive streams service
     */
    public CamelReactiveStreamsService getReactiveStreamsService() {
        lock.lock();
        try {
            if (reactiveStreamsEngineConfiguration == null) {
                reactiveStreamsEngineConfiguration = new ReactiveStreamsEngineConfiguration();
                reactiveStreamsEngineConfiguration.setThreadPoolMaxSize(threadPoolMaxSize);
                reactiveStreamsEngineConfiguration.setThreadPoolMinSize(threadPoolMinSize);
                reactiveStreamsEngineConfiguration.setThreadPoolName(threadPoolName);
            }

            if (service == null) {
                this.service = ReactiveStreamsHelper.resolveReactiveStreamsService(
                        getCamelContext(),
                        this.serviceType,
                        this.reactiveStreamsEngineConfiguration,
                        this.backpressureStrategy);

                try {
                    // Start the service and add it to the Camel context to expose managed attributes
                    getCamelContext().addService(service, true, true);
                } catch (Exception e) {
                    throw new RuntimeCamelException(e);
                }
            }

            return service;
        } finally {
            lock.unlock();
        }
    }

    // ****************************************
    // Helpers
    // ****************************************

    public static ReactiveStreamsComponent withServiceType(String serviceType) {
        ReactiveStreamsComponent component = new ReactiveStreamsComponent();
        component.setServiceType(serviceType);

        return component;
    }
}
