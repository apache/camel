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
package org.apache.camel.component.event;

import java.util.Objects;

import org.apache.camel.Category;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.processor.loadbalancer.LoadBalancer;
import org.apache.camel.processor.loadbalancer.TopicLoadBalancer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;
import org.springframework.beans.BeansException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextAware;
import org.springframework.context.ApplicationEvent;

import static org.apache.camel.RuntimeCamelException.wrapRuntimeCamelException;

/**
 * Publish and receive the Spring ApplicationEvents of the Spring ApplicationContext.
 */
@UriEndpoint(firstVersion = "1.4.0", scheme = "spring-event", title = "Spring Event", syntax = "spring-event:name",
             remote = false, category = { Category.MESSAGING })
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "org.springframework.context.ApplicationEvent",
                                   description = "The ApplicationEvent itself, for every event of the ApplicationContext:"
                                                 + " an object published with publishEvent comes as a PayloadApplicationEvent,"
                                                 + " and a non-event body a spring-event producer sent as a CamelEvent, whose"
                                                 + " getExchange() holds the sending exchange. A CamelEvent only goes to the"
                                                 + " consumers of the endpoint with the same name"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "An ApplicationEvent body is published as it is. Any other body, also none,"
                                                + " is published as a CamelEvent that holds the exchange, so listeners read the"
                                                + " body from its getExchange()"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "The body is left as it is. The listeners run before the producer returns,"
                                                 + " and a CamelEvent gives them the exchange itself"))
public class EventEndpoint extends DefaultEndpoint implements ApplicationContextAware {
    private LoadBalancer loadBalancer;
    private ApplicationContext applicationContext;

    @UriPath(description = "The name of the endpoint. When the body is not a Spring ApplicationEvent, the producer wraps it"
                           + " in a CamelEvent and publishes that. Only the consumers of endpoints with the same name"
                           + " receive a CamelEvent. Any other ApplicationEvent goes to the consumers of all spring-event"
                           + " endpoints, whatever their name. This includes an ApplicationEvent that a producer publishes.")
    private String name;

    public EventEndpoint(String endpointUri, EventComponent component, String name) {
        super(endpointUri, component);
        this.applicationContext = component.getApplicationContext();
        this.name = name;
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    @Override
    public void setApplicationContext(ApplicationContext applicationContext) throws BeansException {
        this.applicationContext = applicationContext;
    }

    public ApplicationContext getApplicationContext() {
        return applicationContext;
    }

    public String getName() {
        return name;
    }

    /**
     * The name of the endpoint. When the body is not a Spring ApplicationEvent, the producer wraps it in a CamelEvent
     * and publishes that. Only the consumers of endpoints with the same name receive a CamelEvent. Any other
     * ApplicationEvent goes to the consumers of all spring-event endpoints, whatever their name. This includes an
     * ApplicationEvent that a producer publishes.
     */
    public void setName(String name) {
        this.name = name;
    }

    @Override
    public Producer createProducer() throws Exception {
        ObjectHelper.notNull(applicationContext, "applicationContext");
        return new DefaultProducer(this) {
            public void process(Exchange exchange) throws Exception {
                ApplicationEvent event = toApplicationEvent(exchange);
                applicationContext.publishEvent(event);
            }
        };
    }

    @Override
    public EventConsumer createConsumer(Processor processor) throws Exception {
        ObjectHelper.notNull(applicationContext, "applicationContext");
        EventConsumer answer = new EventConsumer(this, processor);
        configureConsumer(answer);
        return answer;
    }

    public void onApplicationEvent(ApplicationEvent event) {
        // a CamelEvent is only for consumers on the endpoint with the same name
        if (event instanceof CamelEvent camelEvent && !Objects.equals(name, camelEvent.getSource().getName())) {
            return;
        }
        Exchange exchange = createExchange();
        exchange.getIn().setBody(event);
        try {
            getLoadBalancer().process(exchange);
        } catch (Exception e) {
            throw wrapRuntimeCamelException(e);
        }
    }

    public LoadBalancer getLoadBalancer() {
        if (loadBalancer == null) {
            loadBalancer = createLoadBalancer();
        }
        return loadBalancer;
    }

    public void setLoadBalancer(LoadBalancer loadBalancer) {
        this.loadBalancer = loadBalancer;
    }

    @Override
    public EventComponent getComponent() {
        return (EventComponent) super.getComponent();
    }

    // Implementation methods
    // -------------------------------------------------------------------------
    public void consumerStarted(EventConsumer consumer) {
        lock.lock();
        try {
            getComponent().consumerStarted(this);
            getLoadBalancer().addProcessor(consumer.getAsyncProcessor());
        } finally {
            lock.unlock();
        }
    }

    public void consumerStopped(EventConsumer consumer) {
        lock.lock();
        try {
            getLoadBalancer().removeProcessor(consumer.getAsyncProcessor());
            if (getLoadBalancer().getProcessors().isEmpty()) {
                getComponent().consumerStopped(this);
            }
        } finally {
            lock.unlock();
        }
    }

    protected LoadBalancer createLoadBalancer() {
        return new TopicLoadBalancer();
    }

    protected ApplicationEvent toApplicationEvent(Exchange exchange) {
        ApplicationEvent event = exchange.getIn().getBody(ApplicationEvent.class);
        if (event != null) {
            return event;
        }
        return new CamelEvent(this, exchange);
    }
}
