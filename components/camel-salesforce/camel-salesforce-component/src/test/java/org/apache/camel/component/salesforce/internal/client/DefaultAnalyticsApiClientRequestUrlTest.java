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

import org.apache.camel.component.salesforce.SalesforceHttpClient;
import org.apache.camel.component.salesforce.SalesforceLoginConfig;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.eclipse.jetty.client.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

/**
 * Verifies that {@link DefaultAnalyticsApiClient} percent-encodes the report id and report instance id placed in the
 * request path.
 */
public class DefaultAnalyticsApiClientRequestUrlTest {

    private static final String VERSION = "64.0";
    private static final String INSTANCE_URL = "https://myinstance.my.salesforce.com";
    private static final String REPORTS_URL = INSTANCE_URL + "/services/data/v" + VERSION + "/analytics/reports";

    private RecordingAnalyticsApiClient client;

    @BeforeEach
    public void setup() throws SalesforceException {
        client = new RecordingAnalyticsApiClient();
        client.setInstanceUrl(INSTANCE_URL);
    }

    @Test
    public void getReportDescriptionEncodesReportIdSegment() {
        client.getReportDescription("0O0/001", Collections.emptyMap(), (reportDescription, headers, exception) -> {
        });

        assertEquals(REPORTS_URL + "/0O0%2F001/describe", client.requestUrl);
    }

    @Test
    public void getReportResultsEncodesReportIdAndInstanceIdSegments() {
        client.getReportResults("0O0001", "0LG/002", Collections.emptyMap(), (reportResults, headers, exception) -> {
        });

        assertEquals(REPORTS_URL + "/0O0001/instances/0LG%2F002", client.requestUrl);
    }

    private static final class RecordingAnalyticsApiClient extends DefaultAnalyticsApiClient {
        private String requestUrl;

        private RecordingAnalyticsApiClient() throws SalesforceException {
            super(VERSION, mock(SalesforceSession.class), mock(SalesforceHttpClient.class), new SalesforceLoginConfig());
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
