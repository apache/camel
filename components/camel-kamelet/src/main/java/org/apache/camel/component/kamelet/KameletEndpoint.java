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
package org.apache.camel.component.kamelet;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.apache.camel.AfterPropertiesConfigured;
import org.apache.camel.AsyncCallback;
import org.apache.camel.CamelContext;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.PropertyConfigurer;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.ObjectHelper;

/**
 * Send messages to or consume messages from Kamelets, the route templates from which Camel creates a route for each
 * use.
 */
@UriEndpoint(firstVersion = "3.8.0", scheme = "kamelet", syntax = "kamelet:templateId/routeId", title = "Kamelet",
             lenientProperties = true, category = Category.CORE,
             headersClass = KameletConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.UNKNOWN,
                                   description = "The body the Kamelet sends, as its data types or its template say. In"
                                                 + " the template of a Kamelet, kamelet:source gives the body the caller"
                                                 + " sent"),
           producerIn = @BodyType(Carrier.ANY),
           producerOut = @BodyType(value = Carrier.UNKNOWN, description = "The body the template of the Kamelet ends with"))
public class KameletEndpoint extends DefaultEndpoint implements AfterPropertiesConfigured {
    private final String key;
    private final Map<String, Object> kameletProperties;

    @Metadata(required = true)
    @UriPath(description = "The name of the Kamelet, which is the id of its route template, such as timer-source. Inside"
                           + " the template of a Kamelet, kamelet:source is the endpoint its route consumes from (the"
                           + " message sent to the Kamelet), and kamelet:sink the endpoint it hands its result to")
    private final String templateId;
    @Metadata(label = "advanced")
    @UriPath(description = "The id of the route that is created from the Kamelet for this endpoint. It also selects the"
                           + " properties for this use of the Kamelet only: for kamelet:timer-source/fast, the property"
                           + " camel.kamelet.timer-source.fast.period, the environment variable"
                           + " CAMEL_KAMELET_TIMER_SOURCE_FAST_PERIOD and the routeProperties of the component with the key"
                           + " fast. Endpoints with the same route id use one route",
             defaultValueNote = "The ID will be auto-generated if not provided")
    private final String routeId;
    @Metadata(label = "advanced")
    @UriParam(description = "Where to load this Kamelet from, instead of the location of the component. It is read only"
                            + " when the CamelContext has no route template with the name of the Kamelet yet. A location"
                            + " with a file extension is loaded as that file, for example"
                            + " file:/etc/camel/my-source.kamelet.yaml; other locations are directories with a file named"
                            + " after the Kamelet, such as timer-source.kamelet.yaml. Uses the resource syntax (classpath:, file:, http: and so on,"
                            + " classpath when there is no scheme), without wildcards. Several locations can be separated by"
                            + " comma, and the first that exists is used")
    private String location;

    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer waits, up to the timeout, for the consumer of the Kamelet endpoint when"
                            + " it has none, such as while the route that consumes from it is not started yet, or is"
                            + " suspended or stopped. When false, or when the timeout passes, failIfNoConsumers decides"
                            + " what happens to the message")
    private boolean block = true;
    @UriParam(label = "producer,advanced", defaultValue = "30000",
              description = "The time in milliseconds the producer waits for a consumer when block is enabled. A value of 0"
                            + " or less does not wait")
    private long timeout = 30000L;
    @UriParam(label = "producer,advanced", defaultValue = "true",
              description = "Whether the producer fails the exchange with a KameletConsumerNotAvailableException when the"
                            + " Kamelet endpoint has no active consumer (after waiting, when block is enabled). When false,"
                            + " the message is not sent, and the exchange continues unchanged")
    private boolean failIfNoConsumers = true;
    @UriParam(label = "advanced",
              description = "Whether the route of the Kamelet runs without an error handler. By default the route of"
                            + " the Kamelet uses a copy of the error handler (and the route configuration) of the route"
                            + " that uses the Kamelet, so its redeliveries and dead letter channel apply inside the Kamelet"
                            + " as well; it has no error handler when the step that uses the Kamelet is not wrapped in an"
                            + " error handler, or when that route is itself the route of a Kamelet. When true, an exception"
                            + " in a source Kamelet is handled by the consumer of the Kamelet route (most consumers log it),"
                            + " and an exception in a sink or action Kamelet fails the exchange, which returns to the"
                            + " calling route")
    private boolean noErrorHandler;
    @UriParam(label = "advanced", defaultValue = "false",
              description = "Whether the URI parameters that are neither properties of the Kamelet nor options of this"
                            + " endpoint are also appended to the endpoint the Kamelet wraps, overriding the same option in"
                            + " its URI: the endpoint the route of a source Kamelet consumes from, or the one top-level"
                            + " to() endpoint of a sink or action Kamelet. Creating the route fails when a sink or action"
                            + " Kamelet has no such endpoint or several, or uses toD, enrich or pollEnrich")
    private boolean advancedOptions;

    public KameletEndpoint(String uri,
                           KameletComponent component,
                           String templateId,
                           String routeId) {

        super(uri, component);

        ObjectHelper.notNull(templateId, "template id");
        ObjectHelper.notNull(routeId, "route id");

        this.templateId = templateId;
        this.routeId = routeId;
        this.key = templateId + "/" + routeId;
        this.kameletProperties = new HashMap<>();
    }

    public boolean isAdvancedOptions() {
        return advancedOptions;
    }

    /**
     * Whether the URI parameters that are neither properties of the Kamelet nor options of this endpoint are also
     * appended to the endpoint the Kamelet wraps, overriding the same option in its URI: the endpoint the route of a
     * source Kamelet consumes from, or the one top-level to() endpoint of a sink or action Kamelet. Creating the route
     * fails when a sink or action Kamelet has no such endpoint or several, or uses toD, enrich or pollEnrich
     */
    public void setAdvancedOptions(boolean advancedOptions) {
        this.advancedOptions = advancedOptions;
    }

    public boolean isNoErrorHandler() {
        return noErrorHandler;
    }

    /**
     * Whether the route of the Kamelet runs without an error handler. By default the route of the Kamelet uses a copy
     * of the error handler (and the route configuration) of the route that uses the Kamelet, so its redeliveries and
     * dead letter channel apply inside the Kamelet as well; it has no error handler when the step that uses the Kamelet
     * is not wrapped in an error handler, or when that route is itself the route of a Kamelet. When true, an exception
     * in a source Kamelet is handled by the consumer of the Kamelet route (most consumers log it), and an exception in
     * a sink or action Kamelet fails the exchange, which returns to the calling route
     */
    public void setNoErrorHandler(boolean noErrorHandler) {
        this.noErrorHandler = noErrorHandler;
    }

    public boolean isBlock() {
        return block;
    }

    /**
     * Whether the producer waits, up to the timeout, for the consumer of the Kamelet endpoint when it has none, such as
     * while the route that consumes from it is not started yet, or is suspended or stopped. When false, or when the
     * timeout passes, failIfNoConsumers decides what happens to the message
     */
    public void setBlock(boolean block) {
        this.block = block;
    }

    public long getTimeout() {
        return timeout;
    }

    /**
     * The time in milliseconds the producer waits for a consumer when block is enabled. A value of 0 or less does not
     * wait
     */
    public void setTimeout(long timeout) {
        this.timeout = timeout;
    }

    public boolean isFailIfNoConsumers() {
        return failIfNoConsumers;
    }

    /**
     * Whether the producer fails the exchange with a KameletConsumerNotAvailableException when the Kamelet endpoint has
     * no active consumer (after waiting, when block is enabled). When false, the message is not sent, and the exchange
     * continues unchanged
     */
    public void setFailIfNoConsumers(boolean failIfNoConsumers) {
        this.failIfNoConsumers = failIfNoConsumers;
    }

    @Override
    public KameletComponent getComponent() {
        return (KameletComponent) super.getComponent();
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }

    @Override
    public boolean isSingleton() {
        return true;
    }

    public String getTemplateId() {
        return templateId;
    }

    public String getRouteId() {
        return routeId;
    }

    public String getLocation() {
        return location;
    }

    /**
     * Where to load this Kamelet from, instead of the location of the component. It is read only when the CamelContext
     * has no route template with the name of the Kamelet yet. A location with a file extension is loaded as that file,
     * for example file:/etc/camel/my-source.kamelet.yaml; other locations are directories with a file named after the
     * Kamelet, such as timer-source.kamelet.yaml. Uses the resource syntax (classpath:, file:, http: and so on,
     * classpath when there is no scheme), without wildcards. Several locations can be separated by comma, and the first
     * that exists is used
     */
    public void setLocation(String location) {
        this.location = location;
    }

    public Map<String, Object> getKameletProperties() {
        return Collections.unmodifiableMap(kameletProperties);
    }

    /**
     * Custom properties for kamelet
     */
    public void setKameletProperties(Map<String, Object> kameletProperties) {
        if (kameletProperties != null) {
            this.kameletProperties.clear();
            this.kameletProperties.putAll(kameletProperties);
        }
    }

    /**
     * The callback the producer calls when the Kamelet is done with the exchange, and the calling route continues. The
     * default is the given callback. An endpoint that removes the route it created when it is shut down uses it to know
     * the exchange whose call is completing when it is shut down (as toD does inside this callback).
     */
    AsyncCallback completingCallback(Exchange exchange, AsyncCallback callback) {
        return callback;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new KameletProducer(this, key);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer answer = new KameletConsumer(this, processor, key);
        configureConsumer(answer);
        return answer;
    }

    @Override
    public void afterPropertiesConfigured(CamelContext camelContext) {
        kameletProperties.put(Kamelet.BRIDGE_ERROR_HANDLER, isBridgeErrorHandler());
    }

    @Override
    public void setProperties(Object bean, Map<String, Object> parameters) {
        if (parameters == null || parameters.isEmpty()) {
            return;
        }

        PropertyConfigurer configurer = null;
        if (bean instanceof KameletEndpoint) {
            configurer = getComponent().getEndpointPropertyConfigurer();
        }
        PropertyBindingSupport.build().withConfigurer(configurer).withIgnoreCase(true)
                .withOptional(isLenientProperties())
                .withReflection(false) // avoid reflection as additional parameters are for the actual kamelet and not this endpoint
                .bind(getCamelContext(), bean, parameters);
    }
}
