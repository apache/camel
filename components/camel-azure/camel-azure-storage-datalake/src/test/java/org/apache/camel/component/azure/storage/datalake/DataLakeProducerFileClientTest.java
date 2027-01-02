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
package org.apache.camel.component.azure.storage.datalake;

import com.azure.core.http.HttpHeaders;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.file.datalake.DataLakeDirectoryClient;
import com.azure.storage.file.datalake.DataLakeFileClient;
import com.azure.storage.file.datalake.DataLakeFileSystemClient;
import com.azure.storage.file.datalake.DataLakeServiceClient;
import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies {@code CamelAzureStorageDataLakeFileClient} producer handling and that {@code createFile} does not leave
 * that header on the exchange to hijack subsequent file operations.
 */
class DataLakeProducerFileClientTest extends CamelTestSupport {

    private DataLakeServiceClient serviceClient;
    private DataLakeFileSystemClient fileSystemClient;
    private DataLakeDirectoryClient directoryClient;
    private DataLakeFileClient createdFileClient;
    private DataLakeFileClient targetFileClient;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        serviceClient = mock(DataLakeServiceClient.class);
        fileSystemClient = mock(DataLakeFileSystemClient.class);
        directoryClient = mock(DataLakeDirectoryClient.class);
        createdFileClient = mock(DataLakeFileClient.class);
        targetFileClient = mock(DataLakeFileClient.class);
        context.getRegistry().bind("client", serviceClient);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:deleteWithClient")
                        .to("azure-storage-datalake:account?operation=deleteFile&serviceClient=#client");

                from("direct:createThenDelete")
                        .to("azure-storage-datalake:account/fs?operation=createFile&directoryName=dir1&fileName=a.txt&serviceClient=#client")
                        .to("azure-storage-datalake:account/fs?operation=deleteFile&fileName=b.txt&serviceClient=#client");
            }
        };
    }

    @Test
    void fileOperationUsesFileClientHeaderWithoutFileNameOrFileSystemName() {
        when(targetFileClient.deleteWithResponse(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, new HttpHeaders(), null, null));

        template.sendBodyAndHeader("direct:deleteWithClient", null, DataLakeConstants.FILE_CLIENT, targetFileClient);

        verify(targetFileClient).deleteWithResponse(any(), any(), any());
        verify(serviceClient, never()).getFileSystemClient(anyString());
    }

    @Test
    void createFileDoesNotHijackSubsequentFileOperation() {
        when(serviceClient.getFileSystemClient("fs")).thenReturn(fileSystemClient);
        when(fileSystemClient.getDirectoryClient("dir1")).thenReturn(directoryClient);
        when(directoryClient.createFileWithResponse(eq("a.txt"), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), createdFileClient, null));
        when(fileSystemClient.getFileClient("b.txt")).thenReturn(targetFileClient);
        when(targetFileClient.deleteWithResponse(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, new HttpHeaders(), null, null));

        template.sendBody("direct:createThenDelete", null);

        verify(targetFileClient).deleteWithResponse(any(), any(), any());
        verify(createdFileClient, never()).deleteWithResponse(any(), any(), any());
    }
}
