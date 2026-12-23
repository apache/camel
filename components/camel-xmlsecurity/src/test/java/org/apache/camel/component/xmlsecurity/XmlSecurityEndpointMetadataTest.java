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
package org.apache.camel.component.xmlsecurity;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.apache.camel.Endpoint;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureConstants;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Both endpoints refuse to create a consumer, and the generated metadata lists the signer-only headers only for
 * xmlsecurity-sign.
 */
public class XmlSecurityEndpointMetadataTest extends CamelTestSupport {

    private static final String[] SIGNER_ONLY_HEADERS = {
            XmlSignatureConstants.HEADER_XPATHS_TO_ID_ATTRIBUTES,
            XmlSignatureConstants.HEADER_XADES_QUALIFYING_PROPERTIES_ID,
            XmlSignatureConstants.HEADER_XADES_SIGNED_DATA_OBJECT_PROPERTIES_ID,
            XmlSignatureConstants.HEADER_XADES_SIGNED_SIGNATURE_PROPERTIES_ID,
            XmlSignatureConstants.HEADER_XADES_DATA_OBJECT_FORMAT_ENCODING,
            XmlSignatureConstants.HEADER_XADES_NAMESPACE,
            XmlSignatureConstants.HEADER_XADES_PREFIX };

    @Test
    void verifierEndpointCannotBeConsumedFrom() {
        Endpoint endpoint = context.getEndpoint("xmlsecurity-verify:noConsumer");
        assertThrows(UnsupportedOperationException.class, () -> endpoint.createConsumer(exchange -> {
        }));
    }

    @Test
    void signerEndpointCannotBeConsumedFrom() {
        Endpoint endpoint = context.getEndpoint("xmlsecurity-sign:noConsumer");
        assertThrows(UnsupportedOperationException.class, () -> endpoint.createConsumer(exchange -> {
        }));
    }

    @Test
    void signerOnlyHeadersAreNotListedForTheVerifier() throws Exception {
        JsonObject verifyHeaders = headers("xmlsecurity-verify");
        JsonObject signHeaders = headers("xmlsecurity-sign");
        for (String header : SIGNER_ONLY_HEADERS) {
            assertFalse(verifyHeaders.containsKey(header), header + " must not be listed for xmlsecurity-verify");
            assertTrue(signHeaders.containsKey(header), header + " must be listed for xmlsecurity-sign");
        }
    }

    @Test
    void xpathsToIdAttributesHeaderIsAList() throws Exception {
        JsonObject header = (JsonObject) headers("xmlsecurity-sign").get(XmlSignatureConstants.HEADER_XPATHS_TO_ID_ATTRIBUTES);
        assertEquals("java.util.List<javax.xml.crypto.dsig.spec.XPathFilterParameterSpec>", header.getString("javaType"));
    }

    private static JsonObject headers(String scheme) throws Exception {
        String resource = "META-INF/org/apache/camel/component/xmlsecurity/" + scheme + ".json";
        try (InputStream is = XmlSecurityEndpointMetadataTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(is, resource);
            JsonObject json = (JsonObject) Jsoner.deserialize(new String(is.readAllBytes(), StandardCharsets.UTF_8));
            return (JsonObject) json.get("headers");
        }
    }
}
