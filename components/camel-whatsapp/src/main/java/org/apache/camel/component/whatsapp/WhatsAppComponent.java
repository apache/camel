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

import java.net.http.HttpClient;
import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

@Component("whatsapp")
public class WhatsAppComponent extends DefaultComponent {

    public static final String API_DEFAULT_URL = "https://graph.facebook.com";
    public static final String API_DEFAULT_VERSION = "v27.0";

    @Deprecated
    @Metadata(description = "The ID of the WhatsApp business phone number.")
    private String phoneNumberId;
    @Metadata(label = "security", security = "secret",
              description = "The access token from the Meta for Developers app dashboard, sent as a Bearer token with every"
                            + " request to the WhatsApp Cloud API. Used by the endpoints that do not set their own"
                            + " authorizationToken.")
    private String authorizationToken;

    @Metadata(label = "advanced",
              description = "A custom java.net.http.HttpClient that the endpoints use to call the WhatsApp Cloud API, unless"
                            + " an endpoint sets its own httpClient. If not set, each endpoint creates an HttpClient that"
                            + " prefers HTTP/2 and has a connect timeout of 10 seconds.")
    private HttpClient client;
    @Metadata(label = "advanced", defaultValue = API_DEFAULT_URL,
              description = "The base URI of the Graph API, for example to test the component against a mock WhatsApp API."
                            + " The requests go to baseUri/apiVersion/phoneNumberId/messages, and media uploads to"
                            + " .../media. Used by the endpoints that do not set their own baseUri.")
    private String baseUri = API_DEFAULT_URL;
    @Metadata(label = "advanced", defaultValue = API_DEFAULT_VERSION,
              description = "The version of the Graph API, put in the request URI after baseUri, for example v27.0. Used by"
                            + " the endpoints that do not set their own apiVersion.")
    private String apiVersion = API_DEFAULT_VERSION;
    @Metadata(description = "The verify token that is set for the webhook in the Meta for Developers app dashboard. In"
                            + " webhook mode, WhatsApp sends it as hub.verify_token in its verification request, and the"
                            + " hub.challenge is returned only when it matches. Used by the endpoints that do not set their"
                            + " own webhookVerifyToken.",
              label = "advanced", security = "secret")
    private String webhookVerifyToken;

    public WhatsAppComponent() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        WhatsAppConfiguration configuration = new WhatsAppConfiguration();

        // the defaults of the endpoint, which the endpoint options override in setProperties below
        configuration.setBaseUri(baseUri);
        configuration.setApiVersion(apiVersion);
        configuration.setWebhookVerifyToken(webhookVerifyToken);
        configuration.setAuthorizationToken(authorizationToken);

        if (remaining.endsWith("/")) {
            remaining = remaining.substring(0, remaining.length() - 1);
        }
        configuration.setPhoneNumberId(remaining);

        WhatsAppEndpoint endpoint = new WhatsAppEndpoint(uri, this, configuration, client);

        setProperties(endpoint, parameters);

        if (ObjectHelper.isEmpty(endpoint.getConfiguration().getAuthorizationToken())) {
            throw new IllegalArgumentException(
                    "AuthorizationToken must be configured on either component or endpoint for whatsapp: " + uri);
        }

        return endpoint;
    }

    @Deprecated
    public String getPhoneNumberId() {
        return phoneNumberId;
    }

    /**
     * The ID of the WhatsApp business phone number.
     */
    @Deprecated
    @Metadata(deprecationNote = "Not used: the phone number ID is taken from the endpoint URI, as the phoneNumberId path"
                                + " parameter.")
    public void setPhoneNumberId(String phoneNumberId) {
        this.phoneNumberId = phoneNumberId;
    }

    public String getAuthorizationToken() {
        return authorizationToken;
    }

    /**
     * The access token from the Meta for Developers app dashboard, sent as a Bearer token with every request to the
     * WhatsApp Cloud API. Used by the endpoints that do not set their own authorizationToken.
     */
    public void setAuthorizationToken(String authorizationToken) {
        this.authorizationToken = authorizationToken;
    }

    public HttpClient getClient() {
        return client;
    }

    /**
     * A custom java.net.http.HttpClient that the endpoints use to call the WhatsApp Cloud API, unless an endpoint sets
     * its own httpClient. If not set, each endpoint creates an HttpClient that prefers HTTP/2 and has a connect timeout
     * of 10 seconds.
     */
    public void setClient(HttpClient client) {
        this.client = client;
    }

    public String getBaseUri() {
        return baseUri;
    }

    /**
     * The base URI of the Graph API, for example to test the component against a mock WhatsApp API. The requests go to
     * baseUri/apiVersion/phoneNumberId/messages, and media uploads to .../media. Used by the endpoints that do not set
     * their own baseUri.
     */
    public void setBaseUri(String baseUri) {
        this.baseUri = baseUri;
    }

    public String getApiVersion() {
        return apiVersion;
    }

    /**
     * The version of the Graph API, put in the request URI after baseUri, for example v27.0. Used by the endpoints that
     * do not set their own apiVersion.
     */
    public void setApiVersion(String apiVersion) {
        this.apiVersion = apiVersion;
    }

    public String getWebhookVerifyToken() {
        return webhookVerifyToken;
    }

    /**
     * The verify token that is set for the webhook in the Meta for Developers app dashboard. In webhook mode, WhatsApp
     * sends it as hub.verify_token in its verification request, and the hub.challenge is returned only when it matches.
     * Used by the endpoints that do not set their own webhookVerifyToken.
     */
    public void setWebhookVerifyToken(String webhookVerifyToken) {
        this.webhookVerifyToken = webhookVerifyToken;
    }
}
