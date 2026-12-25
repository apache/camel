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
package org.apache.camel.component.azure.storage.datalake.component;

import com.azure.storage.common.StorageSharedKeyCredential;
import com.azure.storage.file.datalake.DataLakeServiceClient;
import com.azure.storage.file.datalake.DataLakeServiceClientBuilder;
import org.apache.camel.Producer;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.component.azure.storage.datalake.DataLakeConfiguration;
import org.apache.camel.component.azure.storage.datalake.DataLakeEndpoint;
import org.apache.camel.component.azure.storage.datalake.DataLakeOperationsDefinition;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataLakeComponentTest extends CamelTestSupport {

    @Test
    public void testWithServiceClient() {
        final DataLakeConfiguration configuration = new DataLakeConfiguration();
        DataLakeServiceClientBuilder builder = new DataLakeServiceClientBuilder();
        context.getRegistry().bind("azureDataLakeClient", builder.credential(storageSharedKeyCredentials())
                .endpoint("https://cameltesting.dfs.core.windows.net").buildClient());
        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context
                .getEndpoint(
                        "azure-storage-datalake:cameltesting/abc?serviceClient=#azureDataLakeClient&operation=listPaths&credentialType=SERVICE_CLIENT_INSTANCE");
        assertEquals("cameltesting", endpoint.getConfiguration().getAccountName());
        assertEquals("abc", endpoint.getConfiguration().getFileSystemName());
        assertNotNull(endpoint.getConfiguration().getServiceClient());
        assertEquals(DataLakeOperationsDefinition.listPaths, endpoint.getConfiguration().getOperation());
        assertNull(endpoint.getConfiguration().getDirectoryName());
    }

    @Test
    public void testDataLakeServiceClientEndpointOptionIsUsed() {
        final DataLakeServiceClient endpointClient = new DataLakeServiceClientBuilder()
                .credential(storageSharedKeyCredentials()).endpoint("https://cameltesting.dfs.core.windows.net").buildClient();
        final DataLakeServiceClient serviceClient = new DataLakeServiceClientBuilder()
                .credential(storageSharedKeyCredentials()).endpoint("https://cameltesting.dfs.core.windows.net").buildClient();
        context.getRegistry().bind("endpointClient", endpointClient);
        context.getRegistry().bind("serviceClient", serviceClient);

        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context.getEndpoint(
                "azure-storage-datalake:cameltesting/abc?dataLakeServiceClient=#endpointClient&serviceClient=#serviceClient");
        endpoint.start();
        try {
            assertSame(endpointClient, endpoint.getDataLakeServiceClient());
        } finally {
            endpoint.stop();
        }

        // without the endpoint option, the serviceClient option is used
        final DataLakeEndpoint other = (DataLakeEndpoint) context.getEndpoint(
                "azure-storage-datalake:cameltesting/other?serviceClient=#serviceClient");
        other.start();
        try {
            assertSame(serviceClient, other.getDataLakeServiceClient());
        } finally {
            other.stop();
        }
    }

    @Test
    public void testWithSharedKeyCredentials() {
        context.getRegistry().bind("credentials", storageSharedKeyCredentials());

        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context
                .getEndpoint(
                        "azure-storage-datalake:cameltesting/abc?sharedKeyCredential=#credentials&operation=upload&fileName=test.txt&credentialType=SHARED_KEY_CREDENTIAL");

        assertEquals("cameltesting", endpoint.getConfiguration().getAccountName());
        assertEquals("abc", endpoint.getConfiguration().getFileSystemName());
        assertNotNull(endpoint.getConfiguration().getSharedKeyCredential());
        assertNull(endpoint.getConfiguration().getServiceClient());
        assertEquals(DataLakeOperationsDefinition.upload, endpoint.getConfiguration().getOperation());
        assertEquals("test.txt", endpoint.getConfiguration().getFileName());
        assertEquals(CredentialType.SHARED_KEY_CREDENTIAL, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    public void testWithAzureIdentity() {

        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context
                .getEndpoint(
                        "azure-storage-datalake:cameltesting/abc?operation=upload&fileName=test.txt&credentialType=AZURE_IDENTITY");

        assertEquals("cameltesting", endpoint.getConfiguration().getAccountName());
        assertEquals("abc", endpoint.getConfiguration().getFileSystemName());
        assertNull(endpoint.getConfiguration().getServiceClient());
        assertEquals(DataLakeOperationsDefinition.upload, endpoint.getConfiguration().getOperation());
        assertEquals("test.txt", endpoint.getConfiguration().getFileName());
        assertEquals(CredentialType.AZURE_IDENTITY, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    public void testWithAzureSAS() {

        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context
                .getEndpoint(
                        "azure-storage-datalake:cameltesting/abc?operation=upload&fileName=test.txt&credentialType=AZURE_SAS");

        assertEquals("cameltesting", endpoint.getConfiguration().getAccountName());
        assertEquals("abc", endpoint.getConfiguration().getFileSystemName());
        assertNull(endpoint.getConfiguration().getServiceClient());
        assertEquals(DataLakeOperationsDefinition.upload, endpoint.getConfiguration().getOperation());
        assertEquals("test.txt", endpoint.getConfiguration().getFileName());
        assertEquals(CredentialType.AZURE_SAS, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    public void testExtraPathSegmentsAfterFileSystemFail() {
        // the path after the file system used to be dropped
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint(
                        "azure-storage-datalake:cameltesting/abc/folder/test.txt?operation=upload&credentialType=AZURE_IDENTITY"));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("extra path segments [folder/test.txt] are not supported"),
                e.getCause().getMessage());
    }

    @Test
    public void testFileSystemWithFileNameOptionAndTrailingSlash() {
        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context
                .getEndpoint(
                        "azure-storage-datalake:cameltesting/abc?operation=upload&directoryName=folder&fileName=test.txt&credentialType=AZURE_IDENTITY");
        assertEquals("abc", endpoint.getConfiguration().getFileSystemName());
        assertEquals("folder", endpoint.getConfiguration().getDirectoryName());
        assertEquals("test.txt", endpoint.getConfiguration().getFileName());

        // a trailing slash after the file system is not an extra path segment
        final DataLakeEndpoint trailing = (DataLakeEndpoint) context
                .getEndpoint("azure-storage-datalake:cameltesting/other/?operation=upload&credentialType=AZURE_IDENTITY");
        assertEquals("cameltesting", trailing.getConfiguration().getAccountName());
        assertEquals("other", trailing.getConfiguration().getFileSystemName());
    }

    @Test
    public void testProducerWithoutFileName() throws Exception {
        context.getRegistry().bind("credentials", storageSharedKeyCredentials());
        final DataLakeEndpoint endpoint = (DataLakeEndpoint) context
                .getEndpoint(
                        "azure-storage-datalake:cameltesting/abc?sharedKeyCredential=#credentials&operation=deleteFile&credentialType=SHARED_KEY_CREDENTIAL");

        DefaultExchange exchange = new DefaultExchange(context);

        Producer producer = endpoint.createProducer();

        assertThrows(IllegalArgumentException.class, () -> producer.process(exchange));
    }

    private StorageSharedKeyCredential storageSharedKeyCredentials() {
        return new StorageSharedKeyCredential("cameltesting", "myAccountKey");
    }
}
