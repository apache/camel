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
package org.apache.camel.component.kafka.share;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.component.kafka.AbstractKafkaComponent;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.util.ObjectHelper;
import org.apache.camel.util.PropertiesHelper;

@Component("kafka-share")
public class KafkaShareComponent extends AbstractKafkaComponent {

    @Metadata(description = "Allows to pre-configure the Kafka share component with common options that the "
                            + "endpoints will reuse.")
    private KafkaShareConfiguration configuration = new KafkaShareConfiguration();
    @Metadata(autowired = true, label = "advanced",
              description = "A custom factory that creates the Kafka ShareConsumer of each consumer thread, and the Admin client"
                            + " that sets the shareAutoOffsetReset group configuration, for example to create clients"
                            + " with logic that extends the Kafka clients.")
    private KafkaShareClientFactory kafkaShareClientFactory;

    public KafkaShareComponent() {
    }

    public KafkaShareComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected KafkaShareEndpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters)
            throws Exception {
        if (ObjectHelper.isEmpty(remaining)) {
            throw new IllegalArgumentException("Topic must be configured on endpoint using syntax kafka-share:topic");
        }

        // extract the endpoint additional properties map
        final Map<String, Object> endpointAdditionalProperties
                = PropertiesHelper.extractProperties(parameters, "additionalProperties.");

        KafkaShareEndpoint endpoint = new KafkaShareEndpoint(uri, this);
        endpoint.setConfiguration(getConfiguration().copy());

        setProperties(endpoint, parameters);

        configureEndpoint(endpoint.getConfiguration(), endpointAdditionalProperties);

        // the topic from the uri, unless it is set as an option
        if (endpoint.getConfiguration().getTopic() == null) {
            endpoint.getConfiguration().setTopic(remaining);
        }

        return endpoint;
    }

    public KafkaShareConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * Allows to pre-configure the Kafka share component with common options that the endpoints will reuse.
     */
    public void setConfiguration(KafkaShareConfiguration configuration) {
        this.configuration = configuration;
    }

    public KafkaShareClientFactory getKafkaShareClientFactory() {
        return kafkaShareClientFactory;
    }

    /**
     * A custom factory that creates the Kafka ShareConsumer of each consumer thread, and the Admin client that sets the
     * shareAutoOffsetReset group configuration, for example to create clients with logic that extends the Kafka
     * clients.
     */
    public void setKafkaShareClientFactory(KafkaShareClientFactory kafkaShareClientFactory) {
        this.kafkaShareClientFactory = kafkaShareClientFactory;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // if a factory was not autowired then create a default factory
        if (kafkaShareClientFactory == null) {
            kafkaShareClientFactory = new DefaultKafkaShareClientFactory();
        }

        bindAdditionalProperties(configuration);
    }
}
