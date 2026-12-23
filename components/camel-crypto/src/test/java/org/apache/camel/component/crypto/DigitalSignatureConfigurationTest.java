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
package org.apache.camel.component.crypto;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;

import org.apache.camel.CamelContext;
import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The reference-name options resolve their object from the registry, and each of them has to do so on its own: a
 * SecureRandom reference does not depend on a keystore being configured.
 */
public class DigitalSignatureConfigurationTest {

    @Test
    public void secureRandomNameShouldResolveWithoutAKeystore() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SecureRandom random = new SecureRandom();
            context.getRegistry().bind("mySecureRandom", random);

            DigitalSignatureConfiguration configuration = new DigitalSignatureConfiguration();
            configuration.setCamelContext(context);
            configuration.setSecureRandomName("mySecureRandom");

            assertSame(random, configuration.getSecureRandom(),
                    "the SecureRandom named by secureRandomName has to be used");
            assertEquals("mySecureRandom", configuration.getSecureRandomName());
        }
    }

    @Test
    public void secureRandomNameShouldResolveTheSameWayAsTheOtherReferenceNames() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SecureRandom random = new SecureRandom();
            context.getRegistry().bind("mySecureRandom", random);

            // the order the endpoint's configurer happens to set the options in must not matter
            DigitalSignatureConfiguration configuration = new DigitalSignatureConfiguration();
            configuration.setSecureRandomName("mySecureRandom");
            assertNull(configuration.getSecureRandom(), "nothing can be resolved before the context is known");

            configuration.setCamelContext(context);

            assertSame(random, configuration.getSecureRandom(),
                    "setCamelContext retries the reference names, so the SecureRandom has to be resolved then");
        }
    }

    @Test
    public void anUnknownSecureRandomNameShouldNotClearTheConfiguredOne() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            SecureRandom random = new SecureRandom();

            DigitalSignatureConfiguration configuration = new DigitalSignatureConfiguration();
            configuration.setCamelContext(context);
            configuration.setSecureRandom(random);
            configuration.setSecureRandomName("notInTheRegistry");

            assertSame(random, configuration.getSecureRandom(),
                    "a name that resolves to nothing must leave the configured SecureRandom alone");
        }
    }

    @Test
    public void privateKeyOptionShouldBeReadableWithoutAPassword() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            PrivateKey privateKey = generator.generateKeyPair().getPrivate();
            context.getRegistry().bind("myPrivateKey", privateKey);
            context.start();

            DigitalSignatureEndpoint endpoint
                    = context.getEndpoint("crypto:sign:basic?privateKey=#myPrivateKey", DigitalSignatureEndpoint.class);

            assertSame(privateKey, endpoint.getPrivateKey());
            assertSame(privateKey, endpoint.getConfiguration().getPrivateKey("unknownAlias"));
            assertSame(privateKey,
                    new DigitalSignatureEndpointConfigurer().getOptionValue(endpoint, "privateKey", false),
                    "the configurer has to return the value of the privateKey option");
        }
    }

    @Test
    public void nameShouldBeStoredFromTheUri() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();

            DigitalSignatureEndpoint sign = context.getEndpoint("crypto:sign:basic", DigitalSignatureEndpoint.class);
            assertEquals(CryptoOperation.sign, sign.getConfiguration().getCryptoOperation());
            assertEquals("basic", sign.getConfiguration().getName());

            DigitalSignatureEndpoint verify = context.getEndpoint("crypto:verify://other", DigitalSignatureEndpoint.class);
            assertEquals(CryptoOperation.verify, verify.getConfiguration().getCryptoOperation());
            assertEquals("other", verify.getConfiguration().getName());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = { "keystoreName", "privateKeyName", "publicKeyName", "certificateName" })
    public void anUnknownReferenceNameShouldFailWhenTheEndpointIsCreated(String option) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();

            ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                    () -> context.getEndpoint("crypto:sign:basic?" + option + "=notInTheRegistry"));

            IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
            assertTrue(cause.getMessage().contains(option), cause.getMessage());
            assertTrue(cause.getMessage().contains("'notInTheRegistry'"), cause.getMessage());
        }
    }

    @Test
    public void anUnknownReferenceNameShouldFailForAComponentLevelOption() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            DigitalSignatureComponent component = new DigitalSignatureComponent();
            component.getConfiguration().setKeystoreName("notInTheRegistry");
            context.addComponent("crypto", component);
            context.start();

            ResolveEndpointFailedException e = assertThrows(ResolveEndpointFailedException.class,
                    () -> context.getEndpoint("crypto:sign:basic"));
            IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, e.getCause());
            assertTrue(cause.getMessage().contains("keystoreName"), cause.getMessage());
        }
    }

    @Test
    public void anUnknownReferenceNameShouldFailForAnEndpointConfiguredInJava() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            DigitalSignatureConfiguration configuration = new DigitalSignatureConfiguration();
            configuration.setCryptoOperation(CryptoOperation.sign);
            configuration.setPrivateKeyName("notInTheRegistry");
            DigitalSignatureEndpoint endpoint = new DigitalSignatureEndpoint(
                    "crypto:sign:java", context.getComponent("crypto", DigitalSignatureComponent.class), configuration);
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from("direct:start").to(endpoint);
                }
            });

            Exception e = assertThrows(Exception.class, context::start);
            Throwable cause = e;
            while (cause != null && !(cause instanceof IllegalArgumentException)) {
                cause = cause.getCause();
            }
            assertInstanceOf(IllegalArgumentException.class, cause, "the cause has to name the unknown bean");
            assertTrue(cause.getMessage().contains("privateKeyName"), cause.getMessage());
        }
    }

    @Test
    public void anUnknownReferenceNameShouldKeepTheObjectThatIsSetDirectly() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            KeyPair keyPair = generateKeyPair();
            context.getRegistry().bind("myPrivateKey", keyPair.getPrivate());
            context.start();

            DigitalSignatureEndpoint endpoint = context.getEndpoint(
                    "crypto:sign:basic?privateKey=#myPrivateKey&privateKeyName=notInTheRegistry",
                    DigitalSignatureEndpoint.class);

            assertSame(keyPair.getPrivate(), endpoint.getConfiguration().getPrivateKey());
        }
    }

    @Test
    public void validReferenceNamesShouldResolve() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            KeyPair keyPair = generateKeyPair();
            KeyStore keystore = SignatureTest.loadKeystore();
            Certificate certificate = keystore.getCertificate("bob");
            context.getRegistry().bind("myKeystore", keystore);
            context.getRegistry().bind("myPrivateKey", keyPair.getPrivate());
            context.getRegistry().bind("myPublicKey", keyPair.getPublic());
            context.getRegistry().bind("myCertificate", certificate);
            context.start();

            DigitalSignatureEndpoint endpoint = context.getEndpoint(
                    "crypto:verify:basic?keystoreName=myKeystore&privateKeyName=myPrivateKey&publicKeyName=myPublicKey"
                                                                    + "&certificateName=myCertificate",
                    DigitalSignatureEndpoint.class);

            DigitalSignatureConfiguration configuration = endpoint.getConfiguration();
            assertSame(keystore, configuration.getKeystore());
            assertSame(keyPair.getPrivate(), configuration.getPrivateKey());
            assertSame(keyPair.getPublic(), configuration.getPublicKey());
            assertSame(certificate, configuration.getCertificate());
        }
    }

    private static KeyPair generateKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

}
