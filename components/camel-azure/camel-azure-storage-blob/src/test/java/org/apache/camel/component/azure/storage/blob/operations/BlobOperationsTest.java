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
package org.apache.camel.component.azure.storage.blob.operations;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.azure.core.http.HttpHeaderName;
import com.azure.core.http.HttpHeaders;
import com.azure.core.http.HttpResponse;
import com.azure.core.http.rest.ResponseBase;
import com.azure.storage.blob.models.AccessTier;
import com.azure.storage.blob.models.BlobDownloadHeaders;
import com.azure.storage.blob.models.BlobErrorCode;
import com.azure.storage.blob.models.BlobImmutabilityPolicy;
import com.azure.storage.blob.models.BlobImmutabilityPolicyMode;
import com.azure.storage.blob.models.BlobLegalHoldResult;
import com.azure.storage.blob.models.BlobProperties;
import com.azure.storage.blob.models.BlobRequestConditions;
import com.azure.storage.blob.models.BlobStorageException;
import com.azure.storage.blob.models.BlockBlobItem;
import com.azure.storage.blob.models.PageBlobItem;
import com.azure.storage.blob.models.PageBlobRequestConditions;
import com.azure.storage.blob.models.PageRange;
import com.azure.storage.blob.models.RehydratePriority;
import com.azure.storage.blob.specialized.BlobClientBase;
import com.azure.storage.blob.specialized.BlobLeaseClient;
import org.apache.camel.Exchange;
import org.apache.camel.InvalidPayloadException;
import org.apache.camel.component.azure.storage.blob.BlobBlock;
import org.apache.camel.component.azure.storage.blob.BlobConfiguration;
import org.apache.camel.component.azure.storage.blob.BlobConstants;
import org.apache.camel.component.azure.storage.blob.BlobType;
import org.apache.camel.component.azure.storage.blob.client.BlobClientWrapper;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@ExtendWith(MockitoExtension.class)
class BlobOperationsTest extends CamelTestSupport {

    private BlobConfiguration configuration;

    @Mock
    private BlobClientWrapper client;

    @BeforeEach
    public void setup() {
        configuration = new BlobConfiguration();
        configuration.setAccountName("cameldev");
        configuration.setContainerName("awesome2");
    }

    @Test
    void testGetBlob() throws IOException {
        // mocking
        final Map<String, Object> mockedResults = new HashMap<>();
        mockedResults.put("inputStream", new ByteArrayInputStream("testInput".getBytes(Charset.defaultCharset())));
        mockedResults.put("properties", createBlobProperties());

        when(client.withSnapshot(any())).thenReturn(client);
        when(client.withVersion(any())).thenReturn(client);
        when(client.openInputStream(any(), any())).thenReturn(mockedResults);

        final Exchange exchange = new DefaultExchange(context);

        // first: test with no exchange provided
        final BlobOperations operations = new BlobOperations(configuration, client);

        final BlobOperationResponse response = operations.getBlob(null);

        assertNotNull(response);
        assertNotNull(response.getBody());
        assertNotNull(response.getHeaders());
        assertNotNull(response.getHeaders().get(BlobConstants.CREATION_TIME));
        assertEquals("testInput", new BufferedReader(new InputStreamReader((InputStream) response.getBody())).readLine());

        // second: test with exchange provided
        configuration.setBlobType(BlobType.blockblob);
        final BlobOperationResponse response2 = operations.getBlob(exchange);

        assertNotNull(response2);
        assertNotNull(response2.getBody());
        assertNotNull(response2.getHeaders());
        assertNotNull(response2.getHeaders().get(BlobConstants.CREATION_TIME));

        // third: test with exchange provided but with outputstream set
        // mocking
        final ResponseBase<BlobDownloadHeaders, Void> mockedResults2 = new ResponseBase<>(
                null, 200, new HttpHeaders().set("x-test-header", "123"), null, new BlobDownloadHeaders().setETag("tag1"));
        when(client.downloadWithResponse(any(), any(), any(), any(), anyBoolean(), any())).thenReturn(mockedResults2);
        exchange.getIn().setBody(new ByteArrayOutputStream());

        final BlobOperationResponse response3 = operations.getBlob(exchange);

        assertNotNull(response3);
        assertNotNull(response3.getBody());
        assertNotNull(response3.getHeaders());
        assertEquals("tag1", response3.getHeaders().get(BlobConstants.E_TAG));
    }

    @Test
    void testGetBlobWithFileBodyDoesNotWriteIntoTheFile(@TempDir Path dir) throws IOException {
        // a File body converts to an OutputStream, but only an OutputStream body is written to
        final Path file = Files.writeString(dir.resolve("local.txt"), "local file content");

        final Map<String, Object> mockedResults = new HashMap<>();
        mockedResults.put("inputStream", new ByteArrayInputStream("Hello Camel".getBytes(StandardCharsets.UTF_8)));
        mockedResults.put("properties", createBlobProperties());

        when(client.withSnapshot(any())).thenReturn(client);
        when(client.withVersion(any())).thenReturn(client);
        when(client.openInputStream(any(), any())).thenReturn(mockedResults);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(file.toFile());

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.getBlob(exchange);

        assertEquals("Hello Camel", new String(((InputStream) response.getBody()).readAllBytes(), StandardCharsets.UTF_8));
        assertEquals("local file content", Files.readString(file));
        verify(client, never()).downloadWithResponse(any(), any(), any(), any(), anyBoolean(), any());
    }

    @Test
    void testCommitAppendBlobWithoutBodyDoesNotCreateTheBlob() {
        final Exchange exchange = new DefaultExchange(context);

        final BlobOperations operations = new BlobOperations(configuration, client);

        assertThrows(InvalidPayloadException.class, () -> operations.commitAppendBlob(exchange));
        verify(client, never()).createAppendBlob(any(), any(), any(), any());
    }

    @Test
    void testUploadPageBlobWithoutBodyDoesNotCreateTheBlob() {
        final Exchange exchange = new DefaultExchange(context);

        final BlobOperations operations = new BlobOperations(configuration, client);

        assertThrows(InvalidPayloadException.class, () -> operations.uploadPageBlob(exchange));
        verify(client, never()).createPageBlob(anyLong(), any(), any(), any(), any(), any());
    }

    @Test
    void testDownloadBlobToFileRejectsPathTraversalName() {
        // a blob name is influenced by whoever writes to the container and may contain ../ segments;
        // the download must stay within the configured fileDir
        configuration.setFileDir("/tmp/camel-azure-blob-download");
        when(client.getBlobName()).thenReturn("../escaped/PROOF_PWNED");

        final BlobOperations operations = new BlobOperations(configuration, client);
        final Exchange exchange = new DefaultExchange(context);

        assertThrows(IllegalArgumentException.class, () -> operations.downloadBlobToFile(exchange));
    }

    @Test
    void testUploadBlockBlob() throws Exception {
        // mocking
        final BlockBlobItem blockBlobItem = new BlockBlobItem("testTag", OffsetDateTime.now(), null, false, null);
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "123");

        when(client.uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, blockBlobItem, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new ByteArrayInputStream("test".getBytes(Charset.defaultCharset())));

        // test upload with input stream
        final BlobOperations operations = new BlobOperations(configuration, client);

        final BlobOperationResponse operationResponse = operations.uploadBlockBlob(exchange);

        assertNotNull(operationResponse);
        assertTrue((boolean) operationResponse.getBody());
        assertNotNull(operationResponse.getHeaders());
        assertEquals("testTag", operationResponse.getHeaders().get(BlobConstants.E_TAG));
        assertEquals("123", ((HttpHeaders) operationResponse.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
    }

    @Test
    void testUploadBlockBlobWithLease() throws Exception {
        final BlockBlobItem blockBlobItem = new BlockBlobItem("testTag", OffsetDateTime.now(), null, false, null);
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "123");

        when(client.uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, blockBlobItem, null));
        final BlobLeaseClient leaseClient = mock(BlobLeaseClient.class);
        when(leaseClient.acquireLease(anyInt())).thenReturn("leaseId");
        when(client.getLeaseClient()).thenReturn(leaseClient);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new ByteArrayInputStream("test".getBytes(Charset.defaultCharset())));

        final BlobOperations operations = new BlobOperations(configuration, client);
        configuration.setLeaseBlob(true);
        configuration.setLeaseDurationInSeconds(-1);

        final BlobOperationResponse operationResponse = operations.uploadBlockBlob(exchange);

        assertNotNull(operationResponse);
        assertTrue((boolean) operationResponse.getBody());
        assertNotNull(operationResponse.getHeaders());
        assertEquals("testTag", operationResponse.getHeaders().get(BlobConstants.E_TAG));
        assertEquals("123", ((HttpHeaders) operationResponse.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());

        verify(client, times(1)).getLeaseClient();
        verify(leaseClient, times(1)).acquireLease(-1);
    }

    @Test
    void testStageBlockBlobList() throws Exception {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "123");
        when(client.stageBlockBlob(anyString(), any(), anyLong(), any(), any(), any())).thenReturn(httpHeaders);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("test");
        exchange.getIn().setHeader(BlobConstants.COMMIT_BLOCK_LIST_LATER, true);

        // test
        final BlobOperations operations = new BlobOperations(configuration, client);

        // in case of invalid payload
        assertThrows(IllegalArgumentException.class, () -> operations.stageBlockBlobList(exchange));

        // in case of correct payload
        exchange.getIn().setBody(BlobBlock.createBlobBlock("1", new ByteArrayInputStream("test".getBytes())));

        // test again
        final BlobOperationResponse response = operations.stageBlockBlobList(exchange);

        assertNotNull(response);
        assertTrue((boolean) response.getBody());
    }

    @Test
    void testGetBlobWithSnapshotIdReadsFromScopedClient() throws IOException {
        final String snapshotId = "2026-04-15T10:00:00.0000000Z";
        final BlobClientWrapper snapshotScopedClient = mock(BlobClientWrapper.class);

        final Map<String, Object> mockedResults = new HashMap<>();
        mockedResults.put("inputStream", new ByteArrayInputStream("fromSnapshot".getBytes(Charset.defaultCharset())));
        mockedResults.put("properties", createBlobProperties());

        when(client.withSnapshot(snapshotId)).thenReturn(snapshotScopedClient);
        when(snapshotScopedClient.withVersion(any())).thenReturn(snapshotScopedClient);
        when(snapshotScopedClient.openInputStream(any(), any())).thenReturn(mockedResults);

        configuration.setSnapshotId(snapshotId);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.getBlob(null);

        assertNotNull(response);
        assertEquals("fromSnapshot",
                new BufferedReader(new InputStreamReader((InputStream) response.getBody())).readLine());

        verify(client, times(1)).withSnapshot(snapshotId);
        verify(snapshotScopedClient, times(1)).openInputStream(any(), any());
    }

    @Test
    void testGetBlobWithSnapshotIdHeaderOverridesConfig() throws IOException {
        final String configuredSnapshotId = "2026-04-15T10:00:00.0000000Z";
        final String headerSnapshotId = "2026-04-16T12:00:00.0000000Z";
        final BlobClientWrapper snapshotScopedClient = mock(BlobClientWrapper.class);

        final Map<String, Object> mockedResults = new HashMap<>();
        mockedResults.put("inputStream", new ByteArrayInputStream("fromHeader".getBytes(Charset.defaultCharset())));
        mockedResults.put("properties", createBlobProperties());

        when(client.withSnapshot(headerSnapshotId)).thenReturn(snapshotScopedClient);
        when(snapshotScopedClient.withVersion(any())).thenReturn(snapshotScopedClient);
        when(snapshotScopedClient.openInputStream(any(), any())).thenReturn(mockedResults);

        configuration.setSnapshotId(configuredSnapshotId);
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.BLOB_SNAPSHOT_ID, headerSnapshotId);

        final BlobOperations operations = new BlobOperations(configuration, client);
        operations.getBlob(exchange);

        verify(client, times(1)).withSnapshot(headerSnapshotId);
    }

    @Test
    void testGetBlobWithVersionIdReadsFromScopedClient() throws IOException {
        final String versionId = "2026-04-15T10:00:00.0000000Z";
        final BlobClientWrapper versionScopedClient = mock(BlobClientWrapper.class);

        final Map<String, Object> mockedResults = new HashMap<>();
        mockedResults.put("inputStream", new ByteArrayInputStream("fromVersion".getBytes(Charset.defaultCharset())));
        mockedResults.put("properties", createBlobProperties());

        when(client.withSnapshot(any())).thenReturn(client);
        when(client.withVersion(versionId)).thenReturn(versionScopedClient);
        when(versionScopedClient.openInputStream(any(), any())).thenReturn(mockedResults);

        configuration.setVersionId(versionId);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.getBlob(null);

        assertNotNull(response);
        assertEquals("fromVersion",
                new BufferedReader(new InputStreamReader((InputStream) response.getBody())).readLine());

        verify(client, times(1)).withVersion(versionId);
        verify(versionScopedClient, times(1)).openInputStream(any(), any());
    }

    @Test
    void testGetBlobWithVersionIdHeaderOverridesConfig() throws IOException {
        final String configuredVersionId = "2026-04-15T10:00:00.0000000Z";
        final String headerVersionId = "2026-04-16T12:00:00.0000000Z";
        final BlobClientWrapper versionScopedClient = mock(BlobClientWrapper.class);

        final Map<String, Object> mockedResults = new HashMap<>();
        mockedResults.put("inputStream", new ByteArrayInputStream("fromHeader".getBytes(Charset.defaultCharset())));
        mockedResults.put("properties", createBlobProperties());

        when(client.withSnapshot(any())).thenReturn(client);
        when(client.withVersion(headerVersionId)).thenReturn(versionScopedClient);
        when(versionScopedClient.openInputStream(any(), any())).thenReturn(mockedResults);

        configuration.setVersionId(configuredVersionId);
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.BLOB_VERSION_ID, headerVersionId);

        final BlobOperations operations = new BlobOperations(configuration, client);
        operations.getBlob(exchange);

        verify(client, times(1)).withVersion(headerVersionId);
    }

    @Test
    void testSetBlobTags() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "123");

        when(client.setTags(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 204, httpHeaders, null, null));

        final Map<String, String> tags = new HashMap<>();
        tags.put("status", "quarantine");
        tags.put("category", "document");

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.BLOB_TAGS, tags);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobTags(exchange);

        assertNotNull(response);
        assertTrue((boolean) response.getBody());
        assertNotNull(response.getHeaders());
        assertEquals("123", ((HttpHeaders) response.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
    }

    @Test
    void testSetBlobTagsFromBody() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "456");

        when(client.setTags(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 204, httpHeaders, null, null));

        final Map<String, String> tags = new HashMap<>();
        tags.put("owner", "test-user");

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(tags);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobTags(exchange);

        assertNotNull(response);
        assertTrue((boolean) response.getBody());
    }

    @Test
    void testSetBlobTagsWithNoTagsThrows() {
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("not-a-map");

        final BlobOperations operations = new BlobOperations(configuration, client);
        assertThrows(IllegalArgumentException.class, () -> operations.setBlobTags(exchange));
    }

    @SuppressWarnings("unchecked")
    @Test
    void testGetBlobTags() {
        final Map<String, String> tags = new HashMap<>();
        tags.put("status", "clean");
        tags.put("scannedBy", "antivirus");

        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "789");

        when(client.getTags(any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, tags, null));

        final Exchange exchange = new DefaultExchange(context);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.getBlobTags(exchange);

        assertNotNull(response);
        assertNotNull(response.getBody());
        final Map<String, String> resultTags = (Map<String, String>) response.getBody();
        assertEquals("clean", resultTags.get("status"));
        assertEquals("antivirus", resultTags.get("scannedBy"));
        assertEquals(tags, response.getHeaders().get(BlobConstants.BLOB_TAGS));
        assertEquals("789", ((HttpHeaders) response.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
    }

    @Test
    void testSetBlobLegalHoldFromHeader() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "111");
        final BlobLegalHoldResult legalHoldResult = mock(BlobLegalHoldResult.class);
        when(legalHoldResult.hasLegalHold()).thenReturn(true);

        when(client.setLegalHold(eq(true), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, legalHoldResult, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.BLOB_LEGAL_HOLD, true);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobLegalHold(exchange);

        assertNotNull(response);
        assertTrue((boolean) response.getBody());
        assertEquals(true, response.getHeaders().get(BlobConstants.BLOB_LEGAL_HOLD));
        assertEquals("111", ((HttpHeaders) response.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
    }

    @Test
    void testSetBlobLegalHoldFromBody() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "222");
        final BlobLegalHoldResult legalHoldResult = mock(BlobLegalHoldResult.class);
        when(legalHoldResult.hasLegalHold()).thenReturn(false);

        when(client.setLegalHold(eq(false), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, legalHoldResult, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(false);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobLegalHold(exchange);

        assertNotNull(response);
        assertFalse((boolean) response.getBody());
        assertEquals(false, response.getHeaders().get(BlobConstants.BLOB_LEGAL_HOLD));
    }

    @Test
    void testSetBlobLegalHoldWithNoFlagThrows() {
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("not-a-boolean");

        final BlobOperations operations = new BlobOperations(configuration, client);
        assertThrows(IllegalArgumentException.class, () -> operations.setBlobLegalHold(exchange));
    }

    @Test
    void testSetBlobImmutabilityPolicyFromHeaders() {
        final OffsetDateTime expiryTime = OffsetDateTime.now().plusDays(7);
        final BlobImmutabilityPolicy persistedPolicy
                = new BlobImmutabilityPolicy().setExpiryTime(expiryTime).setPolicyMode(BlobImmutabilityPolicyMode.LOCKED);
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "333");

        when(client.setImmutabilityPolicy(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, persistedPolicy, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.BLOB_IMMUTABILITY_POLICY_EXPIRY_TIME, expiryTime);
        exchange.getIn().setHeader(BlobConstants.BLOB_IMMUTABILITY_POLICY_MODE, BlobImmutabilityPolicyMode.LOCKED);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobImmutabilityPolicy(exchange);

        assertNotNull(response);
        final BlobImmutabilityPolicy result = (BlobImmutabilityPolicy) response.getBody();
        assertNotNull(result);
        assertEquals(expiryTime, result.getExpiryTime());
        assertEquals(BlobImmutabilityPolicyMode.LOCKED, result.getPolicyMode());
        assertEquals(expiryTime, response.getHeaders().get(BlobConstants.BLOB_IMMUTABILITY_POLICY_EXPIRY_TIME));
        assertEquals(BlobImmutabilityPolicyMode.LOCKED,
                response.getHeaders().get(BlobConstants.BLOB_IMMUTABILITY_POLICY_MODE));
    }

    @Test
    void testSetBlobImmutabilityPolicyDefaultsToUnlocked() {
        final OffsetDateTime expiryTime = OffsetDateTime.now().plusDays(1);
        final BlobImmutabilityPolicy persistedPolicy
                = new BlobImmutabilityPolicy().setExpiryTime(expiryTime).setPolicyMode(BlobImmutabilityPolicyMode.UNLOCKED);
        final HttpHeaders httpHeaders = new HttpHeaders();

        when(client.setImmutabilityPolicy(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, persistedPolicy, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.BLOB_IMMUTABILITY_POLICY_EXPIRY_TIME, expiryTime);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobImmutabilityPolicy(exchange);

        assertNotNull(response);
        assertEquals(BlobImmutabilityPolicyMode.UNLOCKED,
                ((BlobImmutabilityPolicy) response.getBody()).getPolicyMode());
    }

    @Test
    void testSetBlobImmutabilityPolicyFromBody() {
        final OffsetDateTime expiryTime = OffsetDateTime.now().plusDays(3);
        final BlobImmutabilityPolicy bodyPolicy
                = new BlobImmutabilityPolicy().setExpiryTime(expiryTime).setPolicyMode(BlobImmutabilityPolicyMode.UNLOCKED);
        final HttpHeaders httpHeaders = new HttpHeaders();

        when(client.setImmutabilityPolicy(eq(bodyPolicy), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, bodyPolicy, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(bodyPolicy);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobImmutabilityPolicy(exchange);

        assertNotNull(response);
        assertEquals(expiryTime, ((BlobImmutabilityPolicy) response.getBody()).getExpiryTime());
        verify(client, times(1)).setImmutabilityPolicy(eq(bodyPolicy), any(), any());
    }

    @Test
    void testSetBlobImmutabilityPolicyWithoutExpiryThrows() {
        final Exchange exchange = new DefaultExchange(context);

        final BlobOperations operations = new BlobOperations(configuration, client);
        assertThrows(IllegalArgumentException.class, () -> operations.setBlobImmutabilityPolicy(exchange));
    }

    @Test
    void testUndeleteBlob() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "777");

        when(client.undelete(any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, null, null));

        final Exchange exchange = new DefaultExchange(context);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.undeleteBlob(exchange);

        assertNotNull(response);
        assertTrue((boolean) response.getBody());
        assertEquals("777", ((HttpHeaders) response.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
        verify(client, times(1)).undelete(any());
    }

    @Test
    void testSetBlobTierFromHeader() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "111");

        when(client.setAccessTier(eq(AccessTier.COOL), eq(null), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, null, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.ACCESS_TIER, AccessTier.COOL);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobTier(exchange);

        assertNotNull(response);
        assertEquals(AccessTier.COOL, response.getBody());
        assertEquals(AccessTier.COOL, response.getHeaders().get(BlobConstants.ACCESS_TIER));
        assertEquals("111", ((HttpHeaders) response.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
        verify(client, times(1)).setAccessTier(eq(AccessTier.COOL), eq(null), any(), any());
    }

    @Test
    void testSetBlobTierFromBodyWithRehydratePriority() {
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "222");

        when(client.setAccessTier(eq(AccessTier.HOT), eq(RehydratePriority.HIGH), any(), any()))
                .thenReturn(new ResponseBase<>(null, 200, httpHeaders, null, null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(AccessTier.HOT);
        exchange.getIn().setHeader(BlobConstants.REHYDRATE_PRIORITY, RehydratePriority.HIGH);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.setBlobTier(exchange);

        assertNotNull(response);
        assertEquals(AccessTier.HOT, response.getBody());
        assertEquals(AccessTier.HOT, response.getHeaders().get(BlobConstants.ACCESS_TIER));
        verify(client, times(1)).setAccessTier(eq(AccessTier.HOT), eq(RehydratePriority.HIGH), any(), any());
    }

    @Test
    void testSetBlobTierWithNoTierThrows() {
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("not-an-access-tier");

        final BlobOperations operations = new BlobOperations(configuration, client);
        assertThrows(IllegalArgumentException.class, () -> operations.setBlobTier(exchange));
    }

    @Test
    void testCreateBlobSnapshot() {
        final String snapshotId = "2026-04-15T10:00:00.0000000Z";
        final HttpHeaders httpHeaders = new HttpHeaders().set("x-test-header", "123");

        final BlobClientBase snapshotClient = mock(BlobClientBase.class);
        when(snapshotClient.getSnapshotId()).thenReturn(snapshotId);

        when(client.createSnapshot(any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, httpHeaders, snapshotClient, null));

        final Exchange exchange = new DefaultExchange(context);

        final BlobOperations operations = new BlobOperations(configuration, client);
        final BlobOperationResponse response = operations.createBlobSnapshot(exchange);

        assertNotNull(response);
        assertEquals(snapshotId, response.getBody());
        assertNotNull(response.getHeaders());
        assertEquals(snapshotId, response.getHeaders().get(BlobConstants.BLOB_SNAPSHOT_ID));
        assertEquals("123", ((HttpHeaders) response.getHeaders().get(BlobConstants.RAW_HTTP_HEADERS))
                .get("x-test-header").getValue());
    }

    @Test
    void testCopyBlobValidatesSourceNames() {
        when(client.copyBlob(any(), any(), any(), any())).thenReturn("copyId");
        final BlobOperations operations = new BlobOperations(configuration, client);

        for (String account : new String[] { "abc", "account1", "a23456789012345678901234" }) {
            for (String container : new String[] { "abc", "container-1", "$root", "$web", "a".repeat(63) }) {
                assertEquals("copyId", operations.copyBlob(copyBlobExchange(account, container)).getBody());
            }
        }

        // invalid account names: URL injection (host/path, query, fragment, userinfo, port), length, uppercase, hyphen
        for (String account : new String[] {
                "ab", "a234567890123456789012345", "Account", "acc.ount", "acc/ount", "acc?x", "acc#x", "user@acc",
                "acc:8080", "acc-1" }) {
            assertThrows(IllegalArgumentException.class,
                    () -> operations.copyBlob(copyBlobExchange(account, "container")), account);
        }
        // invalid container names: URL injection (path, query, fragment, userinfo, port), length, uppercase, hyphens, $logs
        for (String container : new String[] {
                "ab", "a".repeat(64), "Container", "con.tainer", "con/tainer", "con?x", "con#x", "con@x", "con:80",
                "-container", "container-", "con--tainer", "$logs" }) {
            assertThrows(IllegalArgumentException.class,
                    () -> operations.copyBlob(copyBlobExchange("account", container)), container);
        }
        verify(client, times(15)).copyBlob(any(), any(), any(), any());
    }

    private Exchange copyBlobExchange(String accountName, String containerName) {
        final Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setHeader(BlobConstants.BLOB_NAME, "blob");
        exchange.getMessage().setHeader(BlobConstants.SOURCE_BLOB_ACCOUNT_NAME, accountName);
        exchange.getMessage().setHeader(BlobConstants.SOURCE_BLOB_CONTAINER_NAME, containerName);
        return exchange;
    }

    @Test
    void testCreatePageBlobSizeReachesTheEndOfTheRange() {
        when(client.createPageBlob(anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), pageBlobItem(), null));

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.PAGE_BLOB_RANGE, new PageRange().setStart(512).setEnd(1023));

        new BlobOperations(configuration, client).createPageBlob(exchange);

        verify(client).createPageBlob(eq(1024L), any(), any(), any(), any(), any());
    }

    @Test
    void testUploadPageBlobCreatingTheBlobDoesNotReuseTheReleasedLease() throws Exception {
        when(client.pageBlobExists()).thenReturn(false);
        when(client.createPageBlob(anyLong(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), pageBlobItem(), null));
        when(client.uploadPageBlob(any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), pageBlobItem(), null));
        final BlobLeaseClient leaseClient = mock(BlobLeaseClient.class);
        when(leaseClient.acquireLease(anyInt())).thenReturn("lease1", "lease2");
        when(client.getLeaseClient()).thenReturn(leaseClient);
        configuration.setLeaseBlob(true);

        final BlobRequestConditions conditions = new BlobRequestConditions().setIfNoneMatch("*");
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(new byte[512]);
        exchange.getIn().setHeader(BlobConstants.CREATE_PAGE_BLOB, true);
        exchange.getIn().setHeader(BlobConstants.PAGE_BLOB_RANGE, new PageRange().setStart(0).setEnd(511));
        exchange.getIn().setHeader(BlobConstants.BLOB_REQUEST_CONDITION, conditions);

        new BlobOperations(configuration, client).uploadPageBlob(exchange);

        final ArgumentCaptor<PageBlobRequestConditions> captor = ArgumentCaptor.forClass(PageBlobRequestConditions.class);
        verify(client).uploadPageBlob(any(), any(), any(), captor.capture(), any());
        assertEquals("lease2", captor.getValue().getLeaseId());
        assertEquals("*", captor.getValue().getIfNoneMatch());
        verify(leaseClient, times(2)).acquireLease(anyInt());
        verify(leaseClient, times(2)).releaseLease();
        // the header does not keep the released lease
        assertNull(conditions.getLeaseId());
    }

    @Test
    void testUploadBlockBlobWithLeaseOfABlobThatDoesNotExist() throws Exception {
        final BlockBlobItem blockBlobItem = new BlockBlobItem("testTag", OffsetDateTime.now(), null, false, null);
        when(client.uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), blockBlobItem, null));
        final BlobStorageException notFound = blobStorageException(BlobErrorCode.BLOB_NOT_FOUND);
        final BlobLeaseClient leaseClient = mock(BlobLeaseClient.class);
        when(leaseClient.acquireLease(anyInt())).thenThrow(notFound);
        when(client.getLeaseClient()).thenReturn(leaseClient);
        configuration.setLeaseBlob(true);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("test");

        final BlobOperationResponse response = new BlobOperations(configuration, client).uploadBlockBlob(exchange);

        assertTrue((boolean) response.getBody());
        final ArgumentCaptor<BlobRequestConditions> captor = ArgumentCaptor.forClass(BlobRequestConditions.class);
        verify(client).uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), captor.capture(), any());
        assertNull(captor.getValue().getLeaseId());
        verify(leaseClient, never()).releaseLease();
    }

    @Test
    void testUploadBlockBlobWithLeaseFailsForOtherErrors() {
        final BlobStorageException conflict = blobStorageException(BlobErrorCode.LEASE_ALREADY_PRESENT);
        final BlobLeaseClient leaseClient = mock(BlobLeaseClient.class);
        when(leaseClient.acquireLease(anyInt())).thenThrow(conflict);
        when(client.getLeaseClient()).thenReturn(leaseClient);
        configuration.setLeaseBlob(true);

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody("test");

        final BlobOperations operations = new BlobOperations(configuration, client);
        assertThrows(BlobStorageException.class, () -> operations.uploadBlockBlob(exchange));
        verify(client, never()).uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void testUploadBlockBlobClosesTheStreamOfAFileBody(@TempDir Path dir) throws Exception {
        final BlockBlobItem blockBlobItem = new BlockBlobItem("testTag", OffsetDateTime.now(), null, false, null);
        when(client.uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), blockBlobItem, null));
        configuration.setCloseStreamAfterWrite(false);

        final Path file = Files.writeString(dir.resolve("data.txt"), "test");
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(file.toFile());

        new BlobOperations(configuration, client).uploadBlockBlob(exchange);

        final ArgumentCaptor<InputStream> captor = ArgumentCaptor.forClass(InputStream.class);
        verify(client).uploadBlockBlob(captor.capture(), anyLong(), any(), any(), any(), any(), any(), any());
        // the stream that the component opened for the file is closed
        assertThrows(IOException.class, () -> captor.getValue().read());
    }

    @Test
    void testUploadBlockBlobKeepsAStreamBodyOpen() throws Exception {
        final BlockBlobItem blockBlobItem = new BlockBlobItem("testTag", OffsetDateTime.now(), null, false, null);
        when(client.uploadBlockBlob(any(), anyLong(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), blockBlobItem, null));
        configuration.setCloseStreamAfterWrite(false);

        final AtomicBoolean closed = new AtomicBoolean();
        final InputStream body = new ByteArrayInputStream("test".getBytes(StandardCharsets.UTF_8)) {
            @Override
            public void close() throws IOException {
                closed.set(true);
                super.close();
            }
        };
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(body);

        new BlobOperations(configuration, client).uploadBlockBlob(exchange);

        assertFalse(closed.get());
    }

    @Test
    void testUploadPageBlobClosesTheStreamOfAFileBody(@TempDir Path dir) throws Exception {
        when(client.pageBlobExists()).thenReturn(true);
        when(client.uploadPageBlob(any(), any(), any(), any(), any()))
                .thenReturn(new ResponseBase<>(null, 201, new HttpHeaders(), pageBlobItem(), null));
        configuration.setCloseStreamAfterWrite(false);

        final Path file = Files.write(dir.resolve("data.bin"), new byte[512]);
        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setBody(file.toFile());
        exchange.getIn().setHeader(BlobConstants.PAGE_BLOB_RANGE, new PageRange().setStart(0).setEnd(511));

        new BlobOperations(configuration, client).uploadPageBlob(exchange);

        final ArgumentCaptor<InputStream> captor = ArgumentCaptor.forClass(InputStream.class);
        verify(client).uploadPageBlob(any(), captor.capture(), any(), any(), any());
        assertThrows(IOException.class, () -> captor.getValue().read());
    }

    @Test
    void testStageBlockBlobListSendsTheContentMd5OnlyForOneBlock() throws Exception {
        when(client.stageBlockBlob(anyString(), any(), anyLong(), any(), any(), any())).thenReturn(new HttpHeaders());
        final byte[] md5 = new byte[] { 1, 2, 3 };

        final Exchange exchange = new DefaultExchange(context);
        exchange.getIn().setHeader(BlobConstants.COMMIT_BLOCK_LIST_LATER, true);
        exchange.getIn().setHeader(BlobConstants.CONTENT_MD5, md5);
        exchange.getIn().setBody(List.of(
                BlobBlock.createBlobBlock("1", new ByteArrayInputStream("one".getBytes())),
                BlobBlock.createBlobBlock("2", new ByteArrayInputStream("two".getBytes()))));

        final BlobOperations operations = new BlobOperations(configuration, client);
        operations.stageBlockBlobList(exchange);

        verify(client).stageBlockBlob(eq("1"), any(), anyLong(), isNull(), any(), any());
        verify(client).stageBlockBlob(eq("2"), any(), anyLong(), isNull(), any(), any());

        // a single block is the whole content
        exchange.getIn().setBody(BlobBlock.createBlobBlock("3", new ByteArrayInputStream("three".getBytes())));
        operations.stageBlockBlobList(exchange);

        verify(client).stageBlockBlob(eq("3"), any(), anyLong(), eq(md5), any(), any());
    }

    private static BlobStorageException blobStorageException(BlobErrorCode errorCode) {
        final HttpResponse response = mock(HttpResponse.class);
        lenient().when(response.getHeaders())
                .thenReturn(new HttpHeaders().set(HttpHeaderName.fromString("x-ms-error-code"), errorCode.toString()));
        return new BlobStorageException(errorCode.toString(), response, null);
    }

    private static PageBlobItem pageBlobItem() {
        return new PageBlobItem("etag", OffsetDateTime.now(), null, false, null, 0L);
    }

    private BlobProperties createBlobProperties() {
        return new BlobProperties(
                OffsetDateTime.now(), null, null, 0L, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null,
                null, null, null, null);
    }
}
