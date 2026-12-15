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

import java.security.KeyPair;
import java.security.KeyStore;
import java.security.Security;
import java.security.Signature;

import javax.crypto.spec.SecretKeySpec;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.bouncycastle.jcajce.SecretKeyWithEncapsulation;
import org.bouncycastle.jcajce.interfaces.MLDSAPublicKey;
import org.bouncycastle.jcajce.spec.MLDSAParameterSpec;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    void keyStoreBeanWithoutAliasKeepsDefaultKemMaterial() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("unrelatedKeyStore", emptyKeyStore());
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:kem")
                            .to("pqc:enc?operation=generateSecretKeyEncapsulation&keyEncapsulationAlgorithm=MLKEM"
                                + "&symmetricKeyAlgorithm=AES")
                            .to("pqc:dec?operation=extractSecretKeyEncapsulation&keyEncapsulationAlgorithm=MLKEM"
                                + "&symmetricKeyAlgorithm=AES");
                }
            });
            context.start();

            Exchange result = context.createProducerTemplate().request("direct:kem", e -> e.getMessage().setBody(""));

            assertNull(result.getException(), "key encapsulation must not fail when a KeyStore bean is only autowired");
            assertNotNull(result.getMessage().getBody(SecretKeyWithEncapsulation.class));
        }
    }

    /**
     * The parameterSpec gate must ignore an autowired KeyStore as well: otherwise it skips the requested NIST level and
     * the endpoint silently signs with the default ML-DSA key pair instead.
     */
    @Test
    void keyStoreBeanWithoutAliasKeepsParameterSpecMaterial() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("unrelatedKeyStore", emptyKeyStore());
            context.start();

            KeyPair keyPair = context.getEndpoint(
                    "pqc:s?operation=sign&signatureAlgorithm=MLDSA&parameterSpec=ml_dsa_87", PQCEndpoint.class)
                    .getConfiguration().getKeyPair();

            assertEquals(MLDSAParameterSpec.ml_dsa_87.getName(),
                    ((MLDSAPublicKey) keyPair.getPublic()).getParameterSpec().getName());
        }
    }

    @Test
    void keyStoreOnTheUriWithoutAliasFailsTheEndpoint() throws Exception {
        String message = startFailure("keyStore=#keyStore&keyStorePassword=changeit", true);
        assertTrue(message.contains("but keyPairAlias is not"), message);
        assertFalse(message.contains("changeit"), "the password must not appear in the message: " + message);
    }

    /**
     * URI option names bind whatever their case, so the check must not depend on the spelling: a missed one signs with
     * the default key pair.
     */
    @Test
    void keyStoreOptionsInAnyCaseWithoutAliasFailTheEndpoint() throws Exception {
        for (String options : new String[] {
                "keystore=#keyStore", "keystorepassword=changeit", "key-store-password=changeit" }) {
            String message = startFailure(options, true);
            assertTrue(message.contains("but keyPairAlias is not"), message);
        }
    }

    /**
     * signer is autowired too, and a signer also stops the component from installing the default key pair. The producer
     * must fail at start rather than with a NullPointerException on the first exchange.
     */
    @Test
    void signerBeanWithoutKeyPairFailsTheStart() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("signer", Signature.getInstance("ML-DSA", BouncyCastleProvider.PROVIDER_NAME));
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:sign").to("pqc:sign?operation=sign&signatureAlgorithm=MLDSA");
                }
            });
            String message = illegalArgumentMessage(assertThrows(Exception.class, context::start));
            assertTrue(message.contains("needs a key pair"), message);
        }
    }

    @Test
    void aliasOfSecretKeyEntryFailsTheStart() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            KeyStore keyStore = emptyKeyStore();
            keyStore.setEntry("mykey", new KeyStore.SecretKeyEntry(new SecretKeySpec(new byte[16], "AES")),
                    new KeyStore.PasswordProtection("changeit".toCharArray()));
            context.getRegistry().bind("keyStore", keyStore);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:sign").to("pqc:sign?operation=sign&signatureAlgorithm=MLDSA&keyPairAlias=mykey"
                                           + "&keyStorePassword=changeit");
                }
            });
            String message = illegalArgumentMessage(assertThrows(Exception.class, context::start));
            assertTrue(message.contains("secret key"), message);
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
            return illegalArgumentMessage(assertThrows(Exception.class, context::start));
        }
    }

    private static String illegalArgumentMessage(Exception e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof IllegalArgumentException) {
                return t.getMessage();
            }
        }
        throw new AssertionError("expected an IllegalArgumentException in the cause chain", e);
    }

    private static KeyStore emptyKeyStore() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        keyStore.load(null, null);
        return keyStore;
    }
}
