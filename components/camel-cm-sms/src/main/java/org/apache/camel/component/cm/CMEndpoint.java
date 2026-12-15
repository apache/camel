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
package org.apache.camel.component.cm;

import java.util.UUID;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.ExchangePattern;
import org.apache.camel.Processor;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.StringHelper;
import org.apache.hc.client5.http.classic.HttpClient;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;

/**
 * Send SMS messages via the <a href="https://www.cm.com/">CM.com</a> SMS Gateway.
 */
@UriEndpoint(firstVersion = "2.18.0", scheme = "cm-sms", title = "CM SMS Gateway", syntax = "cm-sms:host",
             category = { Category.MOBILE }, producerOnly = true)
@BodyTypes(producerIn = @BodyType(value = Carrier.POJO, javaType = "org.apache.camel.component.cm.client.SMSMessage",
                                  description = "The SMS as an org.apache.camel.component.cm.client.SMSMessage with"
                                                + " the text and the E.164 phone number; text, a Map or no body"
                                                + " fails. A message that fails its validation, such as a phone"
                                                + " number not in E.164 form, fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "The body is left as it was; the call returns nothing and a"
                                                 + " rejected message fails the exchange"))
public class CMEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriPath(description = "The host name and path of the CM.com SMS gateway, without a scheme, such as"
                           + " sgw01.cm.nl/gateway.ashx. The component prepends https:// and sends each message with an"
                           + " HTTP POST to this URL.")
    @Metadata(required = true)
    private String host;
    @UriParam
    private CMConfiguration configuration = new CMConfiguration();
    private final CloseableHttpClient httpClient = HttpClientBuilder.create().build();

    public CMEndpoint(final String uri, final CMComponent component) {
        super(uri, component);
        setExchangePattern(ExchangePattern.InOut);
    }

    /**
     * Provides a channel on which clients can send Messages to a CM Endpoint
     */
    @Override
    public CMProducer createProducer() throws Exception {
        final CMConfiguration config = getConfiguration();

        // This is the camel exchange processor. Allows to send messages to CM
        // API.
        // TODO: Should i provide a CMSender factory? Dynamically choose
        // CMSender implementation? Sending strategy?
        // Consider:
        // 1. single - Single Message strategy.
        // 2. Multi - CM Api supports to 1000 messages per call.
        // 3. sliding - sliding window? 1000 messages or time threshold?
        // 4. mocked - in order to fake cm responses

        // CMConstants.DEFAULT_SCHEME + host is a valid URL. It was previously checked

        String token = config.getProductToken();
        StringHelper.notEmpty(token, "productToken");

        UUID uuid = UUID.fromString(token);
        return new CMProducer(this, new CMSenderOneMessageImpl(httpClient, getCMUrl(), uuid));
    }

    @Override
    public Consumer createConsumer(final Processor processor) throws Exception {
        throw new UnsupportedOperationException("Consumer not supported");
    }

    @Override
    public String getServiceUrl() {
        return host;
    }

    @Override
    public String getServiceProtocol() {
        return "http";
    }

    public CMConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(final CMConfiguration configuration) {
        this.configuration = configuration;
    }

    public String getCMUrl() {
        return CMConstants.DEFAULT_SCHEME + host;
    }

    @Override
    public CMComponent getComponent() {
        return (CMComponent) super.getComponent();
    }

    @Override
    protected void doStop() throws Exception {
        httpClient.close();
    }

    public HttpClient getHttpClient() {
        return httpClient;
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name and path of the CM.com SMS gateway, without a scheme, such as sgw01.cm.nl/gateway.ashx. The
     * component prepends https:// and sends each message with an HTTP POST to this URL.
     */
    public void setHost(final String host) {
        this.host = host;
    }
}
