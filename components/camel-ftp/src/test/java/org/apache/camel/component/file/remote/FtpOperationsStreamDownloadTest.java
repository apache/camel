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
package org.apache.camel.component.file.remote;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.component.file.FileComponent;
import org.apache.camel.component.file.GenericFile;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.commons.net.ftp.FTPClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FtpOperationsStreamDownloadTest {

    @Mock
    private FTPClient ftpClient;

    @Mock
    private FtpEndpoint endpoint;

    @Mock
    private FtpConfiguration configuration;

    @Mock
    private Exchange exchange;

    @Mock
    private Message message;

    @Mock
    private FtpClientActivityListener activityListener;

    private FtpOperations ftpOperations;

    @BeforeEach
    void setUp() {
        when(endpoint.getConfiguration()).thenReturn(configuration);
        when(configuration.remoteServerInformation()).thenReturn("localhost");

        ftpOperations = new FtpOperations(ftpClient, null);
        ftpOperations.setEndpoint(endpoint);
        ftpOperations.setClientActivityListener(activityListener);

        when(exchange.getIn()).thenReturn(message);
    }

    private void setUpStreamDownload() {
        when(configuration.isStreamDownload()).thenReturn(true);
        when(exchange.getProperty(FileComponent.FILE_EXCHANGE_FILE)).thenReturn(new GenericFile<>());
    }

    @Test
    void testRetrieveFileStreamReturnsNullOnServerError() throws IOException {
        setUpStreamDownload();
        when(ftpClient.retrieveFileStream(anyString())).thenReturn(null);
        when(ftpClient.getReplyCode()).thenReturn(550);
        when(ftpClient.getReplyString()).thenReturn("550 File not found");

        boolean result = ftpOperations.retrieveFile("test.txt", exchange, -1);

        assertFalse(result, "retrieveFile should return false when server refuses RETR");
        verify(message, never()).setHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, null);
    }

    @Test
    void testRetrieveFileStreamSuccessReturnsTrue() throws IOException {
        setUpStreamDownload();
        InputStream stream = new ByteArrayInputStream("content".getBytes());
        when(ftpClient.retrieveFileStream(anyString())).thenReturn(stream);
        when(ftpClient.getReplyCode()).thenReturn(150);
        when(ftpClient.getReplyString()).thenReturn("150 Opening data connection");

        boolean result = ftpOperations.retrieveFile("test.txt", exchange, -1);

        assertTrue(result, "retrieveFile should return true when stream is available");
    }

    @Test
    void testReleaseResourcesThrowsOnFailedCompletionOfAnotherStream() throws IOException {
        // the route has replaced the header, so it is not known how much was read
        InputStream stream = new ByteArrayInputStream("content".getBytes());
        when(message.getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, InputStream.class)).thenReturn(stream);
        failCompletion();

        assertThrows(GenericFileOperationFailedException.class,
                () -> ftpOperations.releaseRetrievedFileResources(exchange));
    }

    @Test
    void testReleaseResourcesSucceedsOnCompletedTransfer() throws IOException {
        InputStream stream = new ByteArrayInputStream("content".getBytes());
        when(message.getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, InputStream.class)).thenReturn(stream);
        when(ftpClient.isConnected()).thenReturn(true);
        when(ftpClient.completePendingCommand()).thenReturn(true);

        ftpOperations.releaseRetrievedFileResources(exchange);
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void testReleaseResourcesThrowsOnFailedCompletionAfterTheEndOfTheStream(boolean bulk) throws IOException {
        // the server cut the download short: the route has read all there was, so it must not look like a whole file
        InputStream body = retrieveStream(new ByteArrayInputStream("content".getBytes()));
        if (bulk) {
            body.readAllBytes();
        } else {
            while (body.read() != -1) {
                // read to the end
            }
        }
        failCompletion();

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> ftpOperations.releaseRetrievedFileResources(exchange));
        assertEquals(426, e.getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = { "read", "bulk", "skip" })
    void testReleaseResourcesThrowsOnFailedCompletionAfterAFailedRead(String how) throws IOException {
        // the route can ignore the failure, but the file was not read
        InputStream body = retrieveStream(new InputStream() {
            @Override
            public int read() throws IOException {
                throw new IOException("Connection reset");
            }

            @Override
            public long skip(long n) throws IOException {
                throw new IOException("Connection reset");
            }
        });
        assertThrows(IOException.class, () -> {
            switch (how) {
                case "read" -> body.read();
                case "bulk" -> body.readAllBytes();
                default -> body.skip(1);
            }
        });
        failCompletion();

        assertThrows(GenericFileOperationFailedException.class,
                () -> ftpOperations.releaseRetrievedFileResources(exchange));
    }

    @Test
    void testReleaseResourcesIgnoresFailedCompletionWhenClosedEarly() throws IOException {
        InputStream stream = spy(new ByteArrayInputStream("content".getBytes()));
        InputStream body = retrieveStream(stream);
        assertEquals('c', body.read());
        when(ftpClient.isConnected()).thenReturn(true);
        when(ftpClient.completePendingCommand()).thenReturn(false);

        assertDoesNotThrow(() -> ftpOperations.releaseRetrievedFileResources(exchange));

        verify(stream).close();
        // the reply must be read, otherwise it is taken for the reply to the next command
        verify(ftpClient).completePendingCommand();
    }

    @Test
    void testReleaseResourcesIgnoresFailedCompletionWhenReadAfterClose() throws IOException {
        // the read fails as the route has closed the stream, not as the server cut the download short
        InputStream body = retrieveStream(new BufferedInputStream(new ByteArrayInputStream("content".getBytes())));
        assertEquals('c', body.read());
        body.close();
        assertThrows(IOException.class, () -> body.read());
        when(ftpClient.isConnected()).thenReturn(true);
        when(ftpClient.completePendingCommand()).thenReturn(false);

        assertDoesNotThrow(() -> ftpOperations.releaseRetrievedFileResources(exchange));
    }

    @Test
    void testReleaseResourcesAgainReadsNoReply() throws IOException {
        // the file is released before its done file is deleted, and again when it is moved or deleted: a second wait for
        // a reply would block until soTimeout, or take the reply to another command
        InputStream body = retrieveStream(new ByteArrayInputStream("content".getBytes()));
        body.readAllBytes();
        when(ftpClient.isConnected()).thenReturn(true);
        when(ftpClient.completePendingCommand()).thenReturn(true);

        ftpOperations.releaseRetrievedFileResources(exchange);
        ftpOperations.releaseRetrievedFileResources(exchange);

        verify(ftpClient).completePendingCommand();
    }

    @Test
    void testReleaseResourcesAgainAfterAFailureReadsNoReply() throws IOException {
        InputStream body = retrieveStream(new ByteArrayInputStream("content".getBytes()));
        body.readAllBytes();
        failCompletion();

        assertThrows(GenericFileOperationFailedException.class,
                () -> ftpOperations.releaseRetrievedFileResources(exchange));
        assertDoesNotThrow(() -> ftpOperations.releaseRetrievedFileResources(exchange));

        verify(ftpClient).completePendingCommand();
    }

    /**
     * Retrieves the file, and returns the body, which is also the stream of the header.
     */
    private InputStream retrieveStream(InputStream stream) throws IOException {
        GenericFile<Object> file = new GenericFile<>();
        when(configuration.isStreamDownload()).thenReturn(true);
        when(exchange.getProperty(FileComponent.FILE_EXCHANGE_FILE)).thenReturn(file);
        when(ftpClient.retrieveFileStream(anyString())).thenReturn(stream);
        assertTrue(ftpOperations.retrieveFile("test.txt", exchange, -1));

        InputStream body = (InputStream) file.getBody();
        verify(message).setHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, body);
        when(message.getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, InputStream.class)).thenReturn(body);
        return body;
    }

    private void failCompletion() throws IOException {
        when(ftpClient.isConnected()).thenReturn(true);
        when(ftpClient.completePendingCommand()).thenReturn(false);
        when(ftpClient.getReplyCode()).thenReturn(426);
        when(ftpClient.getReplyString()).thenReturn("426 Transfer aborted");
    }

    @Test
    void testReleaseResourcesSkipsWhenNoStream() {
        when(message.getHeader(FtpConstants.REMOTE_FILE_INPUT_STREAM, InputStream.class)).thenReturn(null);

        ftpOperations.releaseRetrievedFileResources(exchange);
    }
}
