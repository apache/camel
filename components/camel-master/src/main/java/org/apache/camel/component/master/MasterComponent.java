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
package org.apache.camel.component.master;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.cluster.CamelClusterService;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.cluster.ClusterServiceHelper;
import org.apache.camel.support.cluster.ClusterServiceSelectors;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.StringHelper;

/**
 * The master camel component provides a way to ensures that only a single endpoint in a cluster is active at any point
 * in time with automatic failover if the JVM dies or the leadership is lot for any reason.
 * <p>
 * This feature is useful if you need to consume from a backend that does not support concurrent consumption.
 */
@Component("master")
public class MasterComponent extends DefaultComponent {

    @Metadata(label = "advanced",
              description = "The CamelClusterService that elects the leader of each namespace. When not set, it is looked up"
                            + " among the services of the CamelContext with the serviceSelector, and the component fails"
                            + " to start when none is found.")
    private CamelClusterService service;
    @Metadata(label = "advanced",
              description = "The selector that picks the CamelClusterService among the services of the CamelContext, when"
                            + " the service option is not set. The default selector only picks a cluster service when"
                            + " exactly one is present: with more than one it logs a WARN and picks none. Other selectors,"
                            + " such as by order, type or attribute, are in ClusterServiceSelectors.")
    private CamelClusterService.Selector serviceSelector;
    @Metadata(label = "advanced",
              description = "The delay in millis between two attempts to start the consumer of the delegate endpoint after"
                            + " this node takes the leadership of the namespace. The first attempt is made 1 second after"
                            + " the leadership is taken. Must be greater than 0. The default is 5000.")
    private long backOffDelay = 5000;
    @Metadata(label = "advanced",
              description = "The number of attempts (the first one included) to start the consumer of the delegate endpoint"
                            + " after this node takes the leadership of the namespace. When they are all used up, the node"
                            + " keeps the leadership but consumes nothing until the leadership changes again. Use 0 or a"
                            + " negative number to retry for as long as the node is the leader. The default is 10.")
    private int backOffMaxAttempts = 10;

    public MasterComponent() {
        this(null);
    }

    public MasterComponent(CamelContext context) {
        super(context);
        this.serviceSelector = ClusterServiceSelectors.DEFAULT_SELECTOR;
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> params) throws Exception {
        // we are registering a regular endpoint
        String namespace = StringHelper.before(remaining, ":");
        String delegateUri = StringHelper.after(remaining, ":");

        if (ObjectHelper.isEmpty(namespace) || ObjectHelper.isEmpty(delegateUri)) {
            throw new IllegalArgumentException("Wrong uri syntax : master:namespace:uri, got " + remaining);
        }

        // we need to apply the params here
        if (params != null && params.size() > 0) {
            delegateUri = delegateUri + "?" + uri.substring(uri.indexOf('?') + 1);
        }

        return new MasterEndpoint(
                uri,
                this,
                service,
                namespace,
                delegateUri);
    }

    @Override
    public boolean useRawUri() {
        // disable URI encoding at master endpoint level to avoid encoding URI twice
        return true;
    }

    public CamelClusterService getService() {
        return service;
    }

    /**
     * The CamelClusterService that elects the leader of each namespace. When not set, it is looked up among the
     * services of the CamelContext with the serviceSelector, and the component fails to start when none is found.
     */
    public void setService(CamelClusterService service) {
        this.service = service;
    }

    public CamelClusterService.Selector getServiceSelector() {
        return serviceSelector;
    }

    /**
     * The selector that picks the CamelClusterService among the services of the CamelContext, when the service option
     * is not set. The default selector only picks a cluster service when exactly one is present: with more than one it
     * logs a WARN and picks none. Other selectors, such as by order, type or attribute, are in ClusterServiceSelectors.
     */
    public void setServiceSelector(CamelClusterService.Selector serviceSelector) {
        this.serviceSelector = serviceSelector;
    }

    public long getBackOffDelay() {
        return backOffDelay;
    }

    /**
     * The delay in millis between two attempts to start the consumer of the delegate endpoint after this node takes the
     * leadership of the namespace. The first attempt is made 1 second after the leadership is taken. Must be greater
     * than 0. The default is 5000.
     */
    public void setBackOffDelay(long backOffDelay) {
        this.backOffDelay = backOffDelay;
    }

    public int getBackOffMaxAttempts() {
        return backOffMaxAttempts;
    }

    /**
     * The number of attempts (the first one included) to start the consumer of the delegate endpoint after this node
     * takes the leadership of the namespace. When they are all used up, the node keeps the leadership but consumes
     * nothing until the leadership changes again. Use 0 or a negative number to retry for as long as the node is the
     * leader. The default is 10.
     */
    public void setBackOffMaxAttempts(int backOffMaxAttempts) {
        this.backOffMaxAttempts = backOffMaxAttempts;
    }

    @Override
    protected void doInit() throws Exception {
        CamelContext context = getCamelContext();
        ObjectHelper.notNull(context, "Camel Context");

        if (service == null) {
            service = ClusterServiceHelper.lookupService(context, serviceSelector).orElseThrow(
                    () -> new IllegalStateException("No cluster service found"));
        }
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // validated on start, as the component is initialized as soon as it is looked up, before it is configured.
        // A delay of 0 or less is rejected by the scheduler when the leadership is taken, and the node would then keep
        // the leadership without ever starting the consumer of the delegate endpoint
        if (backOffDelay <= 0) {
            throw new IllegalArgumentException(
                    "The backOffDelay option of the master component must be greater than 0, was: " + backOffDelay);
        }
    }
}
