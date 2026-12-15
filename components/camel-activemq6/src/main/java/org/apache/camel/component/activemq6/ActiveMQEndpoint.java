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
package org.apache.camel.component.activemq6;

import java.util.HashMap;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.component.jms.JmsBinding;
import org.apache.camel.component.jms.JmsComponent;
import org.apache.camel.component.jms.JmsConfiguration;
import org.apache.camel.component.jms.JmsEndpoint;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;

/**
 * Send messages to and consume messages from Apache ActiveMQ Classic 6.x brokers, using the JMS component with the
 * ActiveMQ Classic client.
 */
@Metadata(aliases = { "amq" })
@UriEndpoint(firstVersion = "4.7.0", extendsScheme = "jms", scheme = "activemq6", title = "ActiveMQ 6.x",
             syntax = "activemq6:destinationType:destinationName",
             category = { Category.MESSAGING })
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.MAP, Carrier.STREAM, Carrier.NULL },
                                   dependsOn = { "messageConverter", "transferExchange" },
                                   byOption = {
                                           @BodyType.When(option = "mapJmsMessage", value = "false", carriers = Carrier.POJO,
                                                          javaType = "jakarta.jms.Message"),
                                           @BodyType.When(option = "objectMessageEnabled", value = "true",
                                                          carriers = {
                                                                  Carrier.TEXT, Carrier.BYTES, Carrier.MAP,
                                                                  Carrier.STREAM, Carrier.POJO, Carrier.NULL }) },
                                   description = "By the JMS message received: a String for a TextMessage, a byte array for a"
                                                 + " BytesMessage, a Map for a MapMessage, a stream for a StreamMessage;"
                                                 + " an ObjectMessage only with objectMessageEnabled"),
           consumerReply = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.MAP },
                                     dependsOn = { "jmsMessageType", "messageConverter", "transferExchange" },
                                     byOption = @BodyType.When(option = "objectMessageEnabled", value = "true",
                                                               carriers = {
                                                                       Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                       Carrier.FILE, Carrier.MAP, Carrier.POJO }),
                                     description = "The reply, sent as the producer sends a message"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE, Carrier.MAP },
                                  dependsOn = { "jmsMessageType", "messageConverter", "transferExchange" },
                                  byOption = @BodyType.When(option = "objectMessageEnabled", value = "true",
                                                            carriers = {
                                                                    Carrier.TEXT, Carrier.BYTES, Carrier.STREAM,
                                                                    Carrier.FILE, Carrier.MAP, Carrier.POJO }),
                                  description = "Text is sent as a TextMessage; bytes, a stream or a file as a BytesMessage;"
                                                + " a Map as a MapMessage. Another Serializable object fails unless"
                                                + " objectMessageEnabled"),
           producerOut = @BodyType(value = Carrier.UNKNOWN,
                                   byOption = {
                                           @BodyType.When(option = "exchangePattern", value = "InOnly",
                                                          carriers = Carrier.UNCHANGED),
                                           @BodyType.When(option = "disableReplyTo", value = "true",
                                                          carriers = Carrier.UNCHANGED) },
                                   description = "Unchanged for a message that expects no reply (InOnly). A message that"
                                                 + " expects one (InOut) gets the body of the reply, as the consumer gives it"))
public class ActiveMQEndpoint extends JmsEndpoint implements EndpointServiceLocation {

    @UriParam(multiValue = true, prefix = "destination.", label = "consumer,advanced",
              description = "Options of the ActiveMQ Classic destination, set in the URI with the destination. prefix, for"
                            + " example destination.consumer.prefetchSize=10. The component adds them as a query to the"
                            + " destination name, and the ActiveMQ client sets the options that start with consumer. on the"
                            + " consumer, such as consumer.prefetchSize, consumer.exclusive or"
                            + " consumer.retroactive. An unknown consumer. option fails the creation of the consumer.")
    private Map<String, String> destinationOptions;

    public ActiveMQEndpoint() {
    }

    public ActiveMQEndpoint(String uri, JmsComponent component, String destinationName, boolean pubSubDomain,
                            JmsConfiguration configuration) {
        super(uri, component, destinationName, pubSubDomain, configuration);
    }

    public ActiveMQEndpoint(String endpointUri, JmsBinding binding, JmsConfiguration configuration, String destinationName,
                            boolean pubSubDomain) {
        super(endpointUri, binding, configuration, destinationName, pubSubDomain);
    }

    public ActiveMQEndpoint(String endpointUri, String destinationName, boolean pubSubDomain) {
        super(endpointUri, destinationName, pubSubDomain);
    }

    public ActiveMQEndpoint(String endpointUri, String destinationName) {
        super(endpointUri, destinationName);
    }

    @Override
    public String getServiceUrl() {
        String url = null;
        if (getConfiguration() instanceof ActiveMQConfiguration acc) {
            url = acc.getBrokerURL();
        }
        if (url == null && getComponent() instanceof ActiveMQComponent amq) {
            url = amq.getBrokerURL();
        }
        return url;
    }

    @Override
    public String getServiceProtocol() {
        return "jms";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        String un = null;
        String cid = null;
        if (getConfiguration() instanceof ActiveMQConfiguration acc) {
            un = acc.getUsername();
            cid = acc.getClientId();
        }
        if (un == null) {
            un = getComponent().getUsername();
        }
        if (cid == null) {
            cid = getClientId();
        }
        if (un == null && cid == null) {
            return null;
        }
        Map<String, String> map = new HashMap<>();
        if (un != null) {
            map.put("username", un);
        }
        if (cid != null) {
            map.put("clientId", cid);
        }
        return map;
    }

    public Map<String, String> getDestinationOptions() {
        return destinationOptions;
    }

    /**
     * Options of the ActiveMQ Classic destination, set in the URI with the destination. prefix, for example
     * destination.consumer.prefetchSize=10. The component adds them as a query to the destination name, and the
     * ActiveMQ client sets the options that start with consumer. on the consumer, such as consumer.prefetchSize,
     * consumer.exclusive or consumer.retroactive. An unknown consumer. option fails the creation of the consumer.
     */
    public void setDestinationOptions(Map<String, String> destinationOptions) {
        this.destinationOptions = destinationOptions;
    }
}
