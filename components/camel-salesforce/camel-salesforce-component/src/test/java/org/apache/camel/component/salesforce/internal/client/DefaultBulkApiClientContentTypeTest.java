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

import java.io.InputStream;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import org.apache.camel.component.salesforce.SalesforceHttpClient;
import org.apache.camel.component.salesforce.SalesforceLoginConfig;
import org.apache.camel.component.salesforce.api.SalesforceException;
import org.apache.camel.component.salesforce.api.dto.bulk.ContentType;
import org.apache.camel.component.salesforce.internal.SalesforceSession;
import org.eclipse.jetty.client.Request;
import org.eclipse.jetty.http.HttpFields;
import org.eclipse.jetty.http.HttpHeader;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Verifies the Content-Type header that {@link DefaultBulkApiClient} sends with a batch.
 */
public class DefaultBulkApiClientContentTypeTest {

    private RecordingBulkApiClient client;

    @BeforeEach
    public void setup() throws SalesforceException {
        client = new RecordingBulkApiClient();
        client.setInstanceUrl("https://myinstance.my.salesforce.com");
    }

    @ParameterizedTest
    @CsvSource({
            "XML,application/xml", "CSV,text/csv", "JSON,application/json", "ZIP_XML,zip/xml", "ZIP_CSV,zip/csv",
            "ZIP_JSON,zip/json" })
    public void batchesHaveContentTypeOfJob(ContentType contentType, String expected) {
        client.createBatch(InputStream.nullInputStream(), "750001", contentType, Collections.emptyMap(),
                (batchInfo, headers, exception) -> {
                });
        assertEquals(expected + ";charset=UTF-8", client.contentType());

        client.createBatchQuery("750001", "SELECT Id FROM Account", contentType, Collections.emptyMap(),
                (batchInfo, headers, exception) -> {
                });
        assertEquals(expected + ";charset=UTF-8", client.contentType());
    }

    @Test
    public void contentTypeDoesNotDependOnDefaultLocale() {
        final Locale locale = Locale.getDefault();
        Locale.setDefault(Locale.forLanguageTag("tr-TR"));
        try {
            batchesHaveContentTypeOfJob(ContentType.ZIP_CSV, "zip/csv");
        } finally {
            Locale.setDefault(locale);
        }
    }

    private static final class RecordingBulkApiClient extends DefaultBulkApiClient {
        private HttpFields.Mutable requestHeaders;

        private RecordingBulkApiClient() throws SalesforceException {
            super("64.0", mock(SalesforceSession.class), mock(SalesforceHttpClient.class), new SalesforceLoginConfig());
        }

        private String contentType() {
            return requestHeaders.get(HttpHeader.CONTENT_TYPE);
        }

        @Override
        protected Request getRequest(String method, String url, Map<String, List<String>> headers) {
            requestHeaders = HttpFields.build();
            final Request request = mock(Request.class);
            when(request.headers(any())).thenAnswer(invocation -> {
                invocation.<Consumer<HttpFields.Mutable>> getArgument(0).accept(requestHeaders);
                return request;
            });
            return request;
        }

        @Override
        protected void doHttpRequest(Request request, ClientResponseCallback callback) {
            // no network: the headers are captured in getRequest
        }
    }
}
