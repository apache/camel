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

import java.io.InputStream;
import java.net.URL;

import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultComponent;
import org.apache.ignite.Ignite;
import org.apache.ignite.Ignition;
import org.apache.ignite.configuration.IgniteConfiguration;

/**
 * This is a base class of camel-ignite components which correspond to following Apache Ignite functions:
 * <ul>
 * <li>{@link org.apache.camel.component.ignite.cache.IgniteCacheComponent}: Cache operations.</li>
 * <li>{@link org.apache.camel.component.ignite.compute.IgniteComputeComponent}: Cluster computation.</li>
 * <li>{@link org.apache.camel.component.ignite.messaging.IgniteMessagingComponent}: Messaging.</li>
 * <li>{@link org.apache.camel.component.ignite.events.IgniteEventsComponent}: Eventing.</li>
 * <li>{@link org.apache.camel.component.ignite.idgen.IgniteIdGenComponent}: Id Generation.</li>
 * <li>{@link org.apache.camel.component.ignite.set.IgniteSetComponent}: Set operations.</li>
 * <li>{@link org.apache.camel.component.ignite.queue.IgniteQueueComponent}: Queue operations.</li>
 * </ul>
 */
public abstract class AbstractIgniteComponent extends DefaultComponent {

    /**
     * Modes of managing the underlying {@link Ignite} instance.
     */
    public enum IgniteLifecycleMode {
        USER_MANAGED,
        COMPONENT_MANAGED
    }

    private IgniteLifecycleMode lifecycleMode = IgniteLifecycleMode.COMPONENT_MANAGED;

    @Metadata(description = "An IgniteConfiguration to start a new Ignite node with (Ignition.start), used when neither"
                            + " ignite nor configurationResource is set. The component stops the node when it stops.")
    private IgniteConfiguration igniteConfiguration;
    @Metadata(description = "A Spring XML configuration of Ignite to start a new Ignite node with (Ignition.start): a URL,"
                            + " an InputStream, or a String with the path or URL of the file. It takes precedence over"
                            + " igniteConfiguration, and is ignored when ignite is set. The component stops the node when it"
                            + " stops.")
    private Object configurationResource;
    @Metadata(description = "An existing Ignite instance to use, instead of starting a new Ignite node. The component"
                            + " neither starts nor stops it, and ignores configurationResource and igniteConfiguration.")
    private Ignite ignite;

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        if (lifecycleMode == IgniteLifecycleMode.USER_MANAGED) {
            return;
        }

        // Try to load the configuration from the resource.
        if (configurationResource != null) {
            if (configurationResource instanceof URL) {
                ignite = Ignition.start((URL) configurationResource);
            } else if (configurationResource instanceof InputStream) {
                ignite = Ignition.start((InputStream) configurationResource);
            } else if (configurationResource instanceof String) {
                ignite = Ignition.start((String) configurationResource);
            } else {
                throw new IllegalStateException(
                        "An unsupported configuration resource was provided to the Ignite component. "
                                                + "Supported types are: URL, InputStream, String.");
            }
        } else if (igniteConfiguration != null) {
            ignite = Ignition.start(igniteConfiguration);
        } else {
            throw new IllegalStateException(
                    "No configuration resource or IgniteConfiguration was provided to the Ignite component.");
        }
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();

        if (lifecycleMode == IgniteLifecycleMode.USER_MANAGED) {
            return;
        }

        if (ignite != null) {
            ignite.close();
        }
    }

    public Ignite getIgnite() {
        return ignite;
    }

    /**
     * An existing Ignite instance to use, instead of starting a new Ignite node. The component neither starts nor stops
     * it, and ignores configurationResource and igniteConfiguration.
     */
    public void setIgnite(Ignite ignite) {
        this.ignite = ignite;
        lifecycleMode = IgniteLifecycleMode.USER_MANAGED;
    }

    public Object getConfigurationResource() {
        return configurationResource;
    }

    /**
     * A Spring XML configuration of Ignite to start a new Ignite node with (Ignition.start): a URL, an InputStream, or
     * a String with the path or URL of the file. It takes precedence over igniteConfiguration, and is ignored when
     * ignite is set. The component stops the node when it stops.
     */
    public void setConfigurationResource(Object configurationResource) {
        this.configurationResource = configurationResource;
    }

    public IgniteConfiguration getIgniteConfiguration() {
        return igniteConfiguration;
    }

    /**
     * An IgniteConfiguration to start a new Ignite node with (Ignition.start), used when neither ignite nor
     * configurationResource is set. The component stops the node when it stops.
     */
    public void setIgniteConfiguration(IgniteConfiguration igniteConfiguration) {
        this.igniteConfiguration = igniteConfiguration;
    }

}
