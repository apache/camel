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
package org.apache.camel.component.file.remote.mina.sftp;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.Exchange;
import org.apache.camel.test.infra.ftp.services.embedded.SftpEmbeddedService;
import org.apache.sshd.common.kex.BuiltinDHFactories;
import org.apache.sshd.common.kex.KexProposalOption;
import org.apache.sshd.common.session.Session;
import org.apache.sshd.common.session.SessionListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Apache MINA SSHD proposes sntrup761x25519 before mlkem768x25519, and sntrup761 costs tens of milliseconds of CPU per
 * key exchange. When {@code keyExchangeProtocols} is not set, mina-sftp must propose ML-KEM first.
 */
@EnabledIf(value = "org.apache.camel.test.infra.ftp.services.embedded.SftpUtil#hasRequiredAlgorithms('src/test/resources/sftp/hostkey.pem')")
public class SftpKeyExchangePreferenceIT extends BaseServerTestSupport {

    private static final String MLKEM = BuiltinDHFactories.mlkem768x25519.getName();
    private static final String SNTRUP = BuiltinDHFactories.sntrup761x25519.getName();

    @RegisterExtension
    KexRecordingSftpEmbeddedService service = new KexRecordingSftpEmbeddedService();

    private List<String> upload(String options) {
        service.negotiatedKex.clear();
        String uri = "mina-sftp://localhost:{{ftp.server.port}}/{{ftp.root.dir}}?username=admin&password=admin"
                     + "&knownHostsFile=" + service.getKnownHostsFile() + options;
        template.sendBodyAndHeader(uri, "Hello World", Exchange.FILE_NAME, "hello-kex.txt");
        assertFalse(service.negotiatedKex.isEmpty(), "The server completed no key exchange");
        return List.copyOf(service.negotiatedKex);
    }

    @Test
    public void defaultProposalNegotiatesMlKem() {
        for (String kex : upload("")) {
            assertEquals(MLKEM, kex);
        }
    }

    /**
     * The server supports sntrup761, so the test above can only pass because the client proposes ML-KEM first. An
     * explicit {@code keyExchangeProtocols} keeps the order the user gave.
     */
    @Test
    public void explicitProposalKeepsItsOrder() {
        for (String kex : upload("&keyExchangeProtocols=" + SNTRUP + "," + MLKEM)) {
            assertEquals(SNTRUP, kex);
        }
    }

    static class KexRecordingSftpEmbeddedService extends SftpEmbeddedService {

        final List<String> negotiatedKex = new CopyOnWriteArrayList<>();

        @Override
        public void setUpServer() throws Exception {
            super.setUpServer();
            sshd.addSessionListener(new SessionListener() {
                @Override
                public void sessionEvent(Session session, Event event) {
                    if (event == Event.KexCompleted) {
                        negotiatedKex.add(session.getNegotiatedKexParameter(KexProposalOption.ALGORITHMS));
                    }
                }
            });
        }
    }
}
