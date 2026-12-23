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
package org.apache.camel.component.google.bigquery;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

@Component("google-bigquery")
public class GoogleBigQueryComponent extends DefaultComponent {

    @Metadata(description = "The ID of the Google Cloud project for the endpoints that leave the projectId of their URI"
                            + " empty, such as google-bigquery::mydataset:mytable.")
    private String projectId;

    @Metadata(description = "The ID of the BigQuery dataset for the endpoints that leave the datasetId of their URI empty,"
                            + " such as google-bigquery:myproject::mytable.")
    private String datasetId;

    @Metadata
    private GoogleBigQueryConfiguration configuration;

    @Metadata(description = "The org.apache.camel.component.google.bigquery.GoogleBigQueryConnectionFactory that provides the"
                            + " BigQuery client for the endpoints that do not set their own connectionFactory.",
              autowired = true)
    private GoogleBigQueryConnectionFactory connectionFactory;

    public GoogleBigQueryComponent() {
    }

    public GoogleBigQueryComponent(GoogleBigQueryConfiguration configuration) {
        this.configuration = configuration;
    }

    public GoogleBigQueryComponent(CamelContext camelContext) {
        super(camelContext);
    }

    // Endpoint represents a single table
    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String[] parts = remaining.split(":");

        if (parts.length < 2) {
            throw new IllegalArgumentException("Google BigQuery Endpoint format \"projectId:datasetId:tableName\"");
        }

        GoogleBigQueryConfiguration conf = configuration != null ? configuration.copy() : new GoogleBigQueryConfiguration();
        conf.parseRemaining(remaining);
        if (conf.getConnectionFactory() == null) {
            // the connection factory of the component, unless the endpoint has its own
            conf.setConnectionFactory(connectionFactory);
        }

        GoogleBigQueryEndpoint endpoint = new GoogleBigQueryEndpoint(uri, this, conf);
        setProperties(endpoint, parameters);
        // the project and dataset of the component, for an endpoint that leaves them empty in its URI
        if (ObjectHelper.isEmpty(conf.getProjectId())) {
            conf.setProjectId(projectId);
        }
        if (ObjectHelper.isEmpty(conf.getDatasetId())) {
            conf.setDatasetId(datasetId);
        }
        return endpoint;
    }

    public String getProjectId() {
        return projectId;
    }

    /**
     * The ID of the Google Cloud project for the endpoints that leave the projectId of their URI empty, such as
     * google-bigquery::mydataset:mytable.
     */
    public void setProjectId(String projectId) {
        this.projectId = projectId;
    }

    public String getDatasetId() {
        return datasetId;
    }

    /**
     * The ID of the BigQuery dataset for the endpoints that leave the datasetId of their URI empty, such as
     * google-bigquery:myproject::mytable.
     */
    public void setDatasetId(String datasetId) {
        this.datasetId = datasetId;
    }

    public GoogleBigQueryConnectionFactory getConnectionFactory() {
        return connectionFactory;
    }

    /**
     * The org.apache.camel.component.google.bigquery.GoogleBigQueryConnectionFactory that provides the BigQuery client
     * for the endpoints that do not set their own connectionFactory.
     */
    public void setConnectionFactory(GoogleBigQueryConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public GoogleBigQueryConfiguration getConfiguration() {
        return configuration;
    }
}
