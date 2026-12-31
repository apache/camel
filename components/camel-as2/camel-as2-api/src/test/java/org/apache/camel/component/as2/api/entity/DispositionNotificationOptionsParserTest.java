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
package org.apache.camel.component.as2.api.entity;

import org.apache.camel.component.as2.api.util.AS2HeaderUtils.Parameter;
import org.apache.hc.core5.http.ParseException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class DispositionNotificationOptionsParserTest {

    private static final String TEST_NAME_VALUES
            = " signed-receipt-protocol   =   optional  , pkcs7-signature  ;    signed-receipt-micalg   =    required  ,  sha1  ";
    private static final String SIGNED_RECEIPT_PROTOCOL_ATTRIBUTE = "signed-receipt-protocol";
    private static final String SIGNED_RECEIPT_PROTOCOL_IMPORTANCE = "optional";
    private static final String[] SIGNED_RECEIPT_PROTOCOL_VALUES = { "pkcs7-signature" };
    private static final String SIGNED_RECEIPT_MICALG_ATTRIBUTE = "signed-receipt-micalg";
    private static final String SIGNED_RECEIPT_MICALG_IMPORTANCE = "required";
    private static final String[] SIGNED_RECEIPT_MICALG_VALUES = { "sha1" };

    @Test
    public void parseDispositionNotificationOptionsTest() throws ParseException {

        DispositionNotificationOptions dispositionNotificationOptions
                = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(TEST_NAME_VALUES, null);
        Parameter signedReceiptProtocol = dispositionNotificationOptions.getSignedReceiptProtocol();
        assertNotNull(signedReceiptProtocol, "signed receipt protocol not parsed");
        assertEquals(SIGNED_RECEIPT_PROTOCOL_ATTRIBUTE, signedReceiptProtocol.getAttribute(),
                "Unexpected value for signed receipt protocol attribute");
        assertEquals(SIGNED_RECEIPT_PROTOCOL_IMPORTANCE, signedReceiptProtocol.getImportance().getImportance(),
                "Unexpected value for signed receipt protocol importance");
        assertArrayEquals(SIGNED_RECEIPT_PROTOCOL_VALUES, signedReceiptProtocol.getValues(),
                "Unexpected value for parameter importance");

        Parameter signedReceiptMicalg = dispositionNotificationOptions.getSignedReceiptMicalg();
        assertNotNull(signedReceiptProtocol, "signed receipt micalg not parsed");
        assertEquals(SIGNED_RECEIPT_MICALG_ATTRIBUTE, signedReceiptMicalg.getAttribute(),
                "Unexpected value for signed receipt micalg attribute");
        assertEquals(SIGNED_RECEIPT_MICALG_IMPORTANCE, signedReceiptMicalg.getImportance().getImportance(),
                "Unexpected value for signed receipt micalg importance");
        assertArrayEquals(SIGNED_RECEIPT_MICALG_VALUES, signedReceiptMicalg.getValues(),
                "Unexpected value for micalg importance");
    }

    @Test
    public void parseWithoutImportanceTest() throws ParseException {
        // CAMEL-28970: a sender that leaves the importance out must not lose the first value
        DispositionNotificationOptions options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=optional, pkcs7-signature; signed-receipt-micalg=sha-256, sha1", null);
        assertEquals("optional", options.getSignedReceiptProtocol().getImportance().getImportance());
        assertArrayEquals(new String[] { "pkcs7-signature" }, options.getSignedReceiptProtocol().getValues());
        assertNull(options.getSignedReceiptMicalg().getImportance(), "no importance was sent");
        assertArrayEquals(new String[] { "sha-256", "sha1" }, options.getSignedReceiptMicalg().getValues(),
                "the first algorithm is a value, not the importance");

        // the parameter after a ';' is a parameter of its own, not values of the one before it
        options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=pkcs7-signature; signed-receipt-micalg=optional, sha-512", null);
        assertNull(options.getSignedReceiptProtocol().getImportance(), "no importance was sent");
        assertArrayEquals(new String[] { "pkcs7-signature" }, options.getSignedReceiptProtocol().getValues());
        assertNotNull(options.getSignedReceiptMicalg(), "signed receipt micalg not parsed");
        assertEquals("optional", options.getSignedReceiptMicalg().getImportance().getImportance());
        assertArrayEquals(new String[] { "sha-512" }, options.getSignedReceiptMicalg().getValues());

        // a single value without importance, and the other parameter after it
        options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-micalg=sha-512; signed-receipt-protocol=optional, pkcs7-signature", null);
        assertNull(options.getSignedReceiptMicalg().getImportance(), "no importance was sent");
        assertArrayEquals(new String[] { "sha-512" }, options.getSignedReceiptMicalg().getValues());
        assertArrayEquals(new String[] { "pkcs7-signature" }, options.getSignedReceiptProtocol().getValues());

        // an importance with no values does not swallow the next parameter either
        options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=optional; signed-receipt-micalg=required, sha-256", null);
        assertEquals("optional", options.getSignedReceiptProtocol().getImportance().getImportance());
        assertArrayEquals(new String[0], options.getSignedReceiptProtocol().getValues());
        assertArrayEquals(new String[] { "sha-256" }, options.getSignedReceiptMicalg().getValues());
    }

    @Test
    public void parseTrailingCommaTest() throws ParseException {
        // CAMEL-28970: a trailing comma adds no empty value
        DispositionNotificationOptions options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=optional, pkcs7-signature; signed-receipt-micalg=optional, sha-256,", null);
        assertArrayEquals(new String[] { "pkcs7-signature" }, options.getSignedReceiptProtocol().getValues());
        assertEquals("optional", options.getSignedReceiptMicalg().getImportance().getImportance());
        assertArrayEquals(new String[] { "sha-256" }, options.getSignedReceiptMicalg().getValues());

        // trailing comma without an importance either
        options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=optional, pkcs7-signature; signed-receipt-micalg=sha-256,", null);
        assertNull(options.getSignedReceiptMicalg().getImportance(), "no importance was sent");
        assertArrayEquals(new String[] { "sha-256" }, options.getSignedReceiptMicalg().getValues());

        // an importance followed only by a trailing comma has no values at all, not one empty value
        options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=optional, pkcs7-signature; signed-receipt-micalg=optional,", null);
        assertEquals("optional", options.getSignedReceiptMicalg().getImportance().getImportance());
        assertArrayEquals(new String[0], options.getSignedReceiptMicalg().getValues());

        // a comma before the ';' adds no empty value and does not swallow the next parameter
        options = DispositionNotificationOptionsParser.parseDispositionNotificationOptions(
                "signed-receipt-protocol=optional, pkcs7-signature,; signed-receipt-micalg=optional, sha-256", null);
        assertArrayEquals(new String[] { "pkcs7-signature" }, options.getSignedReceiptProtocol().getValues());
        assertArrayEquals(new String[] { "sha-256" }, options.getSignedReceiptMicalg().getValues());
    }

    @Test
    public void parameterToStringTest() {
        // CAMEL-28970: without an importance the first value follows the '=', with one it follows a ','
        assertEquals("signed-receipt-micalg=sha-256,sha1",
                new Parameter("signed-receipt-micalg", null, new String[] { "sha-256", "sha1" }).toString());
        assertEquals("signed-receipt-micalg=optional,sha-256",
                new Parameter("signed-receipt-micalg", "optional", new String[] { "sha-256" }).toString());
        assertEquals("signed-receipt-protocol=pkcs7-signature",
                new Parameter("signed-receipt-protocol", null, new String[] { "pkcs7-signature" }).toString());
    }

}
