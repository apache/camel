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
package org.apache.camel.component.cyberark.vault;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The URI path of the endpoint is the label, which is the default ID of the secret, and the service location takes its
 * protocol from the url option.
 */
class CyberArkVaultEndpointUriTest extends CamelTestSupport {

    private static final String CONJUR = "account=myaccount&authToken=my-token";

    @Test
    void pathIsTheLabelAndTheDefaultSecretId() throws Exception {
        CyberArkVaultEndpoint endpoint = createEndpoint("cyberark-vault:db/password?url=https://conjur.example.com&" + CONJUR);

        assertEquals("db/password", endpoint.getConfiguration().getLabel());
        assertEquals("db/password", endpoint.getConfiguration().getSecretId());
    }

    @Test
    void secretIdOptionReplacesThePath() throws Exception {
        CyberArkVaultEndpoint endpoint = createEndpoint(
                "cyberark-vault:mysecret?secretId=app/apikey&url=https://conjur.example.com&" + CONJUR);

        assertEquals("mysecret", endpoint.getConfiguration().getLabel());
        assertEquals("app/apikey", endpoint.getConfiguration().getSecretId());
    }

    @Test
    void serviceProtocolIsTheSchemeOfTheUrl() throws Exception {
        CyberArkVaultEndpoint http = createEndpoint("cyberark-vault:http?url=http://localhost:8080&" + CONJUR);
        CyberArkVaultEndpoint https = createEndpoint("cyberark-vault:https?url=HTTPS://conjur.example.com&" + CONJUR);

        assertEquals("http", http.getServiceProtocol());
        assertEquals("http://localhost:8080", http.getServiceUrl());
        assertEquals("https", https.getServiceProtocol());
    }

    private CyberArkVaultEndpoint createEndpoint(String uri) throws Exception {
        return (CyberArkVaultEndpoint) context.getComponent("cyberark-vault").createEndpoint(uri);
    }
}
