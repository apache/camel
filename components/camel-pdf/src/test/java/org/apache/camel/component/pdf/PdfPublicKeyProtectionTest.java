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
package org.apache.camel.component.pdf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.Date;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.PublicKeyProtectionPolicy;
import org.apache.pdfbox.pdmodel.encryption.PublicKeyRecipient;
import org.apache.pdfbox.text.PDFTextStripper;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The create and append operations encrypt the document with a PublicKeyProtectionPolicy, for the certificate of a
 * recipient.
 */
public class PdfPublicKeyProtectionTest extends CamelTestSupport {

    private static final String ALIAS = "recipient";
    private static final char[] KEYSTORE_PASSWORD = "secret".toCharArray();

    private static X509Certificate certificate;
    private static byte[] keyStore;

    @BeforeAll
    public static void createRecipient() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keyPair = generator.generateKeyPair();
        X500Name name = new X500Name("CN=Camel PDF Test");
        long now = System.currentTimeMillis();
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                name, BigInteger.valueOf(now), new Date(now - 60_000L), new Date(now + 3_600_000L), name,
                keyPair.getPublic());
        certificate = new JcaX509CertificateConverter().getCertificate(
                builder.build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate())));

        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry(ALIAS, keyPair.getPrivate(), KEYSTORE_PASSWORD, new Certificate[] { certificate });
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ks.store(bos, KEYSTORE_PASSWORD);
        keyStore = bos.toByteArray();
    }

    @Test
    public void testCreateWithPublicKeyProtectionPolicy() throws Exception {
        Object body = template.requestBodyAndHeader("pdf:create", "Secret text",
                PdfHeaderConstants.PROTECTION_POLICY_HEADER_NAME, createPolicy());
        assertEncryptedForRecipient(body, "Secret text", 1);
    }

    @Test
    public void testAppendWithPublicKeyProtectionPolicy() throws Exception {
        try (PDDocument document = PDFUtil.textToPDF("first page")) {
            Object body = template.request("pdf:append", exchange -> {
                exchange.getIn().setBody("Secret text");
                exchange.getIn().setHeader(PdfHeaderConstants.PDF_DOCUMENT_HEADER_NAME, document);
                exchange.getIn().setHeader(PdfHeaderConstants.PROTECTION_POLICY_HEADER_NAME, createPolicy());
            }).getMessage().getBody();
            assertEncryptedForRecipient(body, "Secret text", 2);
        }
    }

    private static PublicKeyProtectionPolicy createPolicy() {
        PublicKeyRecipient recipient = new PublicKeyRecipient();
        recipient.setX509(certificate);
        recipient.setPermission(new AccessPermission());
        PublicKeyProtectionPolicy policy = new PublicKeyProtectionPolicy();
        policy.addRecipient(recipient);
        policy.setEncryptionKeyLength(128);
        return policy;
    }

    private static void assertEncryptedForRecipient(Object body, String expectedText, int expectedPages)
            throws Exception {
        byte[] pdf = ((ByteArrayOutputStream) body).toByteArray();
        // without the private key of the recipient, the document cannot be opened
        assertThrows(Exception.class, () -> Loader.loadPDF(pdf).close());
        try (PDDocument doc = Loader.loadPDF(pdf, new String(KEYSTORE_PASSWORD), new ByteArrayInputStream(keyStore),
                ALIAS)) {
            assertTrue(doc.isEncrypted(), "Expected encrypted document");
            assertEquals("Adobe.PubSec", doc.getEncryption().getFilter());
            assertEquals(expectedPages, doc.getNumberOfPages());
            assertThat(new PDFTextStripper().getText(doc), containsString(expectedText));
        }
    }
}
