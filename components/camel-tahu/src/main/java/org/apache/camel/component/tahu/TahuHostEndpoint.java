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
package org.apache.camel.component.tahu;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriPath;
import org.apache.camel.util.ObjectHelper;

/**
 * Receive Sparkplug B messages and metrics from MQTT servers as a Host Application using Eclipse Tahu.
 */
@UriEndpoint(firstVersion = "4.8.0",
             scheme = TahuConstants.HOST_APP_SCHEME,
             title = "Tahu Host Application",
             syntax = TahuConstants.HOST_APP_ENDPOINT_URI_SYNTAX,
             consumerOnly = true,
             category = { Category.MESSAGING, Category.IOT, Category.MONITORING },
             headersClass = TahuConstants.class)
@BodyTypes(consumerOut = @BodyType(value = { Carrier.NULL, Carrier.BYTES },
                                   description = "The body of the Sparkplug payload as a byte array when it has one, else"
                                                 + " no body, as for most messages and for the exchange of each metric. The"
                                                 + " metrics are the CamelTahuMetric.<name> headers, each a Tahu Metric"))
@Metadata(excludeProperties = "rebirthDebounceDelay")
public class TahuHostEndpoint extends TahuDefaultEndpoint {

    @UriPath(label = "consumer",
             description = "The Sparkplug host ID of the Host Application. An Edge Node that has this ID in its"
                           + " primaryHostId option waits for this Host Application to be online.")
    @Metadata(applicableFor = TahuConstants.HOST_APP_SCHEME, required = true)
    private final String hostId;

    TahuHostEndpoint(String uri, TahuHostComponent component, TahuConfiguration configuration, String hostId) {
        super(uri, component, configuration);

        this.hostId = hostId;

    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        TahuHostConsumer consumer = new TahuHostConsumer(this, processor, ObjectHelper.notNullOrEmpty(hostId, "hostId"));
        configureConsumer(consumer);
        return consumer;
    }

    @Override
    public Producer createProducer() throws Exception {
        throw new UnsupportedOperationException("Cannot produce from this endpoint");
    }

    public String getHostId() {
        return hostId;
    }

    /**
     * Only an Edge Node endpoint of tahu-edge uses rebirthDebounceDelay, so it is not an option of tahu-host. The
     * setter is kept so that an existing tahu-host URI with the option still starts; the value is not used.
     *
     * @deprecated tahu-host does not use rebirthDebounceDelay: remove it from the endpoint
     */
    @Deprecated(since = "4.25.0")
    public void setRebirthDebounceDelay(long rebirthDebounceDelay) {
        getConfiguration().setRebirthDebounceDelay(rebirthDebounceDelay);
    }

}
