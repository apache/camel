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
package org.apache.camel.component.whatsapp;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.apache.camel.spi.UriPath;

@UriParams
public class WhatsAppConfiguration {

    @UriParam(description = "The authorization access token taken from whatsapp-business dashboard.", label = "security",
              security = "secret")
    @Metadata(required = true)
    private String authorizationToken;

    @UriPath(description = "The phone number ID taken from whatsapp-business dashboard.")
    @Metadata(required = true)
    private String phoneNumberId;

    @UriParam(label = "advanced",
              description = "Can be used to set an alternative base URI, e.g. when you want to test the component against a mock WhatsApp API")
    private String baseUri;

    @UriParam(description = "Facebook graph api version.", label = "advanced")
    private String apiVersion;

    @UriParam(description = "Webhook verify token", label = "security", security = "secret")
    private String webhookVerifyToken;

    @UriParam(description = "Webhook path", label = "advanced", defaultValue = "webhook")
    private String webhookPath = "camel-whatsapp/webhook";

    @UriParam(description = "The app secret used to verify the X-Hub-Signature-256 signature of inbound webhook event"
                            + " payloads (from the Meta/WhatsApp app dashboard). An event callback with a missing or invalid"
                            + " signature is rejected with HTTP 403. Required in webhook mode, unless webhookVerification is"
                            + " false.",
              label = "security", security = "secret")
    private String webhookSecret;

    @UriParam(description = "Whether, in webhook mode, the X-Hub-Signature-256 signature of every event callback is verified"
                            + " with webhookSecret. When true, the webhook route fails to start without webhookSecret. Set it to"
                            + " false to accept event callbacks without verifying their signature, for example in development.",
              label = "security", defaultValue = "true", security = "insecure:dev", insecureValue = "false")
    private boolean webhookVerification = true;

    public WhatsAppConfiguration() {
    }

    public String getAuthorizationToken() {
        return authorizationToken;
    }

    public void setAuthorizationToken(String authorizationToken) {
        this.authorizationToken = authorizationToken;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getPhoneNumberId() {
        return phoneNumberId;
    }

    public void setPhoneNumberId(String phoneNumberId) {
        this.phoneNumberId = phoneNumberId;
    }

    public String getBaseUri() {
        return baseUri;
    }

    public void setBaseUri(String baseUri) {
        this.baseUri = baseUri;
    }

    public String getWebhookVerifyToken() {
        return webhookVerifyToken;
    }

    public void setWebhookVerifyToken(String webhookVerifyToken) {
        this.webhookVerifyToken = webhookVerifyToken;
    }

    public String getWebhookPath() {
        return webhookPath;
    }

    public void setWebhookPath(String webhookPath) {
        this.webhookPath = webhookPath;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public boolean isWebhookVerification() {
        return webhookVerification;
    }

    public void setWebhookVerification(boolean webhookVerification) {
        this.webhookVerification = webhookVerification;
    }

    @Override
    public String toString() {
        return "WhatsAppConfiguration{" + "authorizationToken='" + mask(authorizationToken) + '\'' + ", baseUri='" + baseUri
               + '\''
               + ", apiVersion='" + apiVersion + '\''
               + ", phoneNumberId='" + phoneNumberId + '\'' + '}';
    }

    /**
     * Masks a credential so that this configuration can be logged without printing it. {@code xxxxxx} is the mask Camel
     * uses when it sanitizes a URI, and whether the value was set at all is still visible.
     */
    private static String mask(Object secret) {
        return secret != null ? "xxxxxx" : "null";
    }
}
