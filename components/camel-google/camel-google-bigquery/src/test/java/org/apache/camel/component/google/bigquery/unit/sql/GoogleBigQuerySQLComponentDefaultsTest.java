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
package org.apache.camel.component.google.bigquery.unit.sql;

import com.google.cloud.bigquery.BigQuery;
import com.google.cloud.bigquery.Job;
import com.google.cloud.bigquery.JobInfo;
import com.google.cloud.bigquery.JobStatistics;
import org.apache.camel.component.google.bigquery.GoogleBigQueryConnectionFactory;
import org.apache.camel.component.google.bigquery.sql.GoogleBigQuerySQLComponent;
import org.apache.camel.component.google.bigquery.sql.GoogleBigQuerySQLEndpoint;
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
 * Verifies that the projectId of the component is the default of the endpoints that leave it empty in their URI.
 */
class GoogleBigQuerySQLComponentDefaultsTest extends CamelTestSupport {

    private final BigQuery bigquery = mock(BigQuery.class);

    @BeforeEach
    void configureComponent() throws Exception {
        Job job = mock(Job.class);
        JobStatistics.QueryStatistics statistics = mock(JobStatistics.QueryStatistics.class);
        when(bigquery.create(any(JobInfo.class))).thenReturn(job);
        when(job.waitFor()).thenReturn(job);
        when(job.getStatistics()).thenReturn(statistics);
        when(statistics.getStatementType()).thenReturn(JobStatistics.QueryStatistics.StatementType.DELETE);
        when(statistics.getNumDmlAffectedRows()).thenReturn(1L);

        GoogleBigQuerySQLComponent component = context.getComponent("google-bigquery-sql", GoogleBigQuerySQLComponent.class);
        component.setConnectionFactory(new GoogleBigQueryConnectionFactory(bigquery));
        component.setProjectId("component-project");
    }

    @Test
    void anEmptyProjectIdIsTheOneOfTheComponent() {
        String uri = "google-bigquery-sql::delete from my_dataset.my_table where id = 1";
        GoogleBigQuerySQLEndpoint endpoint = context.getEndpoint(uri, GoogleBigQuerySQLEndpoint.class);
        assertThat(endpoint.getConfiguration().getProjectId()).isEqualTo("component-project");
        assertThat(endpoint.getConfiguration().getQueryString()).isEqualTo("delete from my_dataset.my_table where id = 1");

        assertThat(projectOfQueryJob(uri)).isEqualTo("component-project");
    }

    @Test
    void anEmptyProjectIdWithAQueryFromAResource() {
        String uri = "google-bigquery-sql::classpath:sql/delete.sql";
        GoogleBigQuerySQLEndpoint endpoint = context.getEndpoint(uri, GoogleBigQuerySQLEndpoint.class);
        assertThat(endpoint.getConfiguration().getProjectId()).isEqualTo("component-project");
        assertThat(endpoint.getConfiguration().getQueryString()).isEqualTo("classpath:sql/delete.sql");
    }

    @Test
    void theProjectIdOfTheUriWins() {
        String uri = "google-bigquery-sql:my-project:delete from my_dataset.my_table where id = 1";
        GoogleBigQuerySQLEndpoint endpoint = context.getEndpoint(uri, GoogleBigQuerySQLEndpoint.class);
        assertThat(endpoint.getConfiguration().getProjectId()).isEqualTo("my-project");

        assertThat(projectOfQueryJob(uri)).isEqualTo("my-project");
    }

    private String projectOfQueryJob(String uri) {
        template.sendBody(uri, null);

        ArgumentCaptor<JobInfo> jobInfo = ArgumentCaptor.forClass(JobInfo.class);
        verify(bigquery).create(jobInfo.capture());
        return jobInfo.getValue().getJobId().getProject();
    }
}
