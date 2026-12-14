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
package org.apache.camel.component.kubernetes.config_maps;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.kubernetes.AbstractKubernetesEndpoint;
import org.apache.camel.component.kubernetes.KubernetesConfiguration;
import org.apache.camel.component.kubernetes.KubernetesConstants;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;

import static org.apache.camel.component.kubernetes.KubernetesConstants.CUSTOM_RESOURCES_ONLY_OPTIONS;
import static org.apache.camel.component.kubernetes.KubernetesConstants.SCHEME_CONFIG_MAPS;

/**
 * Perform operations on Kubernetes ConfigMaps and get notified on ConfigMap changes.
 */
@Metadata(excludeProperties = CUSTOM_RESOURCES_ONLY_OPTIONS)
@UriEndpoint(firstVersion = "2.17.0", scheme = SCHEME_CONFIG_MAPS, title = "Kubernetes ConfigMap",
             syntax = "kubernetes-config-maps:masterUrl",
             category = { Category.CONTAINER, Category.CLOUD }, headersClass = KubernetesConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO, javaType = "io.fabric8.kubernetes.api.model.ConfigMap",
                                   description = "The ConfigMap that changed, with the action (ADDED, MODIFIED or DELETED) in the "
                                                 + "CamelKubernetesEventAction header"),
           producerIn = @BodyType(value = Carrier.ANY,
                                  description = "Not used: the operations take their input from headers, such as the name of the "
                                                + "ConfigMap in CamelKubernetesConfigMapName and its data as a Map in "
                                                + "CamelKubernetesConfigData"),
           producerOut = @BodyType(value = { Carrier.LIST, Carrier.POJO, Carrier.NULL, Carrier.VALUE },
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "listConfigMaps",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "listConfigMapsByLabels",
                                                          carriers = Carrier.LIST),
                                           @BodyType.When(option = "operation", value = "getConfigMap",
                                                          carriers = { Carrier.POJO, Carrier.NULL }),
                                           @BodyType.When(option = "operation", value = "createConfigMap",
                                                          carriers = Carrier.POJO,
                                                          javaType = "io.fabric8.kubernetes.api.model.ConfigMap"),
                                           @BodyType.When(option = "operation", value = "updateConfigMap",
                                                          carriers = Carrier.POJO,
                                                          javaType = "io.fabric8.kubernetes.api.model.ConfigMap"),
                                           @BodyType.When(option = "operation", value = "deleteConfigMap",
                                                          carriers = Carrier.VALUE, javaType = "java.lang.Boolean") },
                                   description = "A List of the ConfigMaps for the list operations, the ConfigMap of get, create and "
                                                 + "update (null when getConfigMap finds none), and a Boolean of whether deleteConfigMap "
                                                 + "deleted it"))
public class KubernetesConfigMapsEndpoint extends AbstractKubernetesEndpoint {

    public KubernetesConfigMapsEndpoint(String uri, KubernetesConfigMapsComponent component, KubernetesConfiguration config) {
        super(uri, component, config);
    }

    @Override
    public Producer createProducer() throws Exception {
        return new KubernetesConfigMapsProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        Consumer consumer = new KubernetesConfigMapsConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;

    }

}
