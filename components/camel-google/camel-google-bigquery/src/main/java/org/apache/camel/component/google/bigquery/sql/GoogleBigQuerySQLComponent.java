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
package org.apache.camel.component.google.bigquery.sql;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.google.bigquery.GoogleBigQueryConnectionFactory;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

@Component("google-bigquery-sql")
public class GoogleBigQuerySQLComponent extends DefaultComponent {

    @Metadata(description = "The ID of the Google Cloud project for the endpoints that leave the projectId of their URI"
                            + " empty, such as google-bigquery-sql::classpath:query.sql.")
    private String projectId;

    @Metadata
    private GoogleBigQuerySQLConfiguration configuration;

    @Metadata(description = "The org.apache.camel.component.google.bigquery.GoogleBigQueryConnectionFactory that provides the"
                            + " BigQuery client for the endpoints that do not set their own connectionFactory.",
              autowired = true)
    private GoogleBigQueryConnectionFactory connectionFactory;

    public GoogleBigQuerySQLComponent() {
    }

    public GoogleBigQuerySQLComponent(GoogleBigQuerySQLConfiguration configuration) {
        this.configuration = configuration;
    }

    public GoogleBigQuerySQLComponent(CamelContext camelContext) {
        super(camelContext);
    }

    // Endpoint represents a single table
    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String[] parts = remaining.split(":");

        if (parts.length < 2) {
            throw new IllegalArgumentException("Google BigQuery Endpoint format \"projectId:<query>\"");
        }

        GoogleBigQuerySQLConfiguration conf
                = configuration != null ? configuration.copy() : new GoogleBigQuerySQLConfiguration();
        conf.parseRemaining(remaining);
        if (conf.getConnectionFactory() == null) {
            // the connection factory of the component, unless the endpoint has its own
            conf.setConnectionFactory(connectionFactory);
        }

        GoogleBigQuerySQLEndpoint endpoint = new GoogleBigQuerySQLEndpoint(uri, this, conf);
        setProperties(endpoint, parameters);
        // the project of the component, for an endpoint that leaves it empty in its URI
        if (ObjectHelper.isEmpty(conf.getProjectId())) {
            conf.setProjectId(projectId);
        }
        return endpoint;
    }

    public String getProjectId() {
        return projectId;
    }

    /**
     * The ID of the Google Cloud project for the endpoints that leave the projectId of their URI empty, such as
     * google-bigquery-sql::classpath:query.sql.
     */
    public void setProjectId(String projectId) {
        this.projectId = projectId;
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

    public GoogleBigQuerySQLConfiguration getConfiguration() {
        return configuration;
    }
}
