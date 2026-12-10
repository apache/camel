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
package org.apache.camel.component.aws2.s3;

import org.apache.camel.util.URISupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AWS2S3CustomerKeyMaskingTest {

    // a sample base64-encoded 256-bit value, wrapped in RAW() as the component documentation shows, so the
    // + and / that a base64 value may contain reach the query sanitizer unchanged
    private static final String CUSTOMER_KEY = "Zx+9aF/kR3mN7pQ2sT5vW8yB1dG4hJ6kL0oP3rC9uE0=";

    @Test
    void customerKeyIdIsMaskedInSanitizedEndpointUri() {
        String uri = "aws2-s3://mybucket?region=eu-west-1&useCustomerKey=true"
                     + "&customerKeyId=RAW(" + CUSTOMER_KEY + ")"
                     + "&customerKeyMD5=YmFzZTY0bWQ1ZGlnZXN0"
                     + "&customerAlgorithm=AES256";

        String sanitized = URISupport.sanitizeUri(uri);

        // the customer key is key material and must not survive in a sanitized endpoint URI
        assertFalse(sanitized.contains(CUSTOMER_KEY),
                "customerKeyId value must be masked in a sanitized endpoint URI");
        assertTrue(sanitized.contains("customerKeyId=xxxxxx"),
                "customerKeyId must be replaced with the mask token");

        // the MD5 checksum and the algorithm name are not key material and stay visible
        assertTrue(sanitized.contains("customerKeyMD5=YmFzZTY0bWQ1ZGlnZXN0"),
                "customerKeyMD5 is a checksum, not key material, and must remain visible");
        assertTrue(sanitized.contains("customerAlgorithm=AES256"),
                "customerAlgorithm must remain visible");
    }
}
