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
package org.apache.camel.component.google.bigquery.unit;

import java.util.Map;

import com.google.cloud.bigquery.BigQuery;
import com.google.cloud.bigquery.InsertAllRequest;
import com.google.cloud.bigquery.InsertAllResponse;
import com.google.cloud.bigquery.TableId;
import org.apache.camel.component.google.bigquery.GoogleBigQueryComponent;
import org.apache.camel.component.google.bigquery.GoogleBigQueryConnectionFactory;
import org.apache.camel.component.google.bigquery.GoogleBigQueryEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that the projectId and datasetId of the component are the defaults of the endpoints that leave them empty in
 * their URI.
 */
class GoogleBigQueryComponentDefaultsTest extends CamelTestSupport {

    private final BigQuery bigquery = mock(BigQuery.class);

    @BeforeEach
    void configureComponent() {
        when(bigquery.insertAll(any(InsertAllRequest.class))).thenReturn(mock(InsertAllResponse.class));
        GoogleBigQueryComponent component = context.getComponent("google-bigquery", GoogleBigQueryComponent.class);
        component.setConnectionFactory(new GoogleBigQueryConnectionFactory(bigquery));
        component.setProjectId("component-project");
        component.setDatasetId("component_dataset");
    }

    @Test
    void anEmptyProjectIdIsTheOneOfTheComponent() {
        String uri = "google-bigquery::my_dataset:my_table";
        GoogleBigQueryEndpoint endpoint = context.getEndpoint(uri, GoogleBigQueryEndpoint.class);
        assertThat(endpoint.getConfiguration().getProjectId()).isEqualTo("component-project");
        assertThat(endpoint.getConfiguration().getDatasetId()).isEqualTo("my_dataset");

        assertThat(insertInto(uri)).isEqualTo(TableId.of("component-project", "my_dataset", "my_table"));
    }

    @Test
    void anEmptyDatasetIdIsTheOneOfTheComponent() {
        String uri = "google-bigquery:my-project::my_table";
        GoogleBigQueryEndpoint endpoint = context.getEndpoint(uri, GoogleBigQueryEndpoint.class);
        assertThat(endpoint.getConfiguration().getProjectId()).isEqualTo("my-project");
        assertThat(endpoint.getConfiguration().getDatasetId()).isEqualTo("component_dataset");

        assertThat(insertInto(uri)).isEqualTo(TableId.of("my-project", "component_dataset", "my_table"));
    }

    @Test
    void bothEmptyAreTheOnesOfTheComponent() {
        String uri = "google-bigquery:::my_table";

        assertThat(insertInto(uri)).isEqualTo(TableId.of("component-project", "component_dataset", "my_table"));
    }

    @Test
    void theProjectAndDatasetOfTheUriWin() {
        String uri = "google-bigquery:my-project:my_dataset:my_table";
        GoogleBigQueryEndpoint endpoint = context.getEndpoint(uri, GoogleBigQueryEndpoint.class);
        assertThat(endpoint.getConfiguration().getProjectId()).isEqualTo("my-project");
        assertThat(endpoint.getConfiguration().getDatasetId()).isEqualTo("my_dataset");

        assertThat(insertInto(uri)).isEqualTo(TableId.of("my-project", "my_dataset", "my_table"));
    }

    private TableId insertInto(String uri) {
        template.sendBody(uri, Map.of("id", 1));

        ArgumentCaptor<InsertAllRequest> request = ArgumentCaptor.forClass(InsertAllRequest.class);
        verify(bigquery).insertAll(request.capture());
        return request.getValue().getTable();
    }
}
