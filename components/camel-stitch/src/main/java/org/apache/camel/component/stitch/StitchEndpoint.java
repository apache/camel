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
package org.apache.camel.component.stitch;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.stitch.client.StitchClient;
import org.apache.camel.component.stitch.client.StitchClientBuilder;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;

/**
 * Send batches of records to the Stitch Import API, which loads them into a table of the destination data warehouse.
 */
@UriEndpoint(firstVersion = "3.8.0", scheme = "stitch", title = "Stitch",
             syntax = "stitch:tableName", producerOnly = true, category = {
                     Category.CLOUD, Category.API, Category.SAAS, Category.BIGDATA },
             headersClass = StitchConstants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.POJO, Carrier.MAP, Carrier.LIST },
                                  description = "A StitchRequestBody, a StitchMessage, a Map of the Stitch batch JSON"
                                                + " (table_name, schema, messages, key_names as a list or a comma separated"
                                                + " String), or a List of"
                                                + " StitchMessage, Map of a message, StitchRequestBody, Message or Exchange."
                                                + " Text, bytes, a stream or no body fails. The tableName, keyNames and schema"
                                                + " options or headers set the rest of the batch"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String",
                                   description = "The message of the response of Stitch, empty when it has none; the HTTP"
                                                 + " status code, the status and the response headers are in the"
                                                 + " CamelStitchCode, CamelStitchStatus and CamelStitchHeaders headers"))
public class StitchEndpoint extends DefaultEndpoint {

    @UriParam
    private StitchConfiguration configuration = new StitchConfiguration();

    private StitchClient stitchClient;

    public StitchEndpoint() {
    }

    public StitchEndpoint(final String uri, final Component component, final StitchConfiguration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();

        // since HttpClient.create() will create a pooled a connection when is called, hence placed in doStart
        if (stitchClient == null) {
            stitchClient
                    = configuration.getStitchClient() != null ? configuration.getStitchClient() : createClient(configuration);
        }
    }

    @Override
    public Producer createProducer() throws Exception {
        return new StitchProducer(this);
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Stitch component does not support consumer operations.");
    }

    @Override
    protected void doStop() throws Exception {
        // only close if it is created by the endpoint
        if (ObjectHelper.isEmpty(configuration.getStitchClient()) && stitchClient != null) {
            stitchClient.close();
            // create a new client when the endpoint is started again
            stitchClient = null;
        }

        super.doStop();
    }

    /**
     * The component configurations
     */
    public StitchConfiguration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(StitchConfiguration configuration) {
        this.configuration = configuration;
    }

    public StitchClient getStitchClient() {
        return stitchClient;
    }

    public void setStitchClient(StitchClient stitchClient) {
        this.stitchClient = stitchClient;
    }

    private StitchClient createClient(final StitchConfiguration configuration) {
        return StitchClientBuilder.builder()
                .withRegion(configuration.getRegion())
                .withToken(configuration.getToken())
                .withHttpClient(configuration.getHttpClient())
                .withConnectionProvider(configuration.getConnectionProvider())
                .build();
    }
}
