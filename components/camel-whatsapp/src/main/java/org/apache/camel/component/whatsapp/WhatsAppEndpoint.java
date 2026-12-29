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
import java.time.Duration;
import java.util.List;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.webhook.WebhookCapableEndpoint;
import org.apache.camel.component.webhook.WebhookConfiguration;
import org.apache.camel.component.whatsapp.service.WhatsAppServiceRestAPIAdapter;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Send messages to WhatsApp, and receive its events in webhook mode.
 */
@UriEndpoint(firstVersion = "3.19.0", scheme = "whatsapp", title = "WhatsApp", syntax = "whatsapp:phoneNumberId",
             category = {
                     Category.CLOUD, Category.API,
                     Category.CHAT },
             headersClass = WhatsAppConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.TEXT, Carrier.NULL },
                                   description = "In webhook mode (webhook:whatsapp:...), the event that WhatsApp posts, as JSON"
                                                 + " text. The verification request of WhatsApp (a GET) also reaches the route,"
                                                 + " with the hub.challenge as the body, when hub.mode is subscribe and"
                                                 + " hub.verify_token matches webhookVerifyToken; else it is answered with 403"
                                                 + " (or 400 when the parameters are missing) and does not reach the route. An"
                                                 + " event without a valid"
                                                 + " X-Hub-Signature-256 is answered with 403 and does not reach the route, unless"
                                                 + " webhookVerification is false"),
           consumerReply = @BodyType(value = Carrier.ANY,
                                     description = "The body at the end of the route is not sent: an event is answered with an"
                                                   + " empty 200, and the verification request with the hub.challenge"),
           producerIn = @BodyType(value = { Carrier.TEXT, Carrier.POJO, Carrier.NULL },
                                  description = "A String (or body convertible to String) sends a text message to the"
                                                + " recipient endpoint option or CamelWhatsAppRecipientPhoneNumberId header."
                                                + " Alternatively, provide a TextMessageRequest, MediaMessageRequest,"
                                                + " LocationMessageRequest, ContactMessageRequest, InteractiveMessageRequest,"
                                                + " TemplateMessageRequest or UploadMediaRequest. Existing request objects"
                                                + " retain their own recipient. No body sends nothing"),
           producerOut = @BodyType(value = { Carrier.POJO, Carrier.UNCHANGED },
                                   description = "The org.apache.camel.component.whatsapp.model.MessageResponse of WhatsApp, with the ids of the messages sent, or the id"
                                                 + " of the media uploaded. No body is left as it is"))
public class WhatsAppEndpoint extends DefaultEndpoint implements WebhookCapableEndpoint {
    private static final Logger LOG = LoggerFactory.getLogger(WhatsAppEndpoint.class);

    @UriParam
    private WhatsAppConfiguration configuration;

    @UriParam(label = "advanced",
              description = "A custom java.net.http.HttpClient to call the WhatsApp Cloud API. If not set, the client of the"
                            + " component is used, otherwise an HttpClient that prefers HTTP/2 and has a connect timeout of"
                            + " 10 seconds is created when the endpoint starts. Not used when whatsappService is set.")
    private HttpClient httpClient;
    @UriParam(label = "advanced",
              description = "A custom WhatsAppService that sends the messages instead of the built-in WhatsApp Cloud API"
                            + " client. When set, httpClient, baseUri and apiVersion are not used, and authorizationToken is"
                            + " not passed to it.")
    private WhatsAppService whatsappService;

    private WebhookConfiguration webhookConfiguration;

    // whether doStart created the client and the service: only those are shut down and reset by doStop, the ones set
    // by the user are kept
    private boolean createdHttpClient;
    private boolean createdWhatsappService;

    public WhatsAppEndpoint(String endpointUri, Component component, WhatsAppConfiguration configuration, HttpClient client) {
        super(endpointUri, component);
        this.configuration = configuration;
        this.httpClient = client;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (whatsappService == null) {
            if (httpClient == null) {
                httpClient = HttpClient.newBuilder().version(HttpClient.Version.HTTP_2).connectTimeout(Duration.ofSeconds(10))
                        .build();
                createdHttpClient = true;
            }
            whatsappService = new WhatsAppServiceRestAPIAdapter(
                    httpClient, configuration.getBaseUri(), configuration.getApiVersion(), configuration.getPhoneNumberId(),
                    configuration.getAuthorizationToken(), Duration.ofMillis(configuration.getRequestTimeout()));
            createdWhatsappService = true;
        }
        LOG.debug("client {}", httpClient);
        LOG.debug("whatsappService {}", whatsappService);
    }

    @Override
    protected void doStop() throws Exception {
        super.doStop();
        // the service uses the client, so a new one is created with the new client on the next start
        if (createdWhatsappService) {
            whatsappService = null;
            createdWhatsappService = false;
        }
        if (createdHttpClient) {
            // not close(), which waits for the requests in flight, forever when there is no requestTimeout: the routes
            // have already had their chance to complete them
            httpClient.shutdownNow();
            httpClient = null;
            createdHttpClient = false;
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        return new WhatsAppProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Use webhook component to wrap this endpoint");
    }

    @Override
    public Processor createWebhookHandler(Processor next) {
        if (!configuration.isWebhookVerification()) {
            LOG.warn("Webhook signature verification is disabled (webhookVerification=false): the events posted to {} are"
                     + " not verified",
                    this);
        } else if (ObjectHelper.isEmpty(configuration.getWebhookSecret())) {
            throw new IllegalArgumentException(
                    "webhookSecret must be configured in webhook mode: it is the app secret of the Meta app dashboard, used to"
                                               + " verify the X-Hub-Signature-256 signature of the events. Set"
                                               + " webhookVerification=false to accept the events without verifying them");
        }
        return new WhatsAppWebhookProcessor(next, configuration);
    }

    @Override
    public List<String> getWebhookMethods() {
        return List.of("POST", "GET");
    }

    @Override
    public void registerWebhook() throws Exception {
    }

    @Override
    public void setWebhookConfiguration(WebhookConfiguration webhookConfiguration) {
        // the webhookPath of the webhook endpoint wins over the one of WhatsApp
        if (webhookConfiguration.getWebhookPath() == null) {
            webhookConfiguration.setWebhookPath(configuration.getWebhookPath());
        }
        this.webhookConfiguration = webhookConfiguration;
    }

    @Override
    public void unregisterWebhook() throws Exception {
    }

    public WhatsAppConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(WhatsAppConfiguration configuration) {
        this.configuration = configuration;
    }

    public WhatsAppService getWhatsappService() {
        return whatsappService;
    }

    /**
     * A custom WhatsAppService that sends the messages instead of the built-in WhatsApp Cloud API client. When set,
     * httpClient, baseUri and apiVersion are not used, and authorizationToken is not passed to it.
     */
    public void setWhatsappService(WhatsAppService whatsappService) {
        this.whatsappService = whatsappService;
    }

    public HttpClient getHttpClient() {
        return httpClient;
    }

    /**
     * A custom java.net.http.HttpClient to call the WhatsApp Cloud API. If not set, the client of the component is
     * used, otherwise an HttpClient that prefers HTTP/2 and has a connect timeout of 10 seconds is created when the
     * endpoint starts. Not used when whatsappService is set.
     */
    public void setHttpClient(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    public WebhookConfiguration getWebhookConfiguration() {
        return webhookConfiguration;
    }
}
