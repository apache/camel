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
import org.apache.camel.component.salesforce.internal.PayloadFormat;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.http.HttpFields;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies that {@link DefaultRawClient} keeps the request URL it builds on the configured Salesforce instance.
 */
public class DefaultRawClientRequestUrlTest {

    private static final String INSTANCE_URL = "https://myinstance.my.salesforce.com";

    private RecordingRawClient client;

    @BeforeEach
    public void setup() throws SalesforceException {
        client = new RecordingRawClient();
        client.setInstanceUrl(INSTANCE_URL);
    }

    @Test
    public void makeRequestKeepsRequestOnConfiguredInstance() {
        final SalesforceException reported = makeRequest("/services/data/v64.0/limits");

        assertNull(reported);
        assertEquals(INSTANCE_URL + "/services/data/v64.0/limits", client.requestUrl);
    }

    @Test
    public void makeRequestRejectsPathWithUserInfo() {
        final SalesforceException reported = makeRequest("@replaced.example/services/data/v64.0/limits");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void makeRequestRejectsPathWithAuthorityPrefix() {
        final SalesforceException reported = makeRequest("//replaced.example/services/data/v64.0/limits");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    private SalesforceException makeRequest(String path) {
        final SalesforceException[] reported = new SalesforceException[1];
        client.makeRequest("GET", path, PayloadFormat.JSON, null, Collections.emptyMap(),
                (response, headers, exception) -> reported[0] = exception);
        return reported[0];
    }

    private static final class RecordingRawClient extends DefaultRawClient {
        private String requestUrl;

        private RecordingRawClient() throws SalesforceException {
            super(mock(SalesforceHttpClient.class), "64.0", mock(SalesforceSession.class), new SalesforceLoginConfig());
        }

        @Override
        protected Request getRequest(String method, String url, Map<String, List<String>> headers) {
            this.requestUrl = url;
            final Request request = mock(Request.class);
            when(request.getHeaders()).thenReturn(HttpFields.build());
            return request;
        }

        @Override
        protected void doHttpRequest(Request request, ClientResponseCallback callback) {
            // no network: the resolved request URL is captured in getRequest
        }
    }
}
