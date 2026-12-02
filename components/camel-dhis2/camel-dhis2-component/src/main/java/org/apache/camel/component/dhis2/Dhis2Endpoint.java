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
package org.apache.camel.component.dhis2;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.dhis2.api.Dhis2Delete;
import org.apache.camel.component.dhis2.api.Dhis2Get;
import org.apache.camel.component.dhis2.api.Dhis2Post;
import org.apache.camel.component.dhis2.api.Dhis2Put;
import org.apache.camel.component.dhis2.api.Dhis2ResourceTables;
import org.apache.camel.component.dhis2.internal.Dhis2ApiCollection;
import org.apache.camel.component.dhis2.internal.Dhis2ApiName;
import org.apache.camel.component.dhis2.internal.Dhis2Constants;
import org.apache.camel.component.dhis2.internal.Dhis2PropertiesHelper;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.component.AbstractApiEndpoint;
import org.apache.camel.support.component.ApiMethod;
import org.apache.camel.support.component.ApiMethodPropertiesHelper;
import org.hisp.dhis.integration.sdk.api.Dhis2Client;

/**
 * Get, create, update and delete DHIS2 resources and generate the DHIS2 analytics tables through the DHIS2 Web API.
 */
@UriEndpoint(firstVersion = "4.0.0", scheme = "dhis2", title = "DHIS2", syntax = "dhis2:apiName/methodName",
             apiSyntax = "apiName/methodName", category = { Category.API },
             headersClass = Dhis2Constants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.STREAM,
                                   byOption = {
                                           @BodyType.When(option = "methodName", value = "collection",
                                                          carriers = Carrier.MAP),
                                           @BodyType.When(option = "apiName", value = "RESOURCE_TABLES",
                                                          carriers = Carrier.NULL) },
                                   description = "The return value of the method: one message per poll with the JSON"
                                                 + " response of get/resource as a stream; get/collection gives one"
                                                 + " message per item, a Dhis2Resource, which is a Map of the JSON fields"),
           producerIn = @BodyType(value = {
                   Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.MAP, Carrier.LIST, Carrier.POJO,
                   Carrier.NULL },
                                  byOption = {
                                          @BodyType.When(option = "apiName", value = "GET", carriers = Carrier.ANY),
                                          @BodyType.When(option = "apiName", value = "DELETE", carriers = Carrier.ANY),
                                          @BodyType.When(option = "apiName", value = "RESOURCE_TABLES",
                                                         carriers = Carrier.ANY) },
                                  description = "post and put send the body as the JSON resource of the request, also"
                                                + " without inBody: text, bytes, a stream or a file as the JSON it holds,"
                                                + " and a Map, a List or a POJO, such as a DHIS2 model class, serialized to"
                                                + " JSON by Jackson; no body sends none. delete sends a resource only when"
                                                + " given by inBody=resource or the CamelDhis2.resource header. get and"
                                                + " resourceTables do not use the body"),
           producerOut = @BodyType(value = Carrier.STREAM,
                                   byOption = {
                                           @BodyType.When(option = "methodName", value = "collection",
                                                          carriers = Carrier.ITERATOR),
                                           @BodyType.When(option = "apiName", value = "RESOURCE_TABLES",
                                                          carriers = Carrier.NULL) },
                                   description = "The JSON response of DHIS2 as a stream, such as the resource of"
                                                 + " get/resource or the import summary of post, put and delete: unmarshal"
                                                 + " it with json. get/collection gives an Iterator of Dhis2Resource, read"
                                                 + " once, which are Maps of the JSON fields that convertBodyTo turns into a"
                                                 + " class of org.hisp.dhis.api.model; resourceTables/analytics gives null"))
public class Dhis2Endpoint extends AbstractApiEndpoint<Dhis2ApiName, Dhis2Configuration> implements EndpointServiceLocation {

    @UriParam
    private final Dhis2Configuration configuration;

    private Object apiProxy;

    public Dhis2Endpoint(String uri, Dhis2Component component,
                         Dhis2ApiName apiName, String methodName, Dhis2Configuration endpointConfiguration) {
        super(uri, component, apiName, methodName, Dhis2ApiCollection.getCollection().getHelper(apiName),
              endpointConfiguration);
        this.configuration = endpointConfiguration;
    }

    public Producer createProducer() throws Exception {
        return new Dhis2Producer(this);
    }

    public Consumer createConsumer(Processor processor) throws Exception {
        // make sure inBody is not set for consumers
        if (inBody != null) {
            throw new IllegalArgumentException("Option inBody is not supported for consumer endpoint");
        }
        final Dhis2Consumer consumer = new Dhis2Consumer(this, processor);
        // also set consumer.* properties
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    protected ApiMethodPropertiesHelper<Dhis2Configuration> getPropertiesHelper() {
        return Dhis2PropertiesHelper.getHelper(getCamelContext());
    }

    @Override
    public String getServiceUrl() {
        return configuration.getBaseApiUrl();
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (configuration.getUsername() != null) {
            return Map.of("username", configuration.getUsername());
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "http";
    }

    protected String getThreadProfileName() {
        return Dhis2Constants.THREAD_PROFILE_NAME;
    }

    @Override
    protected void afterConfigureProperties() {
        Dhis2Client dhis2Client = this.getClient();
        switch (apiName) {
            case GET:
                apiProxy = new Dhis2Get(dhis2Client);
                break;
            case POST:
                apiProxy = new Dhis2Post(dhis2Client);
                break;
            case DELETE:
                apiProxy = new Dhis2Delete(dhis2Client);
                break;
            case PUT:
                apiProxy = new Dhis2Put(dhis2Client);
                break;
            case RESOURCE_TABLES:
                apiProxy = new Dhis2ResourceTables(dhis2Client);
                break;
            default:
                throw new IllegalArgumentException("Invalid API name " + apiName);
        }
    }

    @Override
    public Object getApiProxy(ApiMethod method, Map<String, Object> args) {
        return apiProxy;
    }

    protected Dhis2Client getClient() {
        return ((Dhis2Component) this.getComponent()).getClient(this.configuration);
    }
}
