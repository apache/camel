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

    @UriParam(description = "The access token from the Meta for Developers app dashboard, sent as a Bearer token with every"
                            + " request to the WhatsApp Cloud API. If not set, the authorizationToken of the component is"
                            + " used; creating the endpoint fails when neither is set.",
              label = "security", security = "secret")
    @Metadata(required = true)
    private String authorizationToken;

    @UriPath(description = "The ID of the WhatsApp business phone number (not the phone number itself), from the Meta for"
                           + " Developers app dashboard. The messages are sent from this number, and the media are uploaded"
                           + " for it.")
    @Metadata(required = true)
    private String phoneNumberId;

    @UriParam(label = "producer",
              description = "The WhatsApp ID or phone number to receive a plain-text message. The"
                            + " CamelWhatsAppRecipientPhoneNumberId header overrides this option.")
    private String recipient;

    @UriParam(label = "advanced",
              description = "The base URI of the Graph API, for example to test the component against a mock WhatsApp API."
                            + " If not set, the baseUri of the component is used (https://graph.facebook.com by default).")
    private String baseUri;

    @UriParam(description = "The version of the Graph API, put in the request URI after baseUri, for example v27.0. If not"
                            + " set, the apiVersion of the component is used (v27.0 by default).",
              label = "advanced")
    private String apiVersion;

    @UriParam(label = "producer", defaultValue = "30000", javaType = "java.time.Duration",
              description = "The time in milliseconds to wait for the response headers of the WhatsApp Cloud API to a request."
                            + " When it expires, the exchange fails with a java.net.http.HttpTimeoutException. 0 or less"
                            + " waits without a timeout. The connect timeout is set on the httpClient.")
    private long requestTimeout = 30000;

    @UriParam(description = "The verify token that is set for the webhook in the Meta for Developers app dashboard. In"
                            + " webhook mode, WhatsApp sends it as hub.verify_token in its verification request, and the"
                            + " hub.challenge is returned only when it matches. If not set, the webhookVerifyToken of the"
                            + " component is used.",
              label = "security", security = "secret")
    private String webhookVerifyToken;

    @UriParam(description = "In webhook mode, the path at which the webhook receives the requests of WhatsApp, when the"
                            + " webhook endpoint has no webhookPath of its own; a leading slash is added when missing, and"
                            + " the webhookBasePath of the webhook endpoint, when set, is put in front of it.",
              label = "advanced", defaultValue = "camel-whatsapp/webhook")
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

    /**
     * The access token from the Meta for Developers app dashboard, sent as a Bearer token with every request to the
     * WhatsApp Cloud API. If not set, the authorizationToken of the component is used; creating the endpoint fails when
     * neither is set.
     */
    public void setAuthorizationToken(String authorizationToken) {
        this.authorizationToken = authorizationToken;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * The version of the Graph API, put in the request URI after baseUri, for example v27.0. If not set, the apiVersion
     * of the component is used (v27.0 by default).
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public long getRequestTimeout() {
        return requestTimeout;
    }

    /**
     * The time in milliseconds to wait for the response headers of the WhatsApp Cloud API to a request. When it
     * expires, the exchange fails with a java.net.http.HttpTimeoutException. 0 or less waits without a timeout. The
     * connect timeout is set on the httpClient.
     */
    public void setRequestTimeout(long requestTimeout) {
        this.requestTimeout = requestTimeout;
    }

    public String getPhoneNumberId() {
        return phoneNumberId;
    }

    /**
     * The ID of the WhatsApp business phone number (not the phone number itself), from the Meta for Developers app
     * dashboard. The messages are sent from this number, and the media are uploaded for it.
     */
    public void setPhoneNumberId(String phoneNumberId) {
        this.phoneNumberId = phoneNumberId;
    }

    public String getRecipient() {
        return recipient;
    }

    /**
     * The WhatsApp ID or phone number to receive a plain-text message. The CamelWhatsAppRecipientPhoneNumberId header
     * overrides this option.
     */
    public void setRecipient(String recipient) {
        this.recipient = recipient;
    }

    public String getBaseUri() {
        return baseUri;
    }

    /**
     * The base URI of the Graph API, for example to test the component against a mock WhatsApp API. If not set, the
     * baseUri of the component is used (https://graph.facebook.com by default).
     */
    public void setBaseUri(String baseUri) {
        this.baseUri = baseUri;
    }

    public String getWebhookVerifyToken() {
        return webhookVerifyToken;
    }

    /**
     * The verify token that is set for the webhook in the Meta for Developers app dashboard. In webhook mode, WhatsApp
     * sends it as hub.verify_token in its verification request, and the hub.challenge is returned only when it matches.
     * If not set, the webhookVerifyToken of the component is used.
     */
    public void setWebhookVerifyToken(String webhookVerifyToken) {
        this.webhookVerifyToken = webhookVerifyToken;
    }

    public String getWebhookPath() {
        return webhookPath;
    }

    /**
     * In webhook mode, the path at which the webhook receives the requests of WhatsApp, when the webhook endpoint has
     * no webhookPath of its own; a leading slash is added when missing, and the webhookBasePath of the webhook
     * endpoint, when set, is put in front of it.
     */
    public void setWebhookPath(String webhookPath) {
        this.webhookPath = webhookPath;
    }

    public String getWebhookSecret() {
        return webhookSecret;
    }

    /**
     * The app secret used to verify the X-Hub-Signature-256 signature of inbound webhook event payloads (from the
     * Meta/WhatsApp app dashboard). An event callback with a missing or invalid signature is rejected with HTTP 403.
     * Required in webhook mode, unless webhookVerification is false.
     */
    public void setWebhookSecret(String webhookSecret) {
        this.webhookSecret = webhookSecret;
    }

    public boolean isWebhookVerification() {
        return webhookVerification;
    }

    /**
     * Whether, in webhook mode, the X-Hub-Signature-256 signature of every event callback is verified with
     * webhookSecret. When true, the webhook route fails to start without webhookSecret. Set it to false to accept event
     * callbacks without verifying their signature, for example in development.
     */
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
