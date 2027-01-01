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
package org.apache.camel.component.smb;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.EnumSet;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mserref.NtStatus;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.mssmb2.SMB2MessageCommandCode;
import com.hierynomus.mssmb2.SMBApiException;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.common.SmbPath;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;
import org.apache.camel.Exchange;
import org.apache.camel.component.file.FileComponent;
import org.apache.camel.component.file.strategy.GenericFileExpressionRenamer;
import org.apache.camel.component.file.strategy.GenericFileRenameExclusiveReadLockStrategy;
import org.apache.camel.component.file.strategy.GenericFileRenameProcessStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Verifies that {@link SmbFile#copyFrom} copies only an already-retrieved body and does not lazily download the file
 * (or open a stream and mutate exchange headers) during readLock=rename or preMove (CAMEL-28848).
 */
class SmbFileCopyFromTest extends CamelTestSupport {

    private static final String FILE = "inbox/a.txt";
    private static final String PRE_MOVED_FILE = "inbox/work/a.txt";

    private final SMBClient client = mock(SMBClient.class);
    private final Connection connection = mock(Connection.class);
    private final Session session = mock(Session.class);
    private final DiskShare share = mock(DiskShare.class);
    private SmbEndpoint endpoint;
    private SmbOperations operations;

    @BeforeEach
    void connect() throws Exception {
        when(client.connect(anyString(), anyInt())).thenReturn(connection);
        when(connection.isConnected()).thenReturn(true);
        when(connection.authenticate(any(AuthenticationContext.class))).thenReturn(session);
        when(session.connectShare("share")).thenReturn(share);
        when(share.isConnected()).thenReturn(true);
        when(share.getSmbPath()).thenReturn(new SmbPath("localhost", "share"));

        endpoint = context.getEndpoint("smb:localhost/share/inbox?username=scott&password=tiger", SmbEndpoint.class);
        operations = new SmbOperations(endpoint.getConfiguration(), client);
        operations.setEndpoint(endpoint);
        operations.connect(endpoint.getConfiguration(), null);
        assertTrue(operations.isConnected());
    }

    private SmbFile createSmbFile(boolean download, boolean streamDownload) {
        SmbFile file = new SmbFile(operations, download, streamDownload);
        file.setEndpointPath("inbox");
        file.setAbsoluteFilePath(FILE);
        file.setRelativeFilePath("a.txt");
        file.setFileName("a.txt");
        file.setFileNameOnly("a.txt");
        file.setHostname("localhost");
        return file;
    }

    private static SMBApiException sharingViolation() {
        return new SMBApiException(
                NtStatus.STATUS_SHARING_VIOLATION.getValue(), SMB2MessageCommandCode.SMB2_CREATE,
                "Create failed for \\\\localhost\\share\\inbox\\a.txt", null);
    }

    @Test
    void copyFromDoesNotLazilyDownloadBody() {
        SmbFile source = createSmbFile(true, false);
        SmbFile target = (SmbFile) operations.newGenericFile();

        source.copyFrom(source, target);

        verify(share, never()).openFile(anyString(), any(), any(), any(), any(), any());
        assertEquals(FILE, target.getAbsoluteFilePath());
        assertEquals("a.txt", target.getRelativeFilePath());
        assertEquals("a.txt", target.getFileName());
        assertEquals("a.txt", target.getFileNameOnly());
        assertEquals("localhost", target.getHostname());
    }

    @Test
    void copyFromDoesNotOpenStreamOrSetHeadersWhenStreamDownloadEnabled() {
        endpoint.getConfiguration().setStreamDownload(true);
        Exchange exchange = new DefaultExchange(context);
        SmbFile source = createSmbFile(true, true);
        source.bindToExchange(exchange);
        SmbFile target = (SmbFile) operations.newGenericFile();

        source.copyFrom(source, target);

        verify(share, never()).openFile(anyString(), any(), any(), any(), any(), any());
        assertNull(exchange.getIn().getHeader(SmbConstants.SMB_FILE_INPUT_STREAM));
        assertNull(exchange.getIn().getHeader(SmbConstants.SMB_UNC_PATH));
    }

    @Test
    void copyFromPreservesAlreadyRetrievedBody() {
        byte[] content = "hello".getBytes(StandardCharsets.UTF_8);
        SmbFile source = createSmbFile(true, false);
        source.setBody(content);
        SmbFile target = (SmbFile) operations.newGenericFile();

        source.copyFrom(source, target);

        verify(share, never()).openFile(anyString(), any(), any(), any(), any(), any());
        assertArrayEquals(content, (byte[]) target.getBody());
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void renameReadLockWithDownloadRetriesAfterSharingViolationWithoutDownloading(boolean streamDownload) throws Exception {
        endpoint.getConfiguration().setStreamDownload(streamDownload);
        File src = mock(File.class);
        when(share.openFile(anyString(), any(), any(), any(), any(), any()))
                .thenThrow(sharingViolation())
                .thenReturn(src);

        GenericFileRenameExclusiveReadLockStrategy<FileIdBothDirectoryInformation> readLock
                = new GenericFileRenameExclusiveReadLockStrategy<>();
        readLock.setTimeout(20000);
        readLock.setCheckInterval(10);

        Exchange exchange = new DefaultExchange(context);
        SmbFile file = createSmbFile(true, streamDownload);
        file.bindToExchange(exchange);

        assertTrue(readLock.acquireExclusiveReadLock(operations, file, exchange));
        verify(share, times(3)).openFile(anyString(), any(), any(), any(), any(), any());
        verify(src, times(2)).rename(anyString());
        verify(src, never()).getInputStream();
        assertNull(exchange.getIn().getHeader(SmbConstants.SMB_FILE_INPUT_STREAM));
        assertNull(exchange.getIn().getHeader(SmbConstants.SMB_UNC_PATH));
    }

    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void preMoveDoesNotDownloadBeforeRenameAndRetrievesFromPreMovedPath(boolean streamDownload) throws Exception {
        endpoint.getConfiguration().setStreamDownload(streamDownload);
        File renameHandle = mock(File.class);
        File readHandle = mock(File.class);
        byte[] payload = "payload".getBytes(StandardCharsets.UTF_8);

        when(share.folderExists(anyString())).thenReturn(true);
        when(share.openFile(eq(FILE), eq(EnumSet.of(AccessMask.GENERIC_READ, AccessMask.DELETE)), any(), any(), any(), any()))
                .thenReturn(renameHandle);
        when(share.openFile(eq(PRE_MOVED_FILE), eq(EnumSet.of(AccessMask.GENERIC_READ)), any(), any(), any(), any()))
                .thenReturn(readHandle);
        when(readHandle.getInputStream()).thenReturn(new ByteArrayInputStream(payload));
        when(readHandle.getUncPath()).thenReturn("\\\\localhost\\share\\inbox\\work\\a.txt");

        GenericFileExpressionRenamer<FileIdBothDirectoryInformation> renamer = new GenericFileExpressionRenamer<>();
        renamer.setExpression(context.resolveLanguage("simple").createExpression("work/${file:onlyname}"));
        GenericFileRenameProcessStrategy<FileIdBothDirectoryInformation> strategy = new GenericFileRenameProcessStrategy<>();
        strategy.setBeginRenamer(renamer);

        Exchange exchange = new DefaultExchange(context);
        SmbFile file = createSmbFile(true, streamDownload);
        file.bindToExchange(exchange);

        assertTrue(strategy.begin(operations, endpoint, exchange, file));
        verify(share, never()).openFile(eq(FILE), eq(EnumSet.of(AccessMask.GENERIC_READ)), any(), any(), any(), any());
        verify(renameHandle, never()).getInputStream();
        verify(renameHandle).rename("inbox\\work\\a.txt");
        assertNull(exchange.getIn().getHeader(SmbConstants.SMB_FILE_INPUT_STREAM));
        assertNull(exchange.getIn().getHeader(SmbConstants.SMB_UNC_PATH));

        SmbFile target = exchange.getProperty(FileComponent.FILE_EXCHANGE_FILE, SmbFile.class);
        assertNotNull(target);
        assertEquals(PRE_MOVED_FILE, target.getAbsoluteFilePath());

        assertTrue(operations.retrieveFile(target.getAbsoluteFilePath(), exchange, target.getFileLength()));
        verify(share, times(1)).openFile(eq(PRE_MOVED_FILE), eq(EnumSet.of(AccessMask.GENERIC_READ)), any(), any(), any(),
                any());
        if (streamDownload) {
            try (InputStream is = exchange.getIn().getBody(InputStream.class)) {
                assertNotNull(is);
                assertArrayEquals(payload, is.readAllBytes());
            }
        } else {
            assertArrayEquals(payload, (byte[]) target.getBody());
        }
    }

    @Test
    void lazyFetchStillWorksOutsideCopyFrom() {
        byte[] content = "lazy".getBytes(StandardCharsets.UTF_8);
        File readHandle = mock(File.class);
        when(share.openFile(eq(FILE), eq(EnumSet.of(AccessMask.GENERIC_READ)), any(), any(), any(), any()))
                .thenReturn(readHandle);
        when(readHandle.getInputStream()).thenReturn(new ByteArrayInputStream(content));

        SmbFile file = createSmbFile(true, false);

        assertArrayEquals(content, (byte[]) file.getBody());
        verify(share, times(1)).openFile(eq(FILE), eq(EnumSet.of(AccessMask.GENERIC_READ)), any(), any(), any(), any());
    }
}
