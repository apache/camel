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
package org.apache.camel.component.ignite.set;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.ignite.AbstractIgniteEndpoint;
import org.apache.camel.component.ignite.IgniteConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.PropertyBindingSupport;
import org.apache.camel.util.PropertiesHelper;
import org.apache.ignite.configuration.CollectionConfiguration;

import static org.apache.camel.component.ignite.IgniteConstants.SCHEME_SET;

/**
 * Add, remove and inspect the elements of a distributed Ignite set.
 *
 * This endpoint only supports producers.
 */
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_SET, title = "Ignite Sets", syntax = "ignite-set:name",
             category = { Category.CACHE, Category.CLUSTERING }, producerOnly = true, headersClass = IgniteConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "ADD, CONTAINS, REMOVE and RETAIN_ALL use the body as the element, and a"
                                                + " Collection as several elements unless treatCollectionsAsCacheObjects=true; no"
                                                + " body fails them. SIZE, ITERATOR, ARRAY and CLEAR do not use the body. The"
                                                + " operation is the operation option or the CamelIgniteSetsOperation header;"
                                                + " with neither the producer fails"),
           producerOut = @BodyType(value = { Carrier.VALUE, Carrier.ITERATOR, Carrier.LIST, Carrier.UNCHANGED },
                                   dependsOn = "propagateIncomingBodyIfNoReturnValue",
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "ADD", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "CONTAINS", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "REMOVE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "RETAIN_ALL",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean"),
                                           @BodyType.When(option = "operation", value = "SIZE", carriers = Carrier.VALUE,
                                                          javaType = "java.lang.Integer"),
                                           @BodyType.When(option = "operation", value = "ITERATOR",
                                                          carriers = Carrier.ITERATOR),
                                           @BodyType.When(option = "operation", value = "ARRAY", carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "CLEAR",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "true or false for ADD, CONTAINS, REMOVE and RETAIN_ALL (whether the set"
                                                 + " changed, or holds the element), the number of elements for SIZE, an"
                                                 + " Iterator for ITERATOR and an Object array for ARRAY. CLEAR leaves the"
                                                 + " body"))
public class IgniteSetEndpoint extends AbstractIgniteEndpoint {

    @UriPath
    @Metadata(required = true,
              description = "The name of the IgniteSet. It is created with configuration when it does not exist.")
    private String name;

    @UriParam(label = "producer",
              description = "The CollectionConfiguration of the set when this endpoint creates it, such as the cache"
                            + " mode, backups and collocation. Its properties can also be set with"
                            + " configuration.xyz=123 options, such as configuration.backups=1. Ignored when the set"
                            + " exists.")
    private CollectionConfiguration configuration = new CollectionConfiguration();

    @UriParam(label = "producer",
              description = "The set operation to invoke. The CamelIgniteSetsOperation header overrides it; with"
                            + " neither, the producer fails.")
    private IgniteSetOperation operation;

    public IgniteSetEndpoint(String endpointUri, String remaining, Map<String, Object> parameters,
                             IgniteSetComponent igniteComponent) {
        super(endpointUri, igniteComponent);
        name = remaining;

        // Set the configuration values.
        if (!parameters.containsKey("configuration")) {
            Map<String, Object> configProps = PropertiesHelper.extractProperties(parameters, "config.");
            PropertyBindingSupport.bindProperties(this.getCamelContext(), parameters, configProps);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        return new IgniteSetProducer(this, ignite().set(name, configuration));
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("The Ignite Sets endpoint doesn't support consumers.");
    }

    public String getName() {
        return name;
    }

    /**
     * The name of the IgniteSet. It is created with configuration when it does not exist.
     */
    public void setName(String name) {
        this.name = name;
    }

    public CollectionConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The CollectionConfiguration of the set when this endpoint creates it, such as the cache mode, backups and
     * collocation. Its properties can also be set with configuration.xyz=123 options, such as configuration.backups=1.
     * Ignored when the set exists.
     */
    public void setConfiguration(CollectionConfiguration configuration) {
        this.configuration = configuration;
    }

    public IgniteSetOperation getOperation() {
        return operation;
    }

    /**
     * The set operation to invoke. The CamelIgniteSetsOperation header overrides it; with neither, the producer fails.
     */
    public void setOperation(IgniteSetOperation operation) {
        this.operation = operation;
    }

}
