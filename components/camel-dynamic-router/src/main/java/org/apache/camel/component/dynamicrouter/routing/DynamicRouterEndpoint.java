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
package org.apache.camel.component.dynamicrouter.routing;

import java.util.function.BiFunction;
import java.util.function.Supplier;

import org.apache.camel.CamelContext;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Expression;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.dynamicrouter.filter.DynamicRouterFilterService;
import org.apache.camel.component.dynamicrouter.routing.DynamicRouterProcessor.DynamicRouterProcessorFactory;
import org.apache.camel.component.dynamicrouter.routing.DynamicRouterProducer.DynamicRouterProducerFactory;
import org.apache.camel.processor.RecipientList;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.COMPONENT_SCHEME_ROUTING;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.FIRST_VERSION;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.PROCESSOR_FACTORY_SUPPLIER;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.PRODUCER_FACTORY_SUPPLIER;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.RECIPIENT_LIST_SUPPLIER;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.SYNTAX;
import static org.apache.camel.component.dynamicrouter.routing.DynamicRouterConstants.TITLE;

/**
 * Route exchanges to the subscribers of a channel whose predicates match, where the subscriptions can change at
 * runtime.
 */
@UriEndpoint(firstVersion = FIRST_VERSION,
             scheme = COMPONENT_SCHEME_ROUTING,
             title = TITLE,
             syntax = SYNTAX,
             producerOnly = true,
             remote = false,
             category = { Category.MESSAGING, Category.CORE })
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The message to route: the predicates of the subscriptions on the channel"
                                                + " decide where it goes"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "The body the recipient ends with; with allMatch, the one of the last"
                                                 + " recipient unless an aggregationStrategy is set. When no subscription"
                                                 + " matches, a text that says so, with the body in the originalBody header"))
public class DynamicRouterEndpoint extends DefaultEndpoint {

    private static final Logger LOG = LoggerFactory.getLogger(DynamicRouterEndpoint.class);

    /**
     * Creates the {@link DynamicRouterProcessor} instance.
     */
    private final Supplier<DynamicRouterProcessorFactory> processorFactorySupplier;

    /**
     * Creates a {@link DynamicRouterProducer} instance.
     */
    private final Supplier<DynamicRouterProducerFactory> producerFactorySupplier;

    /**
     * Creates a {@link RecipientList} instance.
     */
    private final BiFunction<CamelContext, Expression, RecipientList> recipientListSupplier;

    @UriPath(description = "The name of the channel. An exchange sent to this endpoint goes to the subscriptions made"
                           + " on this channel (the subscribeChannel of the dynamic-router-control endpoint), and"
                           + " channels keep their subscriptions apart. Only one endpoint URI per channel can be in use"
                           + " at a time, so that URI sets the options of the channel.")
    private final String channel;

    /**
     * The configuration for the Dynamic Router.
     */
    @UriParam
    private final DynamicRouterConfiguration configuration;

    /**
     * The service that manages filters for Dynamic Router channels.
     */
    private final DynamicRouterFilterService filterService;

    /**
     * Whether this endpoint has been stopped (and not initialized again).
     */
    private volatile boolean processorReleased;

    /**
     * Create the Dynamic Router {@link org.apache.camel.Endpoint} for the given endpoint URI. When it is initialized,
     * the endpoint gets the {@link DynamicRouterProcessor} of its channel from the supplied
     * {@link DynamicRouterComponent}, which creates it when the channel has none.
     *
     * @param uri                      the endpoint URI
     * @param component                the Dynamic Router {@link org.apache.camel.Component}
     * @param configuration            the {@link DynamicRouterConfiguration}
     * @param processorFactorySupplier creates the {@link DynamicRouterProcessor}
     * @param producerFactorySupplier  creates the {@link DynamicRouterProcessor}
     * @param recipientListSupplier    creates the {@link RecipientList}
     * @param filterService            the {@link DynamicRouterFilterService}
     */
    public DynamicRouterEndpoint(final String uri, final DynamicRouterComponent component,
                                 final DynamicRouterConfiguration configuration,
                                 final Supplier<DynamicRouterProcessorFactory> processorFactorySupplier,
                                 final Supplier<DynamicRouterProducerFactory> producerFactorySupplier,
                                 final BiFunction<CamelContext, Expression, RecipientList> recipientListSupplier,
                                 final DynamicRouterFilterService filterService) {
        super(uri, component);
        this.channel = configuration.getChannel();
        this.configuration = configuration;
        this.processorFactorySupplier = processorFactorySupplier;
        this.producerFactorySupplier = producerFactorySupplier;
        this.recipientListSupplier = recipientListSupplier;
        this.configuration.setChannel(channel);
        this.filterService = filterService;
        LOG.debug("Created Dynamic Router endpoint URI: {}", uri);
    }

    /**
     * Create the specialized endpoint for the Dynamic Router Control Channel.
     *
     * @param uri           the endpoint URI
     * @param component     the Dynamic Router {@link org.apache.camel.Component}
     * @param configuration the {@link DynamicRouterConfiguration}
     * @param filterService the {@link DynamicRouterFilterService}
     */
    public DynamicRouterEndpoint(final String uri, final DynamicRouterComponent component,
                                 final DynamicRouterConfiguration configuration,
                                 final DynamicRouterFilterService filterService) {
        super(uri, component);
        this.processorFactorySupplier = PROCESSOR_FACTORY_SUPPLIER;
        this.producerFactorySupplier = PRODUCER_FACTORY_SUPPLIER;
        this.recipientListSupplier = RECIPIENT_LIST_SUPPLIER;
        this.channel = configuration.getChannel();
        this.configuration = configuration;
        this.filterService = filterService;
        LOG.debug("Created Dynamic Router Control Channel endpoint URI: {}", uri);
    }

    @Override
    public boolean isRemote() {
        return false;
    }

    /**
     * Initialize the endpoint by getting the {@link DynamicRouterProcessor} of its channel from the component, which
     * creates it with the {@link #processorFactorySupplier} when the channel has none (see
     * {@link DynamicRouterComponent#getOrCreateRoutingProcessor}).
     *
     * @throws Exception if there is a problem getting the {@link DynamicRouterProcessor} instance through the
     *                   {@link #processorFactorySupplier}
     */
    @Override
    protected void doInit() throws Exception {
        super.doInit();
        processorReleased = false;
        getDynamicRouterComponent().getOrCreateRoutingProcessor(this, () -> processorFactorySupplier.get()
                .getInstance(getCamelContext(), configuration, filterService, recipientListSupplier));
    }

    /**
     * Marks the processor of the channel as released by this endpoint: an endpoint with another URI for the channel can
     * then replace it, such as when the route that used this endpoint is removed and the route is added again with
     * other options. An endpoint with the same URI uses the same processor again.
     */
    @Override
    protected void doStop() throws Exception {
        processorReleased = true;
        super.doStop();
    }

    /**
     * Whether this endpoint has been stopped, so that the processor of its channel can be replaced.
     */
    boolean isProcessorReleased() {
        return processorReleased;
    }

    /**
     * Calls the {@link DynamicRouterProducerFactory} to create a {@link DynamicRouterProducer} instance.
     *
     * @return a {@link DynamicRouterProducer} instance
     */
    @Override
    public Producer createProducer() {
        return producerFactorySupplier.get().getInstance(this, getDynamicRouterComponent(), configuration);
    }

    /**
     * This is a producer-only component.
     *
     * @param  processor not applicable to producer-only component
     * @return           not applicable to producer-only component
     */
    @Override
    public Consumer createConsumer(final Processor processor) {
        throw new IllegalStateException("Dynamic Router is a producer-only component");
    }

    /**
     * A convenience method that wraps the parent method and casts to the {@link DynamicRouterComponent} implementation.
     *
     * @return the {@link DynamicRouterComponent}
     */
    public DynamicRouterComponent getDynamicRouterComponent() {
        return (DynamicRouterComponent) getComponent();
    }

    /**
     * Gets the {@link DynamicRouterConfiguration}.
     *
     * @return the {@link DynamicRouterConfiguration}
     */
    public DynamicRouterConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Create a {@link DynamicRouterEndpoint} instance.
     */
    public static class DynamicRouterEndpointFactory {

        /**
         * Create the Dynamic Router {@link org.apache.camel.Endpoint} for the given endpoint URI. When it is
         * initialized, the endpoint gets the {@link DynamicRouterProcessor} of its channel from the supplied
         * {@link DynamicRouterComponent}, which creates it when the channel has none.
         *
         * @param  uri                      the endpoint URI
         * @param  component                the Dynamic Router {@link org.apache.camel.Component}
         * @param  configuration            the {@link DynamicRouterConfiguration}
         * @param  processorFactorySupplier creates the {@link DynamicRouterProcessor}
         * @param  producerFactorySupplier  creates the {@link DynamicRouterProcessor}
         * @param  filterService            the {@link DynamicRouterFilterService}
         * @return                          the {@link DynamicRouterEndpoint} for routing exchanges
         */
        public DynamicRouterEndpoint getInstance(
                final String uri,
                final DynamicRouterComponent component,
                final DynamicRouterConfiguration configuration,
                final Supplier<DynamicRouterProcessorFactory> processorFactorySupplier,
                final Supplier<DynamicRouterProducerFactory> producerFactorySupplier,
                final BiFunction<CamelContext, Expression, RecipientList> recipientListSupplier,
                final DynamicRouterFilterService filterService) {
            return new DynamicRouterEndpoint(
                    uri, component, configuration, processorFactorySupplier, producerFactorySupplier,
                    recipientListSupplier, filterService);
        }

        /**
         * Create the endpoint that routing participants use to send messages.
         *
         * @param  uri           the endpoint URI
         * @param  component     the Dynamic Router {@link org.apache.camel.Component}
         * @param  configuration the {@link DynamicRouterConfiguration}
         * @param  filterService the {@link DynamicRouterFilterService}
         * @return               the {@link DynamicRouterEndpoint} for control channel messages
         */
        public DynamicRouterEndpoint getInstance(
                final String uri,
                final DynamicRouterComponent component,
                final DynamicRouterConfiguration configuration,
                final DynamicRouterFilterService filterService) {
            return new DynamicRouterEndpoint(uri, component, configuration, filterService);
        }
    }
}
