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
package org.apache.camel.component.salesforce.internal.processor;

import java.util.List;
import java.util.Map;

import org.apache.camel.Exchange;
import org.apache.camel.component.salesforce.SalesforceComponent;
import org.apache.camel.component.salesforce.SalesforceEndpoint;
import org.apache.camel.component.salesforce.SalesforceEndpointConfig;
import org.apache.camel.component.salesforce.internal.OperationName;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

public class BulkApiProcessorTest {

    private static final String PK_CHUNKING_HEADER = "Sforce-Enable-PKChunking";

    @Test
    public void pkChunkingWithoutOptions() throws Exception {
        Map<String, List<String>> headers = determineHeaders(Map.of(SalesforceEndpointConfig.PK_CHUNKING, true));

        assertThat(headers).containsEntry(PK_CHUNKING_HEADER, List.of("TRUE"));
    }

    @Test
    public void pkChunkingWithChunkSize() throws Exception {
        Map<String, List<String>> headers = determineHeaders(Map.of(
                SalesforceEndpointConfig.PK_CHUNKING, true,
                SalesforceEndpointConfig.PK_CHUNKING_CHUNK_SIZE, 1000));

        assertThat(headers).containsEntry(PK_CHUNKING_HEADER, List.of("chunkSize=1000"));
    }

    @Test
    public void pkChunkingWithAllOptions() throws Exception {
        Map<String, List<String>> headers = determineHeaders(Map.of(
                SalesforceEndpointConfig.PK_CHUNKING, true,
                SalesforceEndpointConfig.PK_CHUNKING_CHUNK_SIZE, 1000,
                SalesforceEndpointConfig.PK_CHUNKING_START_ROW, "00130000000xEftMGH",
                SalesforceEndpointConfig.PK_CHUNKING_PARENT, "Account"));

        assertThat(headers).containsEntry(PK_CHUNKING_HEADER,
                List.of("chunkSize=1000; startRow=00130000000xEftMGH; parent=Account"));
    }

    @Test
    public void noPkChunking() throws Exception {
        Map<String, List<String>> headers = determineHeaders(Map.of(SalesforceEndpointConfig.PK_CHUNKING, false));

        assertThat(headers).doesNotContainKey(PK_CHUNKING_HEADER);
    }

    @Test
    public void pkChunkingFromEndpointConfig() throws Exception {
        SalesforceEndpointConfig config = new SalesforceEndpointConfig();
        config.setPkChunking(true);
        config.setPkChunkingChunkSize(1000);

        Map<String, List<String>> headers = determineHeaders(Map.of(), config);

        assertThat(headers).containsEntry(PK_CHUNKING_HEADER, List.of("chunkSize=1000"));
    }

    private static Map<String, List<String>> determineHeaders(Map<String, Object> messageHeaders) throws Exception {
        return determineHeaders(messageHeaders, new SalesforceEndpointConfig());
    }

    private static Map<String, List<String>> determineHeaders(
            Map<String, Object> messageHeaders, SalesforceEndpointConfig config)
            throws Exception {
        SalesforceEndpoint endpoint = new SalesforceEndpoint(
                "", new SalesforceComponent(), config, OperationName.CREATE_JOB, "");
        try (DefaultCamelContext context = new DefaultCamelContext();
             BulkApiProcessor processor = new BulkApiProcessor(endpoint)) {
            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setHeaders(messageHeaders);
            return processor.determineHeaders(exchange);
        }
    }
}
