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
package org.apache.camel.component.workday;

import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.workday.producer.WorkdayCommonAPIProducer;
import org.apache.camel.component.workday.producer.WorkdayDefaultProducer;
import org.apache.camel.component.workday.producer.WorkdayReportProducer;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;

/**
 * Read custom reports through Workday Report-as-a-Service (RaaS) and resources of the Workday REST API.
 */
@UriEndpoint(firstVersion = "3.1.0", scheme = "workday", title = "Workday", syntax = "workday:entity:path", producerOnly = true,
             category = { Category.CLOUD, Category.API, Category.SAAS }, headersClass = WorkdayDefaultProducer.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The body is not read: the report or the API resource is the path, and the"
                                                + " report parameters are the other options of the endpoint"),
           producerOut = @BodyType(value = Carrier.TEXT, javaType = "java.lang.String", format = "json",
                                   description = "The JSON that Workday answers, as text: the report (in the reportFormat) or"
                                                 + " the API resource; unmarshal it to work with its fields. The URL called is in"
                                                 + " the CamelWorkdayURL header"))
public class WorkdayEndpoint extends DefaultEndpoint implements EndpointServiceLocation {

    @UriParam
    private WorkdayConfiguration workdayConfiguration;

    private PoolingHttpClientConnectionManager defaultConnectionManager;

    public WorkdayEndpoint() {
    }

    public WorkdayEndpoint(String uri, WorkdayComponent component, WorkdayConfiguration configuration) {
        super(uri, component);
        this.workdayConfiguration = configuration;
    }

    @Override
    protected void doStart() throws Exception {
        super.doStart();
        if (workdayConfiguration.getHttpConnectionManager() == null) {
            // the default pool of this endpoint, closed when the endpoint stops
            defaultConnectionManager = new PoolingHttpClientConnectionManager();
            workdayConfiguration.setHttpConnectionManager(defaultConnectionManager);
        }
    }

    @Override
    protected void doStop() throws Exception {
        if (defaultConnectionManager != null) {
            if (workdayConfiguration.getHttpConnectionManager() == defaultConnectionManager) {
                workdayConfiguration.setHttpConnectionManager(null);
            }
            defaultConnectionManager.close();
            defaultConnectionManager = null;
        }
        super.doStop();
    }

    @Override
    public String getServiceUrl() {
        return workdayConfiguration.getHost();
    }

    @Override
    public String getServiceProtocol() {
        return "rest";
    }

    @Override
    public Map<String, String> getServiceMetadata() {
        if (workdayConfiguration.getClientId() != null) {
            return Map.of("clientId", workdayConfiguration.getClientId());
        }
        return null;
    }

    public Producer createProducer() throws Exception {
        switch (workdayConfiguration.getEntity()) {
            case report:
                return new WorkdayReportProducer(this);
            case commonAPI:
                return new WorkdayCommonAPIProducer(this);
            default:
                throw new UnsupportedOperationException(
                        String.format("Workday producer %s is not implemented", workdayConfiguration.getEntity()));
        }
    }

    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("Workday consumer is not implemented.");
    }

    @Override
    public boolean isLenientProperties() {
        return true;
    }

    public WorkdayConfiguration getWorkdayConfiguration() {
        return workdayConfiguration;
    }

    public void setWorkdayConfiguration(WorkdayConfiguration workdayConfiguration) {
        this.workdayConfiguration = workdayConfiguration;
    }
}
