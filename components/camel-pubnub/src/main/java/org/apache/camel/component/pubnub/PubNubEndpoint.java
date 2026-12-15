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
package org.apache.camel.component.pubnub;

import com.pubnub.api.PubNubException;
import com.pubnub.api.UserId;
import com.pubnub.api.java.PubNub;
import com.pubnub.api.java.v2.PNConfiguration;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * Send and receive messages over PubNub channels.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "pubnub", title = "PubNub", syntax = "pubnub:channel",
             category = { Category.CLOUD, Category.IOT, Category.MESSAGING }, headersClass = PubNubConstants.class)
@BodyTypes(consumerOut = @BodyType(value = Carrier.POJO,
                                   javaType = "com.pubnub.api.models.consumer.pubsub.PNMessageResult",
                                   byOption = @BodyType.When(option = "withPresence", value = "true",
                                                             carriers = Carrier.POJO),
                                   description = "The PubNub PNMessageResult; its getMessage() is the payload as a Gson"
                                                 + " JsonElement. It converts to a String: a string message as its text,"
                                                 + " any other message as JSON. With"
                                                 + " withPresence, a presence event comes as a PNPresenceEventResult. The"
                                                 + " channel and timetoken are in the CamelPubNubChannel and"
                                                 + " CamelPubNubTimeToken headers"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.VALUE, Carrier.MAP, Carrier.LIST, Carrier.POJO },
                                  byOption = {
                                          @BodyType.When(option = "operation", value = "SETSTATE",
                                                         carriers = { Carrier.MAP, Carrier.POJO }),
                                          @BodyType.When(option = "operation", value = "GETHISTORY", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "GETSTATE", carriers = Carrier.ANY),
                                          @BodyType.When(option = "operation", value = "HERENOW", carriers = Carrier.ANY) },
                                  description = "The message to publish or fire, serialized to JSON by the PubNub client:"
                                                + " text is sent as a JSON string (not parsed), a Map or a POJO as a JSON"
                                                + " object, bytes as an array of numbers; a stream or a file fails, and an"
                                                + " empty body fails. SETSTATE needs a Map or a POJO (a JSON object); the"
                                                + " other operations do not read the body"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "GETHISTORY", carriers = Carrier.POJO,
                                                          javaType = "com.pubnub.api.models.consumer.history.PNFetchMessagesResult"),
                                           @BodyType.When(option = "operation", value = "GETSTATE", carriers = Carrier.POJO,
                                                          javaType = "com.pubnub.api.models.consumer.presence.PNGetStateResult"),
                                           @BodyType.When(option = "operation", value = "HERENOW", carriers = Carrier.POJO,
                                                          javaType = "com.pubnub.api.models.consumer.presence.PNHereNowResult"),
                                           @BodyType.When(option = "operation", value = "SETSTATE", carriers = Carrier.POJO,
                                                          javaType = "com.pubnub.api.models.consumer.presence.PNSetStateResult") },
                                   description = "PUBLISH and FIRE leave the body unchanged, with the timetoken in the"
                                                 + " CamelPubNubTimeToken header. GETHISTORY, GETSTATE, HERENOW and"
                                                 + " SETSTATE give the result object of the PubNub client"))
public class PubNubEndpoint extends DefaultEndpoint {

    @UriParam(label = "advanced",
              description = "A PubNub client to use instead of creating one. When set, the publishKey, subscribeKey,"
                            + " secretKey, authKey and secure options are not used, and the endpoint does not destroy the"
                            + " client when it stops.")
    @Metadata(autowired = true)
    private PubNub pubnub;

    @UriParam
    private PubNubConfiguration configuration;

    // whether the endpoint created the client (a client from the registry may be shared, and is not ours to destroy)
    private boolean createdClient;

    public PubNubEndpoint(String uri, PubNubComponent component, PubNubConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public Producer createProducer() throws Exception {
        return new PubNubProducer(this, configuration);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        return new PubNubConsumer(this, processor, configuration);
    }

    public PubNubConfiguration getConfiguration() {
        return configuration;
    }

    public PubNub getPubnub() {
        return pubnub;
    }

    /**
     * A PubNub client to use instead of creating one. When set, the publishKey, subscribeKey, secretKey, authKey and
     * secure options are not used, and the endpoint does not destroy the client when it stops.
     */
    public void setPubnub(PubNub pubnub) {
        this.pubnub = pubnub;
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        if (pubnub != null && createdClient) {
            pubnub.destroy();
            pubnub = null;
            createdClient = false;
        }
    }

    @Override
    protected void doStart() throws Exception {
        if (pubnub == null) {
            pubnub = getInstance();
            createdClient = true;
        }
        super.doStart();
    }

    private PubNub getInstance() throws PubNubException {
        ObjectHelper.notNullOrEmpty(configuration.getUuid(), "uuid");
        ObjectHelper.notNullOrEmpty(configuration.getSubscribeKey(), "subscribeKey");
        PNConfiguration.Builder builder
                = PNConfiguration.builder(new UserId(configuration.getUuid()), configuration.getSubscribeKey())
                        .secure(configuration.isSecure());
        // the builder does not accept null for the keys that are not configured, its defaults apply then
        if (configuration.getPublishKey() != null) {
            builder.publishKey(configuration.getPublishKey());
        }
        if (configuration.getSecretKey() != null) {
            builder.secretKey(configuration.getSecretKey());
        }
        if (configuration.getAuthKey() != null) {
            builder.authKey(configuration.getAuthKey());
        }
        return PubNub.create(builder.build());
    }
}
