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

import javax.crypto.spec.SecretKeySpec;

import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.SmbConfig;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.session.SessionContext;
import com.hierynomus.smbj.share.DiskShare;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * When SMB 3 encryption is requested, with the encryptData option or with an SmbConfig bean built with withEncryptData,
 * the connect checks that the negotiated session is actually encrypted and fails when it is not, rather than continuing
 * over an unencrypted session. A non-null session encryption key is the signal that encryption is in effect.
 */
class SmbEncryptionNegotiationTest {

    private final SMBClient client = mock(SMBClient.class);
    private final Connection connection = mock(Connection.class);
    private final Session session = mock(Session.class);
    private final SessionContext sessionContext = mock(SessionContext.class);
    private final DiskShare share = mock(DiskShare.class);

    @BeforeEach
    void stubConnect() throws Exception {
        when(client.connect(anyString(), anyInt())).thenReturn(connection);
        when(connection.isConnected()).thenReturn(true);
        when(connection.authenticate(any(AuthenticationContext.class))).thenReturn(session);
        when(session.getSessionContext()).thenReturn(sessionContext);
        when(session.connectShare("share")).thenReturn(share);
        when(share.isConnected()).thenReturn(true);
    }

    @Test
    void connectFailsWhenEncryptionRequestedButNotNegotiated() {
        // getEncryptionKey() is null (the mock default): the session is not encrypted
        SmbConfiguration configuration = configuration(true, null);
        SmbOperations operations = new SmbOperations(configuration, client);

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.connect(configuration, null));
        assertTrue(e.getMessage().contains("not encrypted"), e.getMessage());
        assertFalse(operations.isConnected());
    }

    @Test
    void connectFailsWhenEncryptionRequestedViaSmbConfigBean() {
        SmbConfig smbConfig = SmbConfig.builder().withEncryptData(true).build();
        SmbConfiguration configuration = configuration(false, smbConfig);
        SmbOperations operations = new SmbOperations(configuration, client);

        GenericFileOperationFailedException e = assertThrows(GenericFileOperationFailedException.class,
                () -> operations.connect(configuration, null));
        assertTrue(e.getMessage().contains("not encrypted"), e.getMessage());
        assertFalse(operations.isConnected());
    }

    @Test
    void connectSucceedsWhenEncryptionNegotiated() {
        when(sessionContext.getEncryptionKey()).thenReturn(new SecretKeySpec(new byte[16], "AES"));
        SmbConfiguration configuration = configuration(true, null);
        SmbOperations operations = new SmbOperations(configuration, client);

        operations.connect(configuration, null);

        assertTrue(operations.isConnected());
    }

    @Test
    void connectSucceedsWhenEncryptionNotRequested() {
        // no encryption key, but encryptData is not set and no SmbConfig requests it: the check does not apply
        SmbConfiguration configuration = configuration(false, null);
        SmbOperations operations = new SmbOperations(configuration, client);

        operations.connect(configuration, null);

        assertTrue(operations.isConnected());
    }

    private static SmbConfiguration configuration(boolean encryptData, SmbConfig smbConfig) {
        SmbConfiguration configuration = new SmbConfiguration();
        configuration.setHostname("localhost");
        configuration.setPort(445);
        configuration.setShareName("share");
        configuration.setUsername("Guest");
        configuration.setEncryptData(encryptData);
        configuration.setSmbConfig(smbConfig);
        return configuration;
    }
}
