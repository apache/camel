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
package org.apache.camel.component.ssh;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.spi.Registry;
import org.apache.sshd.client.ClientBuilder;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.common.NamedFactory;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.kex.BuiltinDHFactories;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.common.kex.KeyExchangeFactory;
import org.apache.sshd.common.session.Session;
import org.apache.sshd.common.session.SessionListener;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Apache MINA SSHD proposes sntrup761x25519 before mlkem768x25519, and sntrup761 costs tens of milliseconds of CPU per
 * key exchange. camel-ssh opens a session per exchange, so when {@code kex} is not set it must propose ML-KEM first.
 */
public class SshKexPreferenceTest extends SshComponentTestSupport {

    private static final String MLKEM = BuiltinDHFactories.mlkem768x25519.getName();
    private static final String SNTRUP = BuiltinDHFactories.sntrup761x25519.getName();
    private static final String SNTRUP_OPENSSH = BuiltinDHFactories.sntrup761x25519_openssh.getName();

    private final List<String> negotiatedKex = new CopyOnWriteArrayList<>();

    @Override
    protected void setupResources() throws Exception {
        super.setupResources();
        sshd.addSessionListener(new SessionListener() {
            @Override
            public void sessionEvent(Session session, Event event) {
                if (event == Event.KexCompleted) {
                    negotiatedKex.add(session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS));
                }
            }
        });
    }

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bind("defaultBuilder", new ClientBuilder());
        registry.bind("sntrupFirstBuilder", new ClientBuilder().keyExchangeFactories(
                kex(BuiltinDHFactories.sntrup761x25519, BuiltinDHFactories.curve25519, BuiltinDHFactories.mlkem768x25519)));
    }

    private String negotiate(String options) {
        negotiatedKex.clear();
        template.requestBody("ssh://smx:smx@localhost:" + port + "?timeout=5000" + options, "test");
        assertEquals(1, negotiatedKex.size(), "One key exchange per exchange: " + negotiatedKex);
        return negotiatedKex.get(0);
    }

    @Test
    public void defaultClientNegotiatesMlKem() {
        assertEquals(MLKEM, negotiate(""));
    }

    @Test
    public void clientBuilderWithoutKexNegotiatesMlKem() {
        assertEquals(MLKEM, negotiate("&clientBuilder=#defaultBuilder"));
    }

    /**
     * The clientBuilder option promises that only the endpoint options that are set are applied over the builder, so a
     * key exchange list set on the builder is an explicit choice, like {@code kex}, and keeps its order. The server
     * supports ML-KEM, so the client would negotiate it had Camel reordered the list.
     */
    @Test
    public void clientBuilderWithItsOwnOrderKeepsItsOrder() {
        assertEquals(SNTRUP, negotiate("&clientBuilder=#sntrupFirstBuilder"));
    }

    /**
     * The server supports sntrup761, so the tests above can only pass because the client proposes ML-KEM first. An
     * explicit {@code kex} keeps the order the user gave.
     */
    @Test
    public void explicitKexKeepsItsOrder() {
        assertEquals(SNTRUP, negotiate("&kex=" + SNTRUP + "," + MLKEM));
    }

    @Test
    public void preferMlKemMovesOnlyMlKemAheadOfSntrup() {
        List<KeyExchangeFactory> defaults = SshClient.setUpDefaultClient().getKeyExchangeFactories();
        List<String> expected = new ArrayList<>(NamedResource.getNameList(defaults));
        expected.remove(MLKEM);
        expected.add(expected.indexOf(SNTRUP), MLKEM);

        assertEquals(expected, NamedResource.getNameList(SshUtils.preferMlKem(defaults)));
        assertEquals(List.of(MLKEM, SNTRUP, SNTRUP_OPENSSH), expected.subList(0, 3));
    }

    @Test
    public void preferMlKemLeavesOtherListsAlone() {
        List<KeyExchangeFactory> mlKemFirst = kex(BuiltinDHFactories.mlkem768x25519, BuiltinDHFactories.sntrup761x25519);
        assertSame(mlKemFirst, SshUtils.preferMlKem(mlKemFirst));

        List<KeyExchangeFactory> noMlKem = kex(BuiltinDHFactories.sntrup761x25519, BuiltinDHFactories.curve25519);
        assertSame(noMlKem, SshUtils.preferMlKem(noMlKem));

        List<KeyExchangeFactory> noSntrup = kex(BuiltinDHFactories.curve25519, BuiltinDHFactories.mlkem768x25519);
        assertSame(noSntrup, SshUtils.preferMlKem(noSntrup));
    }

    @Test
    public void preferMlKemMovesAheadOfTheOpenSshAlias() {
        List<KeyExchangeFactory> aliasOnly = kex(BuiltinDHFactories.curve25519, BuiltinDHFactories.sntrup761x25519_openssh,
                BuiltinDHFactories.mlkem768x25519);
        assertEquals(List.of(BuiltinDHFactories.curve25519.getName(), MLKEM, SNTRUP_OPENSSH),
                NamedResource.getNameList(SshUtils.preferMlKem(aliasOnly)));
    }

    private static List<KeyExchangeFactory> kex(BuiltinDHFactories... factories) {
        return NamedFactory.setUpTransformedFactories(false, List.of(factories), ClientBuilder.DH2KEX);
    }
}
