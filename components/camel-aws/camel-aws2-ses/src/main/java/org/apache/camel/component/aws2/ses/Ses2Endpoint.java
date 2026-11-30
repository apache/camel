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
package org.apache.camel.component.aws2.ses;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.aws2.ses.client.Ses2ClientFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import software.amazon.awssdk.services.ses.SesClient;

/**
 * Send emails through Amazon Simple Email Service (SES).
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "aws2-ses", title = "AWS Simple Email Service (SES)", syntax = "aws2-ses:from",
             producerOnly = true, category = { Category.CLOUD, Category.MAIL }, headersClass = Ses2Constants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE },
                                  description = "The text of the mail, or its HTML with the CamelAwsSesHtmlEmail header set to"
                                                + " true: bytes, a stream or a file are read as text, and a Map or a POJO is"
                                                + " sent as its toString(), so marshal it first. A jakarta.mail Message or a"
                                                + " RawMessage is sent as a raw mail as it is, a SendRawEmailRequest is sent as"
                                                + " the request, and no body fails"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   description = "Unchanged, with the id of the mail in the CamelAwsSesMessageId header"))
public class Ses2Endpoint extends DefaultEndpoint implements EndpointServiceLocation {

    private SesClient sesClient;

    @UriParam
    private Ses2Configuration configuration;

    public Ses2Endpoint(String uri, Component component, Ses2Configuration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public Ses2Component getComponent() {
        return (Ses2Component) super.getComponent();
    }

    @Override
    public void doStart() throws Exception {
        super.doStart();
        sesClient = ObjectHelper.isNotEmpty(configuration.getAmazonSESClient())
                ? configuration.getAmazonSESClient()
                : Ses2ClientFactory.getSesClient(configuration);
    }

    @Override
    public void doStop() throws Exception {
        if (ObjectHelper.isEmpty(configuration.getAmazonSESClient())) {
            if (ObjectHelper.isNotEmpty(sesClient)) {
                sesClient.close();
            }
        }
        super.doStop();
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new Ses2Producer(this);
    }

    public Ses2Configuration getConfiguration() {
        return configuration;
    }

    public SesClient getSESClient() {
        return sesClient;
    }

    @Override
    public String getServiceUrl() {
        if (!configuration.isOverrideEndpoint()) {
            if (ObjectHelper.isNotEmpty(configuration.getRegion())) {
                return configuration.getRegion();
            }
        } else if (ObjectHelper.isNotEmpty(configuration.getUriEndpointOverride())) {
            return configuration.getUriEndpointOverride();
        }
        return null;
    }

    @Override
    public String getServiceProtocol() {
        return "ses";
    }
}
