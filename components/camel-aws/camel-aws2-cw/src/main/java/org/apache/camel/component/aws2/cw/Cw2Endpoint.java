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
package org.apache.camel.component.aws2.cw;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Component;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.aws2.cw.client.Cw2ClientFactory;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.ObjectHelper;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;

/**
 * Send metric data to Amazon CloudWatch, list metrics and describe alarms.
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "aws2-cw", title = "AWS CloudWatch", syntax = "aws2-cw:namespace",
             producerOnly = true, category = { Category.CLOUD, Category.MONITORING }, headersClass = Cw2Constants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "putMetricData sends a body that is a MetricDatum of the AWS SDK or a"
                                                + " collection or an array of them, and an empty one or one with another"
                                                + " element fails; with another body the metric comes from the"
                                                + " CamelAwsCwMetric* headers or the name, value and unit options. The other"
                                                + " operations do not use the body"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = {
                                           @BodyType.When(option = "operation", value = "listMetrics", carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.cloudwatch.model.ListMetricsResponse"),
                                           @BodyType.When(option = "operation", value = "describeAlarms",
                                                          carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.cloudwatch.model.DescribeAlarmsResponse"),
                                           @BodyType.When(option = "operation", value = "describeAlarmsForMetric",
                                                          carriers = Carrier.POJO,
                                                          javaType = "software.amazon.awssdk.services.cloudwatch.model.DescribeAlarmsForMetricResponse") },
                                   description = "Unchanged after putMetricData, the default. The response of the AWS SDK for"
                                                 + " listMetrics, describeAlarms and describeAlarmsForMetric"))
public class Cw2Endpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriParam
    private Cw2Configuration configuration;
    private CloudWatchClient cloudWatchClient;

    public Cw2Endpoint(String uri, Component component, Cw2Configuration configuration) {
        super(uri, component);
        this.configuration = configuration;
    }

    @Override
    public Cw2Component getComponent() {
        return (Cw2Component) super.getComponent();
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new Cw2Producer(this);
    }

    @Override
    public void doInit() throws Exception {
        super.doInit();

        cloudWatchClient = ObjectHelper.isNotEmpty(configuration.getAmazonCwClient())
                ? configuration.getAmazonCwClient() : Cw2ClientFactory.getCloudWatchClient(configuration);
    }

    @Override
    public void doStop() throws Exception {
        if (ObjectHelper.isEmpty(configuration.getAmazonCwClient())) {
            if (ObjectHelper.isNotEmpty(cloudWatchClient)) {
                cloudWatchClient.close();
            }
        }
        super.doStop();
    }

    public Cw2Configuration getConfiguration() {
        return configuration;
    }

    public void setConfiguration(Cw2Configuration configuration) {
        this.configuration = configuration;
    }

    public void setCloudWatchClient(CloudWatchClient cloudWatchClient) {
        this.cloudWatchClient = cloudWatchClient;
    }

    public CloudWatchClient getCloudWatchClient() {
        return cloudWatchClient;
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
        return "cloudwatch";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (ObjectHelper.isNotEmpty(configuration.getNamespace())) {
            return Map.of("namespace", configuration.getNamespace());
        }
        return null;
    }
}
