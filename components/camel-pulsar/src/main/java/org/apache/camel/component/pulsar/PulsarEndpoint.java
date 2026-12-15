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
package org.apache.camel.component.pulsar;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.pulsar.utils.message.PulsarMessageHeaders;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.apache.pulsar.client.api.ClientBuilder;
import org.apache.pulsar.client.api.PulsarClient;

/**
 * Send and receive messages to/from Apache Pulsar topics.
 */
@UriEndpoint(scheme = "pulsar", firstVersion = "2.24.0", title = "Pulsar",
             syntax = "pulsar:persistence://tenant/namespace/topic", category = { Category.MESSAGING },
             headersClass = PulsarMessageHeaders.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.BYTES, Carrier.NULL }, javaType = "byte[]",
                                   description = "The payload of the Pulsar message as a byte array, null for a message with"
                                                 + " a null value (a tombstone), with the key and the properties in headers:"
                                                 + " convert or unmarshal it"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "What converts to a byte array: text, bytes, a stream or a file, sent as the"
                                                + " payload. Any other body, such as a Map, a List, a number or a POJO, fails,"
                                                + " and so does no body: marshal it first",
                                  dependsOn = "allowJavaSerializedObject"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged, also when the exchange expects a reply, with the id of the"
                                                 + " published message in a header"))
public class PulsarEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private PulsarClient pulsarClient;
    // whether doStart created the client, so that the endpoint closes it, and not a client that was given to it
    private boolean pulsarClientCreated;

    @UriPath(enums = "persistent,non-persistent",
             description = "Whether the topic is persistent (its messages are stored by the broker) or non-persistent"
                           + " (its messages are only kept in memory, and only delivered to the consumers connected at the time).")
    @Metadata(required = true)
    private String persistence;
    @UriPath(description = "The Pulsar tenant of the topic.")
    @Metadata(required = true)
    private String tenant;
    @UriPath(description = "The namespace of the topic, within the tenant.")
    @Metadata(required = true)
    private String namespace;
    @UriPath(description = "The name of the topic. With the topicsPattern option, a regular expression that the names of the"
                           + " topics of the namespace must match.")
    @Metadata(required = true)
    private String topic;

    @UriParam
    private PulsarConfiguration pulsarConfiguration;

    public PulsarEndpoint(String uri, PulsarComponent component) {
        super(uri, component);
    }

    @Override
    public String getServiceUrl() {
        return pulsarConfiguration.getServiceUrl();
    }

    @Override
    public String getServiceProtocol() {
        return "pulsar";
    }

    @Override
    public Producer createProducer() {
        return new PulsarProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        PulsarConsumer consumer = new PulsarConsumer(this, processor);
        configureConsumer(consumer);
        return consumer;
    }

    public PulsarClient getPulsarClient() {
        return pulsarClient;
    }

    /**
     * To use a custom pulsar client
     */
    public void setPulsarClient(PulsarClient pulsarClient) {
        this.pulsarClient = pulsarClient;
        // a client that is set belongs to whoever created it, and is not closed when the endpoint stops
        this.pulsarClientCreated = false;
    }

    public String getPersistence() {
        return persistence;
    }

    /**
     * Whether the topic is persistent (its messages are stored by the broker) or non-persistent (its messages are only
     * kept in memory, and only delivered to the consumers connected at the time).
     */
    public void setPersistence(String persistence) {
        this.persistence = persistence;
    }

    public String getTenant() {
        return tenant;
    }

    /**
     * The Pulsar tenant of the topic.
     */
    public void setTenant(String tenant) {
        this.tenant = tenant;
    }

    public String getNamespace() {
        return namespace;
    }

    /**
     * The namespace of the topic, within the tenant.
     */
    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    public String getTopic() {
        return topic;
    }

    /**
     * The name of the topic. With the topicsPattern option, a regular expression that the names of the topics of the
     * namespace must match.
     */
    public void setTopic(String topic) {
        this.topic = topic;
    }

    public PulsarConfiguration getPulsarConfiguration() {
        return pulsarConfiguration;
    }

    public void setPulsarConfiguration(PulsarConfiguration pulsarConfiguration) {
        this.pulsarConfiguration = pulsarConfiguration;
    }

    public String getUri() {
        return persistence + "://" + tenant + "/" + namespace + "/" + topic;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        ObjectHelper.notNull(persistence, "persistence", this);
        ObjectHelper.notNull(tenant, "tenant", this);
        ObjectHelper.notNull(namespace, "namespace", this);
        ObjectHelper.notNull(topic, "topic", this);
    }

    @Override
    protected void doStart() throws Exception {
        if (ObjectHelper.isEmpty(pulsarClient)) {
            ClientBuilder builder = PulsarClient.builder();
            if (ObjectHelper.isNotEmpty(pulsarConfiguration.getServiceUrl())) {
                builder = builder.serviceUrl(pulsarConfiguration.getServiceUrl());
            }
            if (ObjectHelper.isNotEmpty(pulsarConfiguration.getAuthenticationClass())
                    && ObjectHelper.isNotEmpty(pulsarConfiguration.getAuthenticationParams())) {
                builder = builder.authentication(pulsarConfiguration.getAuthenticationClass(),
                        pulsarConfiguration.getAuthenticationParams());
            }
            if (ObjectHelper.isNotEmpty(pulsarConfiguration.getTlsTrustCertsFilePath())) {
                builder = builder.tlsTrustCertsFilePath(pulsarConfiguration.getTlsTrustCertsFilePath());
            }
            // the Pulsar client does not check the host name in the certificate of the broker by default
            builder = builder.enableTlsHostnameVerification(pulsarConfiguration.isHostnameVerification());
            pulsarClient = builder.build();
            pulsarClientCreated = true;
        }
    }

    @Override
    protected void doStop() throws Exception {
        // close the client this endpoint created, with its threads and broker connections; a new one is created if
        // the endpoint starts again. A client given to the endpoint or the component belongs to whoever created it.
        if (pulsarClientCreated && pulsarClient != null) {
            try {
                pulsarClient.close();
            } finally {
                pulsarClient = null;
                pulsarClientCreated = false;
            }
        }
    }

    @Override
    public PulsarComponent getComponent() {
        return (PulsarComponent) super.getComponent();
    }
}
