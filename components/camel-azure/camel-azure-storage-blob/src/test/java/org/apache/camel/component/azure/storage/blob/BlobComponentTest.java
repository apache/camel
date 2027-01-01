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
package org.apache.camel.component.azure.storage.blob;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;

import com.azure.storage.blob.BlobServiceClient;
import com.azure.storage.common.StorageSharedKeyCredential;
import org.apache.camel.Producer;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.component.azure.storage.blob.client.BlobClientFactory;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.apache.camel.component.azure.common.CredentialType.SHARED_KEY_CREDENTIAL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlobComponentTest extends CamelTestSupport {

    @Test
    void testCreateEndpointWithMinConfigForClientOnly() {
        final BlobConfiguration configuration = new BlobConfiguration();
        configuration.setCredentials(storageSharedKeyCredential());
        configuration.setCredentialType(SHARED_KEY_CREDENTIAL);
        final BlobServiceClient serviceClient = BlobClientFactory.createBlobServiceClient(configuration);

        context.getRegistry().bind("azureBlobClient", serviceClient);

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint("azure-storage-blob://camelazure/container?blobName=blob&serviceClient=#azureBlobClient");

        doTestCreateEndpointWithMinConfig(endpoint, true);
    }

    @Test
    void testCreateEndpointWithMinConfigForCredsOnly() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");

        doTestCreateEndpointWithMinConfig(endpoint, false);
        assertEquals(CredentialType.SHARED_KEY_CREDENTIAL, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testCreateEndpointWithMinConfigAutowired() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentials=#creds");

        doTestCreateEndpointWithMinConfig(endpoint, false);
        assertEquals(CredentialType.SHARED_KEY_CREDENTIAL, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testCreateEndpointWithSasToken() {

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentialType=AZURE_SAS&sasToken=blabla");

        doTestCreateEndpointWithSasConfig(endpoint);
    }

    @Test
    void testCreateEndpointWithAccessKeyInfersSharedAccountKey() {
        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint("azure-storage-blob://camelazure/container?blobName=blob&accessKey=RAW(ZmFrZQ==)");

        assertEquals(CredentialType.SHARED_ACCOUNT_KEY, endpoint.getConfiguration().getCredentialType());
        final BlobServiceClient client = BlobClientFactory.createBlobServiceClient(endpoint.getConfiguration());
        assertEquals("camelazure", client.getAccountName());
    }

    @Test
    void testCreateEndpointWithSasTokenInfersAzureSas() {
        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint("azure-storage-blob://camelazure/container?blobName=blob&sasToken=blabla");

        assertEquals(CredentialType.AZURE_SAS, endpoint.getConfiguration().getCredentialType());
        final BlobServiceClient client = BlobClientFactory.createBlobServiceClient(endpoint.getConfiguration());
        assertEquals("camelazure", client.getAccountName());
    }

    @Test
    void testExplicitCredentialTypeIsNotOverriddenByAccessKey() {
        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint("azure-storage-blob://camelazure/container?blobName=blob&accessKey=RAW(ZmFrZQ==)"
                             + "&credentialType=AZURE_IDENTITY");

        assertEquals(CredentialType.AZURE_IDENTITY, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testClientSecretCredentialsTakePrecedenceOverComponentAccessKey() {
        final BlobComponent component = context.getComponent("azure-storage-blob", BlobComponent.class);
        component.getConfiguration().setAccessKey("ZmFrZQ==");

        final BlobEndpoint endpoint = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?blobName=blob&azureClientId=id"
                                                                         + "&azureClientSecret=secret&azureTenantId=tenant");

        assertEquals(CredentialType.AZURE_IDENTITY, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testAccessKeyTakesPrecedenceOverSasToken() {
        final BlobEndpoint endpoint = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?blobName=blob&accessKey=RAW(ZmFrZQ==)&sasToken=blabla");

        assertEquals(CredentialType.SHARED_ACCOUNT_KEY, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testEmptyAccessKeyAndSasTokenDoNotSelectTheirCredentialTypes() {
        final BlobEndpoint emptyAccessKey = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?blobName=blob&accessKey=");
        assertEquals(CredentialType.AZURE_IDENTITY, emptyAccessKey.getConfiguration().getCredentialType());

        final BlobEndpoint emptySasToken = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?blobName=blob&sasToken=");
        assertEquals(CredentialType.AZURE_IDENTITY, emptySasToken.getConfiguration().getCredentialType());
    }

    private void doTestCreateEndpointWithMinConfig(BlobEndpoint endpoint, boolean clientExpected) {
        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("blob", endpoint.getConfiguration().getBlobName());
        if (clientExpected) {
            assertNotNull(endpoint.getConfiguration().getServiceClient());
            assertNull(endpoint.getConfiguration().getCredentials());
        } else {
            assertNull(endpoint.getConfiguration().getServiceClient());
            assertNotNull(endpoint.getConfiguration().getCredentials());
        }

        assertEquals(BlobType.blockblob, endpoint.getConfiguration().getBlobType());
        assertNull(endpoint.getConfiguration().getFileDir());
        assertEquals(Long.valueOf(0L), endpoint.getConfiguration().getBlobOffset());
        assertEquals(BlobOperationsDefinition.listBlobContainers, endpoint.getConfiguration().getOperation());
        assertTrue(endpoint.getConfiguration().isCloseStreamAfterRead());
        assertTrue(endpoint.getConfiguration().isCloseStreamAfterWrite());
    }

    private void doTestCreateEndpointWithSasConfig(BlobEndpoint endpoint) {
        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("blob", endpoint.getConfiguration().getBlobName());
        assertEquals("blabla", endpoint.getConfiguration().getSasToken());
        assertEquals(CredentialType.AZURE_SAS, endpoint.getConfiguration().getCredentialType());
        assertNull(endpoint.getConfiguration().getServiceClient());
        assertNull(endpoint.getConfiguration().getCredentials());
        assertEquals(BlobType.blockblob, endpoint.getConfiguration().getBlobType());
        assertNull(endpoint.getConfiguration().getFileDir());
        assertEquals(Long.valueOf(0L), endpoint.getConfiguration().getBlobOffset());
        assertEquals(BlobOperationsDefinition.listBlobContainers, endpoint.getConfiguration().getOperation());
        assertTrue(endpoint.getConfiguration().isCloseStreamAfterRead());
        assertTrue(endpoint.getConfiguration().isCloseStreamAfterWrite());
    }

    @Test
    void testCreateEndpointWithMaxConfig() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());
        context.getRegistry().bind("metadata", Collections.emptyMap());

        final String uri = "azure-storage-blob://camelazure/container"
                           + "?blobName=blob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL&blobType=pageblob"
                           + "&fileDir=/tmp&blobOffset=512&operation=clearPageBlob&dataCount=1024"
                           + "&closeStreamAfterRead=false&closeStreamAfterWrite=false";
        final BlobEndpoint endpoint = (BlobEndpoint) context.getEndpoint(uri);

        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("blob", endpoint.getConfiguration().getBlobName());
        assertNull(endpoint.getConfiguration().getServiceClient());
        assertNotNull(endpoint.getConfiguration().getCredentials());

        assertEquals(BlobType.pageblob, endpoint.getConfiguration().getBlobType());
        assertEquals("/tmp", endpoint.getConfiguration().getFileDir());
        assertEquals(Long.valueOf(512L), endpoint.getConfiguration().getBlobOffset());
        assertEquals(Long.valueOf(1024L), endpoint.getConfiguration().getDataCount());
        assertEquals(BlobOperationsDefinition.clearPageBlob, endpoint.getConfiguration().getOperation());
        assertFalse(endpoint.getConfiguration().isCloseStreamAfterRead());
        assertFalse(endpoint.getConfiguration().isCloseStreamAfterWrite());
    }

    @Test
    void testNoBlobNameProducerWithOpThatNeedsBlobName() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        BlobEndpoint endpointWithOp = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?operation=deleteBlob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");

        Producer producer = endpointWithOp.createProducer();
        DefaultExchange exchange = new DefaultExchange(context);

        assertThrows(IllegalArgumentException.class, () -> producer.process(exchange));
    }

    @Test
    void testHierarchicalBlobName() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob/sub&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");
        assertEquals("blob/sub", endpoint.getConfiguration().getBlobName());
    }

    @Test
    void testExtraPathSegmentsAfterContainerFail() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        // the path after the container used to be dropped, and the producer then worked on another blob
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint(
                        "azure-storage-blob://camelazure/container/folder/file.txt?credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL"));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("extra path segments [folder/file.txt] are not supported"),
                e.getCause().getMessage());
        assertTrue(e.getCause().getMessage().contains("blobName option"), e.getCause().getMessage());
    }

    @Test
    void testContainerWithBlobNameOptionAndTrailingSlash() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        BlobEndpoint endpoint = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?blobName=folder/file.txt&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");
        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("folder/file.txt", endpoint.getConfiguration().getBlobName());

        // a trailing slash after the container is not an extra path segment
        BlobEndpoint trailing = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/other/?credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");
        assertEquals("camelazure", trailing.getConfiguration().getAccountName());
        assertEquals("other", trailing.getConfiguration().getContainerName());

        // nor after the account name only
        BlobEndpoint accountOnly = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/?credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");
        assertEquals("camelazure", accountOnly.getConfiguration().getAccountName());
        assertNull(accountOnly.getConfiguration().getContainerName());
    }

    @Test
    void testCreateEndpointWithChangeFeedConfig() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());
        context.getRegistry().bind("metadata", Collections.emptyMap());
        context.getRegistry().bind("starttime",
                OffsetDateTime.of(LocalDate.of(2021, 8, 4), LocalTime.of(11, 5), ZoneOffset.ofHours(0)));
        context.getRegistry().bind("endtime",
                OffsetDateTime.of(LocalDate.of(2021, 12, 4), LocalTime.of(11, 5), ZoneOffset.ofHours(0)));

        final String uri = "azure-storage-blob://camelazure"
                           + "?credentials=#creds"
                           + "&credentialType=SHARED_KEY_CREDENTIAL"
                           + "&operation=getChangeFeed"
                           + "&changeFeedStartTime=#starttime"
                           + "&changeFeedEndTime=#endtime";
        final BlobEndpoint endpoint = (BlobEndpoint) context.getEndpoint(uri);

        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertNull(endpoint.getConfiguration().getServiceClient());
        assertNotNull(endpoint.getConfiguration().getCredentials());

        assertEquals(BlobOperationsDefinition.getChangeFeed, endpoint.getConfiguration().getOperation());
        assertEquals(OffsetDateTime.parse("2021-08-04T11:05Z"), endpoint.getConfiguration().getChangeFeedStartTime());
        assertEquals(OffsetDateTime.parse("2021-12-04T11:05Z"), endpoint.getConfiguration().getChangeFeedEndTime());
        assertEquals(CredentialType.SHARED_KEY_CREDENTIAL, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testCreateEndpointWithMinConfigNoCredentialType() {
        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob");

        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("blob", endpoint.getConfiguration().getBlobName());
        assertNull(endpoint.getConfiguration().getCredentials());
        assertEquals(CredentialType.AZURE_IDENTITY, endpoint.getConfiguration().getCredentialType());
        assertEquals(BlobType.blockblob, endpoint.getConfiguration().getBlobType());
        assertNull(endpoint.getConfiguration().getFileDir());
        assertEquals(Long.valueOf(0L), endpoint.getConfiguration().getBlobOffset());
        assertEquals(BlobOperationsDefinition.listBlobContainers, endpoint.getConfiguration().getOperation());
        assertTrue(endpoint.getConfiguration().isCloseStreamAfterRead());
        assertTrue(endpoint.getConfiguration().isCloseStreamAfterWrite());
        assertEquals(CredentialType.AZURE_IDENTITY, endpoint.getConfiguration().getCredentialType());
    }

    @Test
    void testCreateEndpointWithDeleteAfterRead() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL&deleteAfterRead=true");

        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("blob", endpoint.getConfiguration().getBlobName());
        assertTrue(endpoint.getConfiguration().isDeleteAfterRead());
        assertFalse(endpoint.getConfiguration().isMoveAfterRead());
    }

    @Test
    void testCreateEndpointWithMoveAfterRead() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL"
                             + "&moveAfterRead=true&destinationContainer=archive");

        assertEquals("camelazure", endpoint.getConfiguration().getAccountName());
        assertEquals("container", endpoint.getConfiguration().getContainerName());
        assertEquals("blob", endpoint.getConfiguration().getBlobName());
        assertFalse(endpoint.getConfiguration().isDeleteAfterRead());
        assertTrue(endpoint.getConfiguration().isMoveAfterRead());
        assertEquals("archive", endpoint.getConfiguration().getDestinationContainer());
    }

    @Test
    void testCreateEndpointWithMoveAfterReadFullConfig() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL"
                             + "&moveAfterRead=true&destinationContainer=archive"
                             + "&destinationBlobPrefix=processed/&destinationBlobSuffix=.done"
                             + "&removePrefixOnMove=true&prefix=incoming/");

        assertTrue(endpoint.getConfiguration().isMoveAfterRead());
        assertEquals("archive", endpoint.getConfiguration().getDestinationContainer());
        assertEquals("processed/", endpoint.getConfiguration().getDestinationBlobPrefix());
        assertEquals(".done", endpoint.getConfiguration().getDestinationBlobSuffix());
        assertTrue(endpoint.getConfiguration().isRemovePrefixOnMove());
        assertEquals("incoming/", endpoint.getConfiguration().getPrefix());
    }

    @Test
    void testDeleteAfterReadDefaultIsFalse() {
        context.getRegistry().bind("creds", storageSharedKeyCredential());

        final BlobEndpoint endpoint = (BlobEndpoint) context
                .getEndpoint(
                        "azure-storage-blob://camelazure/container?blobName=blob&credentials=#creds&credentialType=SHARED_KEY_CREDENTIAL");

        assertFalse(endpoint.getConfiguration().isDeleteAfterRead());
        assertFalse(endpoint.getConfiguration().isMoveAfterRead());
        assertNull(endpoint.getConfiguration().getDestinationContainer());
        assertNull(endpoint.getConfiguration().getDestinationBlobPrefix());
        assertNull(endpoint.getConfiguration().getDestinationBlobSuffix());
        assertFalse(endpoint.getConfiguration().isRemovePrefixOnMove());
    }

    @Test
    void testBlobServiceClientEndpointOptionIsUsed() {
        final BlobConfiguration configuration = new BlobConfiguration();
        configuration.setCredentials(storageSharedKeyCredential());
        configuration.setCredentialType(SHARED_KEY_CREDENTIAL);
        final BlobServiceClient endpointClient = BlobClientFactory.createBlobServiceClient(configuration);
        final BlobServiceClient serviceClient = BlobClientFactory.createBlobServiceClient(configuration);
        context.getRegistry().bind("endpointClient", endpointClient);
        context.getRegistry().bind("serviceClient", serviceClient);

        final BlobEndpoint endpoint = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/container?blobServiceClient=#endpointClient&serviceClient=#serviceClient");
        endpoint.start();
        try {
            assertSame(endpointClient, endpoint.getBlobServiceClient());
        } finally {
            endpoint.stop();
        }

        // without the endpoint option, the serviceClient option is used
        final BlobEndpoint other = (BlobEndpoint) context.getEndpoint(
                "azure-storage-blob://camelazure/other?serviceClient=#serviceClient");
        other.start();
        try {
            assertSame(serviceClient, other.getBlobServiceClient());
        } finally {
            other.stop();
        }
    }

    private StorageSharedKeyCredential storageSharedKeyCredential() {
        return new StorageSharedKeyCredential("fakeuser", "fakekey");
    }

    @ParameterizedTest
    @EnumSource(value = CredentialType.class, mode = EnumSource.Mode.EXCLUDE,
                names = { "SHARED_ACCOUNT_KEY", "SHARED_KEY_CREDENTIAL", "AZURE_SAS", "AZURE_IDENTITY" })
    void testUnsupportedCredentialTypeFails(CredentialType type) {
        // an unsupported credential type must not fall back to the DefaultAzureCredential of azure-identity
        final BlobConfiguration configuration = new BlobConfiguration();
        configuration.setAccountName("camelazure");
        configuration.setAccessKey("fake");
        configuration.setCredentialType(type);

        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> BlobClientFactory.createBlobServiceClient(configuration));
        assertTrue(e.getMessage().contains(type.name()), e.getMessage());
    }

    @Test
    void testUnsupportedCredentialTypeFailsAtEndpointStart() {
        // the endpoint starts as soon as it is created, as the context is started
        ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                () -> context.getEndpoint("azure-storage-blob://camelazure/container?blobName=blob&credentialType=CLIENT_SECRET"
                                          + "&azureClientId=id&azureClientSecret=secret&azureTenantId=tenant"));
        assertInstanceOf(IllegalArgumentException.class, e.getCause());
        assertTrue(e.getCause().getMessage().contains("CLIENT_SECRET"), e.getCause().getMessage());
    }

    @Test
    void testSharedAccountKeyCredentialType() {
        final BlobConfiguration configuration = new BlobConfiguration();
        configuration.setAccountName("camelazure");
        configuration.setAccessKey("ZmFrZQ==");
        configuration.setCredentialType(CredentialType.SHARED_ACCOUNT_KEY);

        final BlobServiceClient client = BlobClientFactory.createBlobServiceClient(configuration);
        assertEquals("camelazure", client.getAccountName());
    }
}
