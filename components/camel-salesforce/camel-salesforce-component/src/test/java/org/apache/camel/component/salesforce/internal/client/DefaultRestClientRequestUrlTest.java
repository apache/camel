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

import java.io.ByteArrayInputStream;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.apache.camel.component.salesforce.SalesforceHttpClient;
import org.apache.camel.component.salesforce.SalesforceLoginConfig;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.eclipse.jetty.client.Request;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;

/**
 * Verifies that {@link DefaultRestClient} keeps the request URL it builds on the configured Salesforce instance,
 * percent-encodes the record id and the other values placed in the request path, and reports a null or empty record id
 * through the response callback.
 */
public class DefaultRestClientRequestUrlTest {

    private static final String VERSION = "64.0";
    private static final String INSTANCE_URL = "https://myinstance.my.salesforce.com";
    private static final String DATA_URL = INSTANCE_URL + "/services/data/v" + VERSION;

    private RecordingRestClient client;

    @BeforeEach
    public void setup() throws SalesforceException {
        client = new RecordingRestClient();
        client.setInstanceUrl(INSTANCE_URL);
    }

    @Test
    public void queryMoreKeepsRequestOnConfiguredInstance() {
        final SalesforceException reported = queryMore("/services/data/v64.0/query/01g5000000AbcdEFGH-2000");

        assertNull(reported);
        assertEquals(INSTANCE_URL + "/services/data/v64.0/query/01g5000000AbcdEFGH-2000", client.requestUrl);
    }

    @Test
    public void queryMoreRejectsNextRecordsUrlWithUserInfo() {
        final SalesforceException reported = queryMore("@replaced.example/services/data/v64.0/query/01g-2000");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void queryMoreRejectsNextRecordsUrlWithUserInfoAndPort() {
        final SalesforceException reported = queryMore("@replaced.example:8443/services/data/v64.0/query/01g-2000");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void queryMoreRejectsNextRecordsUrlWithAuthorityPrefix() {
        final SalesforceException reported = queryMore("//replaced.example/services/data/v64.0/query/01g-2000");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void queryMoreRejectsNextRecordsUrlWithAbsoluteUrl() {
        final SalesforceException reported = queryMore("https://replaced.example/services/data/v64.0/query/01g-2000");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void getSObjectEncodesIdSegment() {
        client.getSObject("Account", "001/002", null, Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/Account/001%2F002", client.requestUrl);
    }

    @Test
    public void updateSObjectEncodesIdSegment() {
        client.updateSObject("Account", "001 002", new ByteArrayInputStream(new byte[0]), Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/Account/001%20002", client.requestUrl);
    }

    @Test
    public void deleteSObjectEncodesIdSegment() {
        client.deleteSObject("Account", "001?x=y", Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/Account/001%3Fx%3Dy", client.requestUrl);
    }

    @Test
    public void getBlobFieldEncodesIdSegment() {
        client.getBlobField("Attachment", "001#x", "Body", Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/Attachment/001%23x/Body", client.requestUrl);
    }

    @Test
    public void getBlobFieldEncodesBlobFieldNameSegment() {
        client.getBlobField("Attachment", "001", "Body/Part", Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/Attachment/001/Body%2FPart", client.requestUrl);
    }

    @Test
    public void getEventSchemaBySchemaIdEncodesSchemaIdAndPayloadFormat() {
        client.getEventSchemaBySchemaId("0TR/1", "JSON SCHEMA", Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/event/eventSchema/0TR%2F1?payloadFormat=JSON%20SCHEMA", client.requestUrl);
    }

    @Test
    public void getEventSchemaByEventNameEncodesPayloadFormat() {
        client.getEventSchemaByEventName("My_Event__e", "JSON SCHEMA", Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/My_Event__e/eventSchema?payloadFormat=JSON%20SCHEMA", client.requestUrl);
    }

    @Test
    public void queryMoreReportsNullInstanceUrlThroughCallback() {
        client.setInstanceUrl(null);

        final SalesforceException reported = queryMore("/services/data/v64.0/query/01g5000000AbcdEFGH-2000");

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void getSObjectReportsNullIdThroughCallback() {
        final SalesforceException reported = capture(
                callback -> client.getSObject("Account", null, null, Collections.emptyMap(), callback));

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void updateSObjectReportsEmptyIdThroughCallback() {
        final SalesforceException reported = capture(callback -> client.updateSObject("Account", "",
                new ByteArrayInputStream(new byte[0]), Collections.emptyMap(), callback));

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void deleteSObjectReportsNullIdThroughCallback() {
        final SalesforceException reported
                = capture(callback -> client.deleteSObject("Account", null, Collections.emptyMap(), callback));

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    @Test
    public void getBlobFieldReportsNullIdThroughCallback() {
        final SalesforceException reported
                = capture(callback -> client.getBlobField("Attachment", null, "Body", Collections.emptyMap(), callback));

        assertNotNull(reported);
        assertNull(client.requestUrl);
    }

    private SalesforceException capture(Consumer<RestClient.ResponseCallback> invocation) {
        final SalesforceException[] reported = new SalesforceException[1];
        invocation.accept((response, headers, exception) -> reported[0] = exception);
        return reported[0];
    }

    @Test
    public void updateSObjectMultipartEncodesIdSegment() {
        client.updateSObjectMultipart("Account", "001/002", new Object(), new ByteArrayInputStream(new byte[0]),
                Collections.emptyMap(), noop());

        assertEquals(DATA_URL + "/sobjects/Account/001%2F002", client.requestUrl);
    }

    private SalesforceException queryMore(String nextRecordsUrl) {
        final SalesforceException[] reported = new SalesforceException[1];
        client.queryMore(nextRecordsUrl, Collections.emptyMap(), (response, headers, exception) -> reported[0] = exception);
        return reported[0];
    }

    private static RestClient.ResponseCallback noop() {
        return (response, headers, exception) -> {
        };
    }

    private static final class RecordingRestClient extends DefaultRestClient {
        private String requestUrl;

        private RecordingRestClient() throws SalesforceException {
            super(mock(SalesforceHttpClient.class), VERSION, mock(SalesforceSession.class), new SalesforceLoginConfig());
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
