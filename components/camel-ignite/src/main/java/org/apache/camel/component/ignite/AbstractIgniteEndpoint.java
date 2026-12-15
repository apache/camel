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
package org.apache.camel.component.ignite;

import org.apache.camel.Component;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.ignite.Ignite;

/**
 * Base class for all Ignite endpoints.
 */
public abstract class AbstractIgniteEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriParam(defaultValue = "true",
              description = "Whether the producer keeps the incoming message body when the Ignite operation has no"
                            + " result, such as a cache PUT, REMOVE or CLEAR, a queue PUT or CLEAR, a set CLEAR, a compute RUN"
                            + " or AFFINITY_RUN, or a messaging send. When false, the body is null after such an operation."
                            + " Not used by ignite-idgen and ignite-events.")
    private boolean propagateIncomingBodyIfNoReturnValue = true;

    @UriParam(description = "Whether a Collection in the body is one object, instead of several elements. By default a"
                            + " cache PUT of a Map without the CamelIgniteCacheKey header puts each of its entries, a cache GET or"
                            + " REMOVE of a Set works on each of its keys, a queue or set ADD, CONTAINS or REMOVE works on each"
                            + " element, and an UNORDERED messaging send sends each element as a message. When true, the"
                            + " Collection is stored, looked up or sent as one object. Not used by ignite-compute, ignite-idgen"
                            + " and ignite-events.")
    private boolean treatCollectionsAsCacheObjects;

    public AbstractIgniteEndpoint(String endpointUri, Component component) {
        super(endpointUri, component);
    }

    @Override
    public String getServiceUrl() {
        var a = ignite().cluster().localNode().addresses();
        if (!a.isEmpty()) {
            return a.iterator().next();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "ignite";
    }

    protected AbstractIgniteComponent igniteComponent() {
        return (AbstractIgniteComponent) getComponent();
    }

    protected Ignite ignite() {
        return igniteComponent().getIgnite();
    }

    public boolean isPropagateIncomingBodyIfNoReturnValue() {
        return propagateIncomingBodyIfNoReturnValue;
    }

    /**
     * Whether the producer keeps the incoming message body when the Ignite operation has no result, such as a cache
     * PUT, REMOVE or CLEAR, a queue PUT or CLEAR, a set CLEAR, a compute RUN or AFFINITY_RUN, or a messaging send. When
     * false, the body is null after such an operation. Not used by ignite-idgen and ignite-events.
     */
    public void setPropagateIncomingBodyIfNoReturnValue(boolean propagateIncomingBodyIfNoReturnValue) {
        this.propagateIncomingBodyIfNoReturnValue = propagateIncomingBodyIfNoReturnValue;
    }

    public boolean isTreatCollectionsAsCacheObjects() {
        return treatCollectionsAsCacheObjects;
    }

    /**
     * Whether a Collection in the body is one object, instead of several elements. By default a cache PUT of a Map
     * without the CamelIgniteCacheKey header puts each of its entries, a cache GET or REMOVE of a Set works on each of
     * its keys, a queue or set ADD, CONTAINS or REMOVE works on each element, and an UNORDERED messaging send sends
     * each element as a message. When true, the Collection is stored, looked up or sent as one object. Not used by
     * ignite-compute, ignite-idgen and ignite-events.
     */
    public void setTreatCollectionsAsCacheObjects(boolean treatCollectionsAsCacheObjects) {
        this.treatCollectionsAsCacheObjects = treatCollectionsAsCacheObjects;
    }

}
