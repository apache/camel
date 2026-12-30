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
package org.apache.camel.dataformat.xmlsecurity;

import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.util.Arrays;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.xml.security.encryption.XMLCipher;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The exception for a pass phrase that is not a valid key must not have the pass phrase in its message.
 */
class XmlSecurityInvalidPassPhraseTest extends CamelTestSupport {

    // a Triple DES key has 24 bytes
    private static final String PASS_PHRASE = "too short";

    @Test
    void testPassPhraseIsMasked() {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody("direct:start", TestHelper.XML_FRAGMENT));

        assertInstanceOf(InvalidKeyException.class, e.getCause());
        String bytes = Arrays.toString(PASS_PHRASE.getBytes(StandardCharsets.UTF_8));
        for (Throwable t = e; t != null; t = t.getCause()) {
            assertFalse(t.toString().contains(PASS_PHRASE), t::toString);
            assertFalse(t.toString().contains(bytes), t::toString);
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                XMLSecurityDataFormat format = new XMLSecurityDataFormat();
                format.setPassPhrase(PASS_PHRASE.getBytes(StandardCharsets.UTF_8));
                format.setXmlCipherAlgorithm(XMLCipher.TRIPLEDES);
                format.setSecureTag("//cheesesites/italy/cheese");
                format.setSecureTagContents(true);
                from("direct:start").marshal(format).to("mock:encrypted");
            }
        };
    }
}
