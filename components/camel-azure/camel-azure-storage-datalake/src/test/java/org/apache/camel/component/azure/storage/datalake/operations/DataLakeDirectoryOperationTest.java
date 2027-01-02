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
package org.apache.camel.component.azure.storage.datalake.operations;

import com.azure.core.http.HttpHeaders;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.file.datalake.DataLakeFileClient;
import com.azure.storage.file.datalake.models.DataLakeRequestConditions;
import org.apache.camel.Exchange;
import org.apache.camel.component.azure.storage.datalake.DataLakeConfiguration;
import org.apache.camel.component.azure.storage.datalake.DataLakeConstants;
import org.apache.camel.component.azure.storage.datalake.client.DataLakeDirectoryClientWrapper;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(MockitoExtension.class)
public class DataLakeDirectoryOperationTest extends CamelTestSupport {
    private DataLakeConfiguration configuration;

    @Mock
    private DataLakeDirectoryClientWrapper client;

    @Mock
    private DataLakeFileClient fileClient;

    @BeforeEach
    public void setup() {
        configuration = new DataLakeConfiguration();
        configuration.setAccountName("cameltesting");
    }

    @Test
    void testCreateFile() {

        final HttpHeaders httpHeaders = new HttpHeaders();
        when(client.createFileWithResponse(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, fileClient, null));

        final DataLakeDirectoryOperations operations = new DataLakeDirectoryOperations(configuration, client);
        final DataLakeOperationResponse response = operations.createFile(null);

        assertNotNull(response);
        assertSame(fileClient, response.getBody());
        assertNull(response.getHeaders().get(DataLakeConstants.FILE_CLIENT));
    }

    @Test
    void testCreateFileUsesLeaseIdHeader() {
        when(client.createFileWithResponse(any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, new HttpHeaders(), fileClient, null));
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DataLakeConstants.LEASE_ID, "dir-lease-1");

        new DataLakeDirectoryOperations(configuration, client).createFile(exchange);

        final ArgumentCaptor<DataLakeRequestConditions> captor = ArgumentCaptor.forClass(DataLakeRequestConditions.class);
        verify(client).createFileWithResponse(any(), any(), any(), any(), any(), captor.capture(), any());
        assertEquals("dir-lease-1", captor.getValue().getLeaseId());
    }

    @Test
    void testDeleteDirectoryUsesLeaseIdHeader() {
        when(client.deleteWithResponse(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, new HttpHeaders(), null, null));
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(DataLakeConstants.LEASE_ID, "dir-lease-2");

        new DataLakeDirectoryOperations(configuration, client).deleteDirectory(exchange);

        final ArgumentCaptor<DataLakeRequestConditions> captor = ArgumentCaptor.forClass(DataLakeRequestConditions.class);
        verify(client).deleteWithResponse(any(), captor.capture(), any());
        assertEquals("dir-lease-2", captor.getValue().getLeaseId());
    }

    @Test
    void testDeleteDirectory() {
        final HttpHeaders httpHeaders = new HttpHeaders();
        httpHeaders.set("x-ms-request-id", "12345");
        when(client.deleteWithResponse(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, null, null));

        final DataLakeDirectoryOperations operations = new DataLakeDirectoryOperations(configuration, client);
        final DataLakeOperationResponse response = operations.deleteDirectory(null);

        assertNotNull(response);
        assertEquals(true, response.getBody());
    }

}
