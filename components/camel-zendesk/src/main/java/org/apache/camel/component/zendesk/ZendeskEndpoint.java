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
package org.apache.camel.component.zendesk;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.zendesk.internal.ZendeskApiCollection;
import org.apache.camel.component.zendesk.internal.ZendeskApiName;
import org.apache.camel.component.zendesk.internal.ZendeskConstants;
import org.apache.camel.component.zendesk.internal.ZendeskHelper;
import org.apache.camel.component.zendesk.internal.ZendeskPropertiesHelper;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.component.AbstractApiEndpoint;
import org.apache.camel.support.component.ApiMethod;
import org.apache.camel.support.component.ApiMethodPropertiesHelper;
import org.apache.camel.util.IOHelper;
import org.apache.camel.util.ObjectHelper;
import org.zendesk.client.v2.Zendesk;

/**
 * Manage tickets, users, organizations and other resources of Zendesk Support through the Zendesk REST API.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "zendesk", title = "Zendesk", syntax = "zendesk:methodName",
             apiSyntax = "methodName",
             consumerPrefix = "consumer", category = { Category.CLOUD, Category.API, Category.SAAS },
             headersClass = ZendeskConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.POJO, Carrier.MAP },
                                   description = "One message per poll with the return value of the method: a Zendesk"
                                                 + " model object, such as the Ticket of getTicket. An Iterable or a List,"
                                                 + " such as the tickets of getTickets, is split into one message per"
                                                 + " element, and all its pages are read. getIncrementalTicketsResult gives"
                                                 + " a Map"),
           producerIn = @BodyType(value = Carrier.ANY, dependsOn = "inBody",
                                  description = "The body is used only when inBody names a parameter of the method, and"
                                                + " must then be of the type of that parameter: a Zendesk model object such"
                                                + " as a Ticket for ticket of createTicket, a Long for id, or a byte[] for"
                                                + " content of createUpload. JSON text or a Map is not turned into a model"
                                                + " object: build it first. Without inBody the arguments come from the"
                                                + " options and the CamelZendesk. headers"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.ITERATOR, Carrier.LIST, Carrier.MAP, Carrier.NULL },
                                   description = "The return value of the method: a Zendesk model object, such as the"
                                                 + " Ticket of getTicket and createTicket; an Iterable for the methods that"
                                                 + " list, such as getTickets, which reads the pages from Zendesk while it is"
                                                 + " iterated, with split for example; a List for some, such as the tags of"
                                                 + " addTagToTicket; a ListenableFuture for the Async methods; a Map for"
                                                 + " getIncrementalTicketsResult; null for the methods without a result,"
                                                 + " such as deleteTicket"))
public class ZendeskEndpoint extends AbstractApiEndpoint<ZendeskApiName, ZendeskConfiguration>
        implements EndpointServiceLocation {

    @UriParam
    private ZendeskConfiguration configuration;

    private Zendesk apiProxy;
    private boolean ownedApiProxy = true;

    public ZendeskEndpoint(String uri, ZendeskComponent component, ZendeskApiName apiName, String methodName,
                           ZendeskConfiguration endpointConfiguration) {
        super(uri, component, apiName, methodName, ZendeskApiCollection.getCollection().getHelper(apiName),
              endpointConfiguration);
        this.configuration = endpointConfiguration;
    }

    @Override
    public String getServiceUrl() {
        return configuration.getServerUrl();
    }

    @Override
    public String getServiceProtocol() {
        return "rest";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (configuration.getUsername() != null) {
            return Map.of("username", configuration.getUsername());
        }
        return null;
    }

    @Override
    public ZendeskComponent getComponent() {
        return (ZendeskComponent) super.getComponent();
    }

    @Override
    public Producer createProducer() throws Exception {
        return new ZendeskProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        // make sure inBody is not set for consumers
        if (inBody != null) {
            throw new IllegalArgumentException("Option inBody is not supported for consumer endpoint");
        }
        final ZendeskConsumer consumer = new ZendeskConsumer(this, processor);
        // also set consumer.* properties
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        // verify configuration is valid
        getZendesk();
    }

    @Override
    public void doStop() throws Exception {
        if (ownedApiProxy) {
            IOHelper.close(apiProxy);
        }
        super.doStop();
    }

    @Override
    protected ApiMethodPropertiesHelper<ZendeskConfiguration> getPropertiesHelper() {
        return ZendeskPropertiesHelper.getHelper(getCamelContext());
    }

    @Override
    protected String getThreadProfileName() {
        return ZendeskConstants.THREAD_PROFILE_NAME;
    }

    @Override
    protected void afterConfigureProperties() {
    }

    @Override
    public Object getApiProxy(ApiMethod method, Map<String, Object> args) {
        return getZendesk();
    }

    private Zendesk getZendesk() {
        if (apiProxy == null) {
            Zendesk shared = getComponent().getZendesk();
            if (shared != null && hasMatchingConnectionSettings()) {
                apiProxy = shared;
                ownedApiProxy = false;
            } else {
                apiProxy = ZendeskHelper.create(getConfiguration());
                ownedApiProxy = true;
            }
        }
        return apiProxy;
    }

    /**
     * Returns {@code true} when the endpoint's connection settings (serverUrl, username, password, token, oauthToken)
     * match those of the component, so the component's shared Zendesk client can be reused instead of creating a new
     * one per endpoint.
     * <p>
     * The comparison intentionally excludes {@code methodName} because that selects the API operation and does not
     * affect client identity.
     */
    private boolean hasMatchingConnectionSettings() {
        ZendeskComponent comp = getComponent();
        ZendeskConfiguration cfg = getConfiguration();
        return ObjectHelper.equal(cfg.getServerUrl(), comp.getServerUrl())
                && ObjectHelper.equal(cfg.getUsername(), comp.getUsername())
                && ObjectHelper.equal(cfg.getPassword(), comp.getPassword())
                && ObjectHelper.equal(cfg.getToken(), comp.getToken())
                && ObjectHelper.equal(cfg.getOauthToken(), comp.getOauthToken());
    }

}
