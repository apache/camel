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

import java.io.IOException;

import com.hierynomus.mserref.NtStatus;
import com.hierynomus.msfscc.fileinformation.FileAllInformation;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.msfscc.fileinformation.FileStandardInformation;
import com.hierynomus.mssmb2.SMB2MessageCommandCode;
import com.hierynomus.mssmb2.SMBApiException;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.component.file.strategy.GenericFileRenameExclusiveReadLockStrategy;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A rename the server refuses (a sharing violation while the file is still written) fails with an IOException cause, so
 * readLock=rename tries again until readLockTimeout; and a write asks the server for the end of the file once, not for
 * each buffer.
 */
class SmbOperationsRenameAndWriteTest extends CamelTestSupport {

    private static final String FILE = "inbox/a.txt";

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

        endpoint = context.getEndpoint("smb:localhost/share/inbox?username=scott&password=tiger&bufferSize=4",
                SmbEndpoint.class);
        operations = new SmbOperations(endpoint.getConfiguration(), client);
        operations.setEndpoint(endpoint);
        operations.connect(endpoint.getConfiguration(), null);
        assertTrue(operations.isConnected());
    }

    private static SMBApiException sharingViolation() {
        return new SMBApiException(
                NtStatus.STATUS_SHARING_VIOLATION.getValue(), SMB2MessageCommandCode.SMB2_CREATE,
                "Create failed for \\\\localhost\\share\\inbox\\a.txt", null);
    }

    @Test
    void openRefusedBySharingViolation() throws Exception {
        SMBApiException violation = sharingViolation();
        when(share.openFile(eq(FILE), any(), any(), any(), any(), any())).thenThrow(violation);

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.renameFile(FILE, FILE + ".camelExclusiveReadLock"));
        IOException cause = assertInstanceOf(IOException.class, e.getCause());
        assertSame(violation, cause.getCause());
        // the connection is kept
        verify(connection, never()).close();
        assertTrue(operations.isConnected());
    }

    @Test
    void atomicRenameRefusedBySharingViolation() {
        File src = mock(File.class);
        when(share.openFile(eq(FILE), any(), any(), any(), any(), any())).thenReturn(src);
        SMBApiException violation = sharingViolation();
        doThrow(violation).when(src).rename(anyString());

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.renameFile(FILE, FILE + ".camelExclusiveReadLock"));
        IOException cause = assertInstanceOf(IOException.class, e.getCause());
        assertSame(violation, cause.getCause());
    }

    @Test
    void copyRenameRefusedBySharingViolation() {
        endpoint.getConfiguration().setRenameUsingCopy(true);
        File src = mock(File.class);
        when(share.openFile(eq(FILE), any(), any(), any(), any(), any())).thenReturn(src);
        SMBApiException violation = sharingViolation();
        when(share.openFile(eq(FILE + ".camelExclusiveReadLock"), any(), any(), any(), any(), any())).thenThrow(violation);

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.renameFile(FILE, FILE + ".camelExclusiveReadLock"));
        IOException cause = assertInstanceOf(IOException.class, e.getCause());
        assertSame(violation, cause.getCause());
    }

    @Test
    void renameReadLockTriesAgainAfterSharingViolation() throws Exception {
        File src = mock(File.class);
        // the file is still written by another client on the first attempt, and is released on the second
        when(share.openFile(anyString(), any(), any(), any(), any(), any()))
                .thenThrow(sharingViolation())
                .thenReturn(src);

        GenericFileRenameExclusiveReadLockStrategy<FileIdBothDirectoryInformation> readLock
                = new GenericFileRenameExclusiveReadLockStrategy<>();
        readLock.setTimeout(20000);
        readLock.setCheckInterval(10);

        // without download, as GenericFile.copyFrom would fetch the content of the file
        SmbFile file = new SmbFile(operations, false, false);
        file.setEndpointPath("inbox");
        file.setAbsoluteFilePath(FILE);
        file.setRelativeFilePath("a.txt");
        file.setFileName("a.txt");
        file.setFileNameOnly("a.txt");

        assertTrue(readLock.acquireExclusiveReadLock(operations, file, null));
        // the failed attempt, the rename that got the lock, and the rename back
        verify(share, times(3)).openFile(anyString(), any(), any(), any(), any(), any());
        verify(src, times(2)).rename(anyString());
    }

    @Test
    void writeReadsTheEndOfFileOnce() {
        File shareFile = mock(File.class);
        when(share.openFile(eq(FILE), any(), any(), any(), any(), any())).thenReturn(shareFile);
        FileAllInformation info = mock(FileAllInformation.class);
        FileStandardInformation standard = mock(FileStandardInformation.class);
        when(info.getStandardInformation()).thenReturn(standard);
        // the end of an existing file that is appended to
        when(standard.getEndOfFile()).thenReturn(10L);
        when(share.getFileInformation(FILE)).thenReturn(info);

        // 10 bytes written with a buffer of 4 bytes
        operations.storeFileDirectly(FILE, "0123456789");

        verify(share, times(1)).getFileInformation(FILE);
        InOrder order = inOrder(shareFile);
        order.verify(shareFile).write(any(byte[].class), eq(10L), eq(0), eq(4));
        order.verify(shareFile).write(any(byte[].class), eq(14L), eq(0), eq(4));
        order.verify(shareFile).write(any(byte[].class), eq(18L), eq(0), eq(2));
        order.verify(shareFile, never()).write(any(byte[].class), anyLong(), anyInt(), anyInt());
    }
}
