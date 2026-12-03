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
package org.apache.camel.component.pqc;

import java.security.KeyStore;
import java.security.Security;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The keyStore option is autowired, so any KeyStore bean in the registry sets it. Without keyPairAlias the producer
 * cannot read a key pair from it: the endpoint must keep its default key material instead of signing with a null key
 * pair (CAMEL-27960). An incomplete keyPairAlias configuration must fail the start with a message that names the
 * missing piece.
 */
class PQCKeyStoreWithoutAliasTest {

    @BeforeAll
    static void startup() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @Test
    void keyStoreBeanWithoutAliasKeepsDefaultMaterial() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("unrelatedKeyStore", emptyKeyStore());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:sign")
                            .to("pqc:sign?operation=sign&signatureAlgorithm=MLDSA")
                            .to("pqc:verify?operation=verify&signatureAlgorithm=MLDSA");
                }
            });
            context.start();

            Exchange result = context.createProducerTemplate().request("direct:sign",
                    e -> e.getMessage().setBody("Hello"));

            assertNull(result.getException(), "signing must not fail when a KeyStore bean is only autowired");
            assertNotNull(result.getMessage().getHeader(PQCConstants.SIGNATURE, byte[].class));
            assertTrue(result.getMessage().getHeader(PQCConstants.VERIFY, Boolean.class),
                    "verify must accept the signature made with the same default key pair");
        }
    }

    @Test
    void aliasWithoutPasswordFailsTheStart() throws Exception {
        String message = startFailure("keyPairAlias=mykey", true);
        assertTrue(message.contains("keyStorePassword"), message);
    }

    @Test
    void aliasWithoutKeyStoreFailsTheStart() throws Exception {
        String message = startFailure("keyPairAlias=mykey&keyStorePassword=changeit", false);
        assertTrue(message.contains("no keyStore"), message);
    }

    @Test
    void aliasMissingFromKeyStoreFailsTheStart() throws Exception {
        String message = startFailure("keyPairAlias=mykey&keyStorePassword=changeit", true);
        assertTrue(message.contains("under keyPairAlias mykey"), message);
    }

    private static String startFailure(String keyOptions, boolean bindKeyStore) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            if (bindKeyStore) {
                context.getRegistry().bind("keyStore", emptyKeyStore());
            }
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:sign").to("pqc:sign?operation=sign&signatureAlgorithm=MLDSA&" + keyOptions);
                }
            });
            Exception e = assertThrows(Exception.class, context::start);
            for (Throwable t = e; t != null; t = t.getCause()) {
                if (t instanceof IllegalArgumentException) {
                    return t.getMessage();
                }
            }
            throw new AssertionError("expected an IllegalArgumentException in the cause chain", e);
        }
    }

    private static KeyStore emptyKeyStore() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        return keyStore;
    }
}
