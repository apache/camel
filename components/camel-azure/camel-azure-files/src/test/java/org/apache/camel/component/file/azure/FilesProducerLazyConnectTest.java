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
package org.apache.camel.component.file.azure;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.azure.core.http.HttpResponse;
import com.azure.core.http.rest.Response;
import com.azure.core.http.rest.SimpleResponse;
import com.azure.core.util.Context;
import com.azure.storage.file.share.FileSmbProperties;
import com.azure.storage.file.share.ShareClient;
import com.azure.storage.file.share.ShareDirectoryClient;
import com.azure.storage.file.share.ShareFileClient;
import com.azure.storage.file.share.ShareServiceClient;
import com.azure.storage.file.share.StorageFileOutputStream;
import com.azure.storage.file.share.models.ShareFileHttpHeaders;
import com.azure.storage.file.share.models.ShareFileInfo;
import com.azure.storage.file.share.models.ShareStorageException;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The producer connects lazily on the first exchange instead of at route start, and a failed connect leaves
 * {@link FilesOperations} disconnected so subsequent calls retry connecting.
 */
class FilesProducerLazyConnectTest extends CamelTestSupport {

    private final ShareServiceClient service = mock(ShareServiceClient.class);
    private final ShareClient share = mock(ShareClient.class);
    private final ShareDirectoryClient root = mock(ShareDirectoryClient.class);
    private final ShareDirectoryClient outbox = mock(ShareDirectoryClient.class);
    private final ShareFileClient file = mock(ShareFileClient.class);
    private final StorageFileOutputStream out = mock(StorageFileOutputStream.class);
    private final ByteArrayOutputStream written = new ByteArrayOutputStream();
    private final AtomicBoolean connectRefused = new AtomicBoolean();
    private final AtomicBoolean shareExists = new AtomicBoolean(true);

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.addComponent("azure-files", new MockedShareComponent());
        return context;
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void mockShare() {
        when(service.getShareClient("share")).thenReturn(share);
        when(share.getRootDirectoryClient()).thenReturn(root);
        when(root.getDirectoryPath()).thenReturn("");
        when(outbox.getDirectoryPath()).thenReturn("outbox");
        when(root.existsWithResponse(nullable(Duration.class), any(Context.class))).thenAnswer(inv -> {
            if (connectRefused.get()) {
                throw forbidden("AuthenticationFailed");
            }
            boolean exists = shareExists.get();
            return new SimpleResponse<>(null, exists ? 200 : 404, null, exists);
        });
        when(root.getSubdirectoryClient("outbox")).thenReturn(outbox);
        when(outbox.existsWithResponse(nullable(Duration.class), any(Context.class)))
                .thenReturn(new SimpleResponse<>(null, 200, null, true));
        when(outbox.deleteFileIfExistsWithResponse(anyString(), nullable(Duration.class), any(Context.class)))
                .thenReturn(new SimpleResponse<>(null, 202, null, true));
        when(outbox.getFileClient(anyString())).thenReturn(file);
        Response<ShareFileInfo> created = new SimpleResponse<>(null, 201, null, null);
        when(file.createWithResponse(anyLong(), nullable(ShareFileHttpHeaders.class), nullable(FileSmbProperties.class),
                nullable(String.class), nullable(Map.class), nullable(Duration.class), any(Context.class)))
                .thenReturn(created);
        when(file.getFileOutputStream()).thenReturn(out);
        doAnswer(inv -> {
            written.write((byte[]) inv.getArgument(0), inv.getArgument(1), inv.getArgument(2));
            return null;
        }).when(out).write(any(byte[].class), anyInt(), anyInt());
    }

    @Test
    void producerRouteStartsWhenShareRefusesConnectionAndConnectsOnWrite() throws Exception {
        connectRefused.set(true);

        startWriterRoute();
        verify(root, never()).existsWithResponse(nullable(Duration.class), any(Context.class));

        Exchange first = sendFile("a.txt", "hello");
        GenericFileOperationFailedException failure
                = assertInstanceOf(GenericFileOperationFailedException.class, first.getException());
        assertEquals(403, assertInstanceOf(ShareStorageException.class, failure.getCause()).getStatusCode());
        verify(root, times(1)).existsWithResponse(nullable(Duration.class), any(Context.class));

        connectRefused.set(false);
        Exchange second = sendFile("a.txt", "hello");
        assertNull(second.getException());
        verify(root, times(2)).existsWithResponse(nullable(Duration.class), any(Context.class));
        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), written.toByteArray());

        Exchange third = sendFile("b.txt", "world");
        assertNull(third.getException());
        verify(root, times(2)).existsWithResponse(nullable(Duration.class), any(Context.class));
    }

    @Test
    void failedConnectLeavesOperationsDisconnectedSoReconnectRetries() {
        FilesOperations operations = createOperations();
        connectRefused.set(true);

        assertThrows(GenericFileOperationFailedException.class, () -> operations.reconnectIfNecessary(null));
        assertFalse(operations.isConnected());
        assertTrue(((ArrayDeque<?>) operations.backup()).isEmpty());

        connectRefused.set(false);
        operations.reconnectIfNecessary(null);
        assertTrue(operations.isConnected());
        assertEquals(1, ((ArrayDeque<?>) operations.backup()).size());
        verify(root, times(2)).existsWithResponse(nullable(Duration.class), any(Context.class));
    }

    @Test
    void missingShareLeavesOperationsDisconnectedAndFailsWriteCleanly() throws Exception {
        shareExists.set(false);

        startWriterRoute();
        verify(root, never()).existsWithResponse(nullable(Duration.class), any(Context.class));

        Exchange first = sendFile("a.txt", "hello");
        assertInstanceOf(GenericFileOperationFailedException.class, first.getException());

        FilesEndpoint endpoint = context.getEndpoint("azure-files://account/share/outbox", FilesEndpoint.class);
        FilesOperations operations = endpoint.createRemoteFileOperations();
        assertThrows(GenericFileOperationFailedException.class, () -> operations.connect(endpoint.getConfiguration(), null));
        assertFalse(operations.isConnected());
        assertTrue(((ArrayDeque<?>) operations.backup()).isEmpty());

        shareExists.set(true);
        Exchange second = sendFile("a.txt", "hello");
        assertNull(second.getException());
        assertArrayEquals("hello".getBytes(StandardCharsets.UTF_8), written.toByteArray());
    }

    @Test
    void failedReconnectAfterPreviousConnectResetsConnectedState() {
        FilesEndpoint endpoint = context.getEndpoint("azure-files://account/share/outbox", FilesEndpoint.class);
        FilesOperations operations = endpoint.createRemoteFileOperations();

        assertTrue(operations.connect(endpoint.getConfiguration(), null));
        assertTrue(operations.isConnected());

        connectRefused.set(true);
        assertThrows(GenericFileOperationFailedException.class, () -> operations.connect(endpoint.getConfiguration(), null));
        assertFalse(operations.isConnected());
        assertTrue(((ArrayDeque<?>) operations.backup()).isEmpty());
    }

    @Test
    void sendNoopAndForceDisconnectWhenDisconnected() {
        FilesOperations operations = createOperations();

        assertFalse(operations.sendNoop());
        assertDoesNotThrow(operations::forceDisconnect);
    }

    private void startWriterRoute() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:write").routeId("writer").to("azure-files://account/share/outbox");
            }
        });
        assertEquals(ServiceStatus.Started, context.getRouteController().getRouteStatus("writer"));
    }

    private Exchange sendFile(String fileName, String body) {
        return template.send("direct:write", exchange -> {
            exchange.getIn().setHeader(Exchange.FILE_NAME, fileName);
            exchange.getIn().setBody(body);
        });
    }

    private FilesOperations createOperations() {
        FilesEndpoint endpoint = context.getEndpoint("azure-files://account/share/outbox", FilesEndpoint.class);
        return endpoint.createRemoteFileOperations();
    }

    private static ShareStorageException forbidden(String errorCode) {
        HttpResponse response = mock(HttpResponse.class);
        when(response.getStatusCode()).thenReturn(403);
        return new ShareStorageException("Status code 403, " + errorCode, response, null);
    }

    /**
     * Its endpoints use the mocked share instead of connecting to Azure.
     */
    private final class MockedShareComponent extends FilesComponent {

        @Override
        protected FilesEndpoint buildFileEndpoint(String uri, String remaining, Map<String, Object> parameters)
                throws Exception {
            return new FilesEndpoint(uri, this, new FilesConfiguration(FilesURIStrings.getBaseURI(uri))) {
                @Override
                public FilesOperations createRemoteFileOperations() {
                    return new FilesOperations(this) {
                        @Override
                        public ShareServiceClient getClient() {
                            return service;
                        }
                    };
                }
            };
        }
    }
}
