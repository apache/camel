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
package org.apache.camel.component.as2.api;

import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests for CAMEL-27943: AS2SignatureAlgorithm OID corrections for SHA1WITHRSA, MD2WITHRSA, and SHA224WITHRSA.
 */
public class AS2SignatureAlgorithmOidTest {

    @Test
    public void testSHA1WithRSAHasCorrectOid() {
        // SHA1WITHRSA should use sha1WithRSAEncryption OID, not id_rsassa_pkcs1_v1_5_with_sha3_224
        assertEquals(PKCSObjectIdentifiers.sha1WithRSAEncryption,
                AS2SignatureAlgorithm.SHA1WITHRSA.getSignatureAlgorithm().getAlgorithm(),
                "SHA1WITHRSA should use PKCSObjectIdentifiers.sha1WithRSAEncryption");
    }

    @Test
    public void testMD2WithRSAHasCorrectOid() {
        // MD2WITHRSA should use md2WithRSAEncryption OID, not id_rsassa_pkcs1_v1_5_with_sha3_224
        assertEquals(PKCSObjectIdentifiers.md2WithRSAEncryption,
                AS2SignatureAlgorithm.MD2WITHRSA.getSignatureAlgorithm().getAlgorithm(),
                "MD2WITHRSA should use PKCSObjectIdentifiers.md2WithRSAEncryption");
    }

    @Test
    public void testSHA224WithRSAHasCorrectOid() {
        // SHA224WITHRSA should use sha224WithRSAEncryption OID, not sha1WithRSAEncryption
        assertEquals(PKCSObjectIdentifiers.sha224WithRSAEncryption,
                AS2SignatureAlgorithm.SHA224WITHRSA.getSignatureAlgorithm().getAlgorithm(),
                "SHA224WITHRSA should use PKCSObjectIdentifiers.sha224WithRSAEncryption");
    }
}
