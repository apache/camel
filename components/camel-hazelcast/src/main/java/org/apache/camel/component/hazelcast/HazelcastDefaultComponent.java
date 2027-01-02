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
package org.apache.camel.component.hazelcast;

import java.io.InputStream;
import java.io.ObjectInputFilter;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.hazelcast.client.HazelcastClient;
import com.hazelcast.client.config.ClientConfig;
import com.hazelcast.client.config.XmlClientConfigBuilder;
import com.hazelcast.config.Config;
import com.hazelcast.config.SerializationConfig;
import com.hazelcast.config.XmlConfigBuilder;
import com.hazelcast.core.Hazelcast;
import com.hazelcast.core.HazelcastInstance;
import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.ResourceHelper;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.component.hazelcast.HazelcastConstants.HAZELCAST_CONFIGU_PARAM;
import static org.apache.camel.component.hazelcast.HazelcastConstants.HAZELCAST_CONFIGU_URI_PARAM;
import static org.apache.camel.component.hazelcast.HazelcastConstants.HAZELCAST_INSTANCE_NAME_PARAM;
import static org.apache.camel.component.hazelcast.HazelcastConstants.HAZELCAST_INSTANCE_PARAM;

public abstract class HazelcastDefaultComponent extends DefaultComponent {
    private static final Logger LOGGER = LoggerFactory.getLogger(HazelcastDefaultComponent.class);

    private final Set<HazelcastInstance> customHazelcastInstances;
    @Metadata(label = "advanced",
              description = "The Hazelcast instance that the endpoints of this component use when they set none of"
                            + " hazelcastInstance, hazelcastInstanceName, hazelcastConfig and hazelcastConfigUri."
                            + " Without it, Camel starts a Hazelcast instance for each such endpoint, with the"
                            + " configuration that Hazelcast finds itself (a hazelcast.xml file, or hazelcast-client.xml"
                            + " in client mode, or else the Hazelcast defaults), and shuts it down when the component"
                            + " stops.")
    private HazelcastInstance hazelcastInstance;
    @Metadata(label = "advanced", defaultValue = "" + HazelcastConstants.HAZELCAST_NODE_MODE,
              description = "Whether the endpoints start or look up a Hazelcast member (node) or a Hazelcast client"
                            + " (client): in client mode hazelcastInstanceName names a client, and hazelcastConfigUri and"
                            + " hazelcastConfig give a client configuration. Any value other than node means client.")
    private String hazelcastMode = HazelcastConstants.HAZELCAST_NODE_MODE;

    protected HazelcastDefaultComponent() {
        this.customHazelcastInstances = new LinkedHashSet<>();
    }

    protected HazelcastDefaultComponent(final CamelContext context) {
        super(context);
        this.customHazelcastInstances = new LinkedHashSet<>();
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        // use the given hazelcast Instance or create one if not given
        HazelcastInstance hzInstance;
        if (ObjectHelper.equal(getHazelcastMode(), HazelcastConstants.HAZELCAST_NODE_MODE)) {
            hzInstance = getOrCreateHzInstance(getCamelContext(), parameters);
        } else {
            hzInstance = getOrCreateHzClientInstance(getCamelContext(), parameters);
        }

        String defaultOperation
                = getAndRemoveOrResolveReferenceParameter(parameters, HazelcastConstants.OPERATION_PARAM, String.class);
        if (defaultOperation == null) {
            defaultOperation = getAndRemoveOrResolveReferenceParameter(parameters, "defaultOperation", String.class);
        }

        HazelcastDefaultEndpoint endpoint = doCreateEndpoint(uri, remaining, parameters, hzInstance);
        if (defaultOperation != null) {
            endpoint.setDefaultOperation(HazelcastOperation.getHazelcastOperation(defaultOperation));
        }

        setProperties(endpoint, parameters);

        return endpoint;
    }

    protected abstract HazelcastDefaultEndpoint doCreateEndpoint(
            String uri, String remaining, Map<String, Object> parameters, HazelcastInstance hzInstance)
            throws Exception;

    @Override
    public void doStart() throws Exception {
        super.doStart();
    }

    @Override
    public void doStop() throws Exception {
        for (HazelcastInstance hazelcastInstance : customHazelcastInstances) {
            hazelcastInstance.getLifecycleService().shutdown();
        }

        customHazelcastInstances.clear();

        super.doStop();
    }

    public HazelcastInstance getHazelcastInstance() {
        return hazelcastInstance;
    }

    /**
     * The Hazelcast instance that the endpoints of this component use when they set none of hazelcastInstance,
     * hazelcastInstanceName, hazelcastConfig and hazelcastConfigUri. Without it, Camel starts a Hazelcast instance for
     * each such endpoint, with the configuration that Hazelcast finds itself (a hazelcast.xml file, or
     * hazelcast-client.xml in client mode, or else the Hazelcast defaults), and shuts it down when the component stops.
     */
    public void setHazelcastInstance(HazelcastInstance hazelcastInstance) {
        this.hazelcastInstance = hazelcastInstance;
    }

    public String getHazelcastMode() {
        return hazelcastMode;
    }

    /**
     * Whether the endpoints start or look up a Hazelcast member (node) or a Hazelcast client (client): in client mode
     * hazelcastInstanceName names a client, and hazelcastConfigUri and hazelcastConfig give a client configuration. Any
     * value other than node means client.
     */
    public void setHazelcastMode(String hazelcastMode) {
        this.hazelcastMode = hazelcastMode;
    }

    protected HazelcastInstance getOrCreateHzInstance(CamelContext context, Map<String, Object> parameters) throws Exception {
        HazelcastInstance hzInstance = null;
        Config config = null;
        boolean userConfig = false;

        // Query param named 'hazelcastInstance' (if exists) overrides the instance that was set
        hzInstance = resolveAndRemoveReferenceParameter(parameters, HAZELCAST_INSTANCE_PARAM, HazelcastInstance.class);

        // Check if an already created instance is given then just get instance by its name.
        String instanceName = (String) parameters.get(HAZELCAST_INSTANCE_NAME_PARAM);
        if (hzInstance == null && ObjectHelper.isNotEmpty(instanceName)) {
            hzInstance = Hazelcast.getHazelcastInstanceByName(instanceName);
        }

        // If instance neither supplied nor found by name, try to lookup its config
        // as reference or as xml configuration file.
        if (hzInstance == null) {
            config = resolveAndRemoveReferenceParameter(parameters, HAZELCAST_CONFIGU_PARAM, Config.class);
            if (config == null) {
                String configUri = getAndRemoveParameter(parameters, HAZELCAST_CONFIGU_URI_PARAM, String.class);
                if (configUri != null) {
                    configUri = getCamelContext().resolvePropertyPlaceholders(configUri);
                }
                if (configUri != null) {
                    InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(context, configUri);
                    config = new XmlConfigBuilder(is).build();
                }
            }

            if (config == null && ObjectHelper.isNotEmpty(instanceName)) {
                // do not use another instance instead
                throw new IllegalArgumentException(
                        "No Hazelcast member with the name '" + instanceName
                                                   + "' is running in this JVM: check the hazelcastInstanceName option");
            }

            if (hazelcastInstance == null && config == null) {
                config = new XmlConfigBuilder().build();
                // Disable the version check
                config.getProperties().setProperty("hazelcast.version.check.enabled", "false");
                config.getProperties().setProperty("hazelcast.phone.home.enabled", "false");
                HazelcastSerializationFilterHelper.applyDefault(config);

                hzInstance = Hazelcast.newHazelcastInstance(config);
            } else if (config != null) {
                userConfig = true;
                if (ObjectHelper.isNotEmpty(config.getInstanceName())) {
                    hzInstance = Hazelcast.getOrCreateHazelcastInstance(config);
                } else {
                    hzInstance = Hazelcast.newHazelcastInstance(config);
                }
            }

            if (hzInstance != null) {
                if (this.customHazelcastInstances.add(hzInstance)) {
                    LOGGER.debug("Add managed HZ instance {}", hzInstance.getName());
                    if (userConfig) {
                        warnIfNoSerializationFilter(config.getSerializationConfig(), hzInstance.getName());
                    }
                }
            }
        }

        return hzInstance == null ? hazelcastInstance : hzInstance;
    }

    protected HazelcastInstance getOrCreateHzClientInstance(CamelContext context, Map<String, Object> parameters)
            throws Exception {
        HazelcastInstance hzInstance = null;
        ClientConfig config = null;
        boolean userConfig = false;

        // Query param named 'hazelcastInstance' (if exists) overrides the instance that was set
        hzInstance = resolveAndRemoveReferenceParameter(parameters, HAZELCAST_INSTANCE_PARAM, HazelcastInstance.class);

        // Check if an already created instance is given then just get instance by its name.
        String instanceName = (String) parameters.get(HAZELCAST_INSTANCE_NAME_PARAM);
        if (hzInstance == null && ObjectHelper.isNotEmpty(instanceName)) {
            hzInstance = HazelcastClient.getHazelcastClientByName(instanceName);
        }

        // If instance neither supplied nor found by name, try to lookup its config
        // as reference or as xml configuration file.
        if (hzInstance == null) {
            config = resolveAndRemoveReferenceParameter(parameters, HAZELCAST_CONFIGU_PARAM, ClientConfig.class);
            if (config == null) {
                String configUri = getAndRemoveParameter(parameters, HAZELCAST_CONFIGU_URI_PARAM, String.class);
                if (configUri != null) {
                    configUri = getCamelContext().resolvePropertyPlaceholders(configUri);
                }
                if (configUri != null) {
                    InputStream is = ResourceHelper.resolveMandatoryResourceAsInputStream(context, configUri);
                    config = new XmlClientConfigBuilder(is).build();
                }
            }

            if (config == null && ObjectHelper.isNotEmpty(instanceName)) {
                // do not use another instance instead
                throw new IllegalArgumentException(
                        "No Hazelcast client with the name '" + instanceName
                                                   + "' is running in this JVM: check the hazelcastInstanceName option");
            }

            if (hazelcastInstance == null && config == null) {
                config = new XmlClientConfigBuilder().build();
                // Disable the version check
                config.getProperties().setProperty("hazelcast.version.check.enabled", "false");
                config.getProperties().setProperty("hazelcast.phone.home.enabled", "false");
                HazelcastSerializationFilterHelper.applyDefault(config);

                hzInstance = HazelcastClient.newHazelcastClient(config);
            } else if (config != null) {
                userConfig = true;
                hzInstance = HazelcastClient.newHazelcastClient(config);
            }

            if (hzInstance != null) {
                if (this.customHazelcastInstances.add(hzInstance)) {
                    LOGGER.debug("Add managed HZ instance {}", hzInstance.getName());
                    if (userConfig) {
                        warnIfNoSerializationFilter(config.getSerializationConfig(), hzInstance.getName());
                    }
                }
            }
        }

        return hzInstance == null ? hazelcastInstance : hzInstance;
    }

    /**
     * Camel applies its default serialization filter only to the configurations it builds itself, and uses a
     * user-supplied configuration unchanged, so tell the user when that configuration restricts nothing.
     */
    private static void warnIfNoSerializationFilter(SerializationConfig serializationConfig, String instanceName) {
        if (serializationConfig.getJavaSerializationFilterConfig() == null
                && ObjectInputFilter.Config.getSerialFilter() == null) {
            LOGGER.warn("The user-supplied configuration of Hazelcast instance {} declares no Java serialization filter"
                        + " (JavaSerializationFilterConfig) and no JVM-wide jdk.serialFilter is set, so Java deserialization"
                        + " in this instance is not restricted. Declare a java-serialization-filter in the configuration,"
                        + " see the camel-hazelcast documentation.",
                    instanceName);
        }
    }
}
