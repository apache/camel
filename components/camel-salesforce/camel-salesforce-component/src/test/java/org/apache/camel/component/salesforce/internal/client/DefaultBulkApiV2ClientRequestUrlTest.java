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
package org.apache.camel.component.salesforce.internal.client;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.apache.camel.component.salesforce.SalesforceEndpoint;
import org.apache.camel.component.salesforce.SalesforceEndpointConfig;
import org.apache.camel.component.salesforce.SalesforceHttpClient;
import org.apache.camel.component.salesforce.SalesforceLoginConfig;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.eclipse.jetty.client.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that {@link DefaultBulkApiV2Client} percent-encodes the ingest and query job id placed in the request path,
 * and the query locator and locator values placed in the query part of the request URL.
 */
public class DefaultBulkApiV2ClientRequestUrlTest {

    private static final String VERSION = "64.0";
    private static final String INSTANCE_URL = "https://myinstance.my.salesforce.com";
    private static final String DATA_URL = INSTANCE_URL + "/services/data/v" + VERSION;

    private RecordingBulkApiV2Client client;

    @BeforeEach
    public void setup() throws SalesforceException {
        client = new RecordingBulkApiV2Client();
        client.setInstanceUrl(INSTANCE_URL);
    }

    @Test
    public void getJobEncodesJobIdSegment() {
        client.getJob("750/001", Collections.emptyMap(), (job, headers, exception) -> {
        });

        assertEquals(DATA_URL + "/jobs/ingest/750%2F001", client.requestUrl);
    }

    @Test
    public void getQueryJobEncodesJobIdSegment() {
        client.getQueryJob("750/002", Collections.emptyMap(), (queryJob, headers, exception) -> {
        });

        assertEquals(DATA_URL + "/jobs/query/750%2F002", client.requestUrl);
    }

    @Test
    public void getAllJobsEncodesQueryLocator() {
        client.getAllJobs("loc/001", Collections.emptyMap(), (jobs, headers, exception) -> {
        });

        assertEquals(DATA_URL + "/jobs/ingest?queryLocator=loc%2F001", client.requestUrl);
    }

    @Test
    public void getAllQueryJobsEncodesQueryLocator() {
        client.getAllQueryJobs("loc/002", Collections.emptyMap(), (jobs, headers, exception) -> {
        });

        assertEquals(DATA_URL + "/jobs/query?queryLocator=loc%2F002", client.requestUrl);
    }

    @Test
    public void getQueryJobResultsEncodesLocator() {
        client.getQueryJobResults("750", "loc/003", null, Collections.emptyMap(), (response, headers, exception) -> {
        });

        assertEquals(DATA_URL + "/jobs/query/750/results?locator=loc%2F003", client.requestUrl);
    }

    private static final class RecordingBulkApiV2Client extends DefaultBulkApiV2Client {
        private String requestUrl;

        private RecordingBulkApiV2Client() throws SalesforceException {
            super(VERSION, mock(SalesforceSession.class), mock(SalesforceHttpClient.class), new SalesforceLoginConfig(),
                  endpoint());
        }

        private static SalesforceEndpoint endpoint() {
            final SalesforceEndpoint endpoint = mock(SalesforceEndpoint.class);
            when(endpoint.getConfiguration()).thenReturn(mock(SalesforceEndpointConfig.class));
            return endpoint;
        }

        @Override
        protected Request getRequest(String method, String url, Map<String, List<String>> headers) {
            this.requestUrl = url;
            return mock(Request.class);
        }

        @Override
        protected void doHttpRequest(Request request, ClientResponseCallback callback) {
            // no network: the resolved request URL is captured in getRequest
        }
    }
}
