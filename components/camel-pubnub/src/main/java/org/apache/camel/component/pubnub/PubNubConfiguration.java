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

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class PubNubConfiguration implements Cloneable {

    @UriPath(description = "The PubNub channel to publish to or subscribe to.")
    @Metadata(required = true)
    private String channel;
    @UriParam(label = "security", security = "secret",
              description = "The publish key from your PubNub account. Required for the PUBLISH and FIRE operations.")
    private String publishKey;
    @UriParam(label = "security", security = "secret",
              description = "The subscribe key from your PubNub account. Required when the endpoint creates the PubNub"
                            + " client, that is when the pubnub option is not set.")
    private String subscribeKey;
    @UriParam(label = "security", security = "secret",
              description = "The secret key from your PubNub account. When set, the PubNub client signs its requests"
                            + " with it.")
    private String secretKey;
    @Deprecated
    @UriParam(label = "security", security = "secret",
              description = "The auth key that the PubNub client sends with its requests, for the Access Manager"
                            + " (PAM v2).",
              defaultValueNote = "This setting is deprecated because it relates to deprecated Access Manager (PAM V2) and will be removed in the future. Please, migrate to new Access Manager (PAM V3) https://www.pubnub.com/docs/general/resources/migration-guides/pam-v3-migration")
    private String authKey;
    @UriParam(label = "security", defaultValue = "true",
              description = "Whether the PubNub client connects to PubNub over HTTPS. When false, it uses HTTP.")
    private boolean secure = true;
    @UriParam(description = "The user ID (UUID) of the PubNub client that the endpoint creates. No user ID is generated"
                            + " when it is not set. GETSTATE and SETSTATE also use it as the user whose"
                            + " presence state they get or set, unless the CamelPubNubUUID header is set.")
    @Metadata(required = true)
    private String uuid;
    @UriParam(label = "producer", enums = "HERENOW,GETSTATE,SETSTATE,GETHISTORY,PUBLISH,FIRE",
              description = "The operation to perform. PUBLISH (used when not set) publishes the message body to the"
                            + " channel. FIRE sends the message body only to the PubNub Functions event handlers of the"
                            + " channel: subscribers do not receive it, and it is not stored in the history. HERENOW gets"
                            + " the occupancy of the channel with the user IDs and presence state of its subscribers."
                            + " GETSTATE gets the presence state of a user on the channel. SETSTATE sets the message body"
                            + " (a JSON object) as the presence state of a user on the channel. GETHISTORY gets up to the"
                            + " 100 most recent messages stored for the channel. The CamelPubNubOperation header overrides"
                            + " this option.")
    private String operation;
    @UriParam(label = "consumer", defaultValue = "false",
              description = "Whether to also subscribe to the presence events of the channel.")
    private boolean withPresence;

    public PubNubConfiguration copy() {
        try {
            return (PubNubConfiguration) clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }

    public String getPublishKey() {
        return this.publishKey;
    }

    /**
     * The publish key from your PubNub account. Required for the PUBLISH and FIRE operations.
     */
    public void setPublishKey(String publishKey) {
        this.publishKey = publishKey;
    }

    public String getSubscribeKey() {
        return this.subscribeKey;
    }

    /**
     * The subscribe key from your PubNub account. Required when the endpoint creates the PubNub client, that is when
     * the pubnub option is not set.
     */
    public void setSubscribeKey(String subscribeKey) {
        this.subscribeKey = subscribeKey;
    }

    public String getSecretKey() {
        return this.secretKey;
    }

    /**
     * The secret key from your PubNub account. When set, the PubNub client signs its requests with it.
     */
    public void setSecretKey(String secretKey) {
        this.secretKey = secretKey;
    }

    public String getAuthKey() {
        return authKey;
    }

    /**
     * The auth key that the PubNub client sends with its requests, for the Access Manager (PAM v2).
     */
    public void setAuthKey(String authKey) {
        this.authKey = authKey;
    }

    public boolean isSecure() {
        return this.secure;
    }

    /**
     * Whether the PubNub client connects to PubNub over HTTPS. When false, it uses HTTP.
     */
    public void setSecure(boolean secure) {
        this.secure = secure;
    }

    public String getChannel() {
        return this.channel;
    }

    /**
     * The PubNub channel to publish to or subscribe to.
     */
    public void setChannel(String channel) {
        this.channel = channel;
    }

    /**
     * The user ID (UUID) of the PubNub client that the endpoint creates. No user ID is generated when it is not set.
     * GETSTATE and SETSTATE also use it as the user whose presence state they get or set, unless the CamelPubNubUUID
     * header is set.
     */
    public void setUuid(String uuid) {
        this.uuid = uuid;
    }

    public String getUuid() {
        return this.uuid;
    }

    /**
     * The operation to perform. PUBLISH (used when not set) publishes the message body to the channel. FIRE sends the
     * message body only to the PubNub Functions event handlers of the channel: subscribers do not receive it, and it is
     * not stored in the history. HERENOW gets the occupancy of the channel with the user IDs and presence state of its
     * subscribers. GETSTATE gets the presence state of a user on the channel. SETSTATE sets the message body (a JSON
     * object) as the presence state of a user on the channel. GETHISTORY gets up to the 100 most recent messages stored
     * for the channel. The CamelPubNubOperation header overrides this option.
     */
    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getOperation() {
        return this.operation;
    }

    /**
     * Whether to also subscribe to the presence events of the channel.
     */
    public void setWithPresence(boolean withPresence) {
        this.withPresence = withPresence;
    }

    public boolean isWithPresence() {
        return withPresence;
    }

}
