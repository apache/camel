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
package org.apache.camel.component.file.remote.mina;

import java.util.ArrayList;
import java.util.List;

import org.apache.sshd.client.ClientBuilder;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.common.NamedFactory;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.kex.BuiltinDHFactories;
import org.apache.sshd.common.kex.KeyExchangeFactory;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The reordering must move only mlkem768x25519 and keep the rest of the proposal of Apache MINA SSHD as it is.
 */
public class MinaSftpOperationsKexPreferenceTest {

    private static final String MLKEM = BuiltinDHFactories.mlkem768x25519.getName();
    private static final String SNTRUP = BuiltinDHFactories.sntrup761x25519.getName();
    private static final String SNTRUP_OPENSSH = BuiltinDHFactories.sntrup761x25519_openssh.getName();

    @Test
    public void movesOnlyMlKemAheadOfSntrup() {
        List<KeyExchangeFactory> defaults = SshClient.setUpDefaultClient().getKeyExchangeFactories();
        List<String> expected = new ArrayList<>(NamedResource.getNameList(defaults));
        expected.remove(MLKEM);
        expected.add(expected.indexOf(SNTRUP), MLKEM);

        assertEquals(expected, NamedResource.getNameList(MinaSftpOperations.preferMlKem(defaults)));
        assertEquals(List.of(MLKEM, SNTRUP, SNTRUP_OPENSSH), expected.subList(0, 3));
    }

    @Test
    public void leavesOtherListsAlone() {
        List<KeyExchangeFactory> mlKemFirst = kex(BuiltinDHFactories.mlkem768x25519, BuiltinDHFactories.sntrup761x25519);
        assertSame(mlKemFirst, MinaSftpOperations.preferMlKem(mlKemFirst));

        List<KeyExchangeFactory> noMlKem = kex(BuiltinDHFactories.sntrup761x25519, BuiltinDHFactories.curve25519);
        assertSame(noMlKem, MinaSftpOperations.preferMlKem(noMlKem));

        List<KeyExchangeFactory> noSntrup = kex(BuiltinDHFactories.curve25519, BuiltinDHFactories.mlkem768x25519);
        assertSame(noSntrup, MinaSftpOperations.preferMlKem(noSntrup));
    }

    @Test
    public void movesAheadOfTheOpenSshAlias() {
        List<KeyExchangeFactory> aliasOnly = kex(BuiltinDHFactories.curve25519, BuiltinDHFactories.sntrup761x25519_openssh,
                BuiltinDHFactories.mlkem768x25519);
        assertEquals(List.of(BuiltinDHFactories.curve25519.getName(), MLKEM, SNTRUP_OPENSSH),
                NamedResource.getNameList(MinaSftpOperations.preferMlKem(aliasOnly)));
    }

    private static List<KeyExchangeFactory> kex(BuiltinDHFactories... factories) {
        return NamedFactory.setUpTransformedFactories(false, List.of(factories), ClientBuilder.DH2KEX);
    }
}
