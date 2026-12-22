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
package org.apache.camel.component.kudu;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Producer;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.kudu.ColumnSchema;
import org.apache.kudu.Schema;
import org.apache.kudu.Type;
import org.apache.kudu.client.KuduClient;
import org.apache.kudu.client.KuduScanner;
import org.apache.kudu.client.KuduScannerIterator;
import org.apache.kudu.client.KuduTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The endpoint URI, the operation that must be set, and the conversion of the scan limit header, with a mocked Kudu
 * client.
 */
class KuduEndpointConfigurationTest extends CamelTestSupport {

    private final KuduClient client = mock(KuduClient.class);
    private final KuduTable table = mock(KuduTable.class);
    private final KuduScanner.KuduScannerBuilder scannerBuilder = mock(KuduScanner.KuduScannerBuilder.class);
    private final KuduScanner scanner = mock(KuduScanner.class);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        Schema schema = new Schema(
                Arrays.asList(
                        new ColumnSchema.ColumnSchemaBuilder("id", Type.INT32).key(true).build(),
                        new ColumnSchema.ColumnSchemaBuilder("name", Type.STRING).build()));
        when(client.openTable("TestTable")).thenReturn(table);
        when(table.getSchema()).thenReturn(schema);
        when(client.newScannerBuilder(table)).thenReturn(scannerBuilder);
        when(scannerBuilder.limit(anyLong())).thenReturn(scannerBuilder);
        when(scannerBuilder.setProjectedColumnNames(anyList())).thenReturn(scannerBuilder);
        when(scannerBuilder.build()).thenReturn(scanner);
        when(scanner.iterator()).thenReturn(mock(KuduScannerIterator.class));

        CamelContext context = super.createCamelContext();
        KuduComponent kudu = new KuduComponent();
        kudu.setKuduClient(client);
        context.addComponent("kudu", kudu);
        return context;
    }

    @Test
    void endpointUriHasTheSchemeAndTheQuery() {
        KuduEndpoint insert = context.getEndpoint("kudu:localhost:7051/TestTable?operation=insert", KuduEndpoint.class);
        KuduEndpoint scan = context.getEndpoint("kudu:localhost:7051/TestTable?operation=scan", KuduEndpoint.class);

        assertEquals("kudu://localhost:7051/TestTable?operation=insert", insert.getEndpointUri());
        assertEquals("kudu://localhost:7051/TestTable?operation=scan", scan.getEndpointUri());
        assertEquals("localhost", insert.getHost());
        assertEquals("7051", insert.getPort());
        assertEquals("TestTable", insert.getTableName());
        assertEquals(KuduOperations.INSERT, insert.getOperation());
    }

    @Test
    void endpointWithoutOperationFailsToStart() throws Exception {
        // the endpoint is started when it is resolved, as the CamelContext is started
        ResolveEndpointFailedException failure = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("kudu:localhost:7051/TestTable"));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertEquals("The operation option must be set on the endpoint kudu://localhost:7051/TestTable, one of"
                     + " [INSERT, DELETE, UPDATE, UPSERT, CREATE_TABLE, SCAN]",
                cause.getMessage());
        verify(client, never()).openTable(anyString());
    }

    @ParameterizedTest
    @ValueSource(strings = { "integer", "string", "long" })
    void scanLimitHeaderIsConverted(String type) throws Exception {
        Object limit = switch (type) {
            case "integer" -> 10;
            case "string" -> "10";
            default -> 10L;
        };
        Endpoint endpoint = context.getEndpoint("kudu:localhost:7051/TestTable?operation=scan");
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            Exchange exchange = endpoint.createExchange();
            exchange.getIn().setHeader(KuduConstants.CAMEL_KUDU_SCAN_LIMIT, limit);

            producer.process(exchange);

            assertNull(exchange.getException());
            assertInstanceOf(List.class, exchange.getIn().getBody());
            verify(scannerBuilder).limit(10L);
        } finally {
            producer.stop();
        }
    }

    @Test
    void scanWithoutLimitHeaderIsNotLimited() throws Exception {
        Endpoint endpoint = context.getEndpoint("kudu:localhost:7051/TestTable?operation=scan");
        Producer producer = endpoint.createProducer();
        producer.start();
        try {
            Exchange exchange = endpoint.createExchange();

            producer.process(exchange);

            assertEquals(List.<Map<String, Object>> of(), exchange.getIn().getBody());
            verify(scannerBuilder, never()).limit(anyLong());
        } finally {
            producer.stop();
        }
    }
}
