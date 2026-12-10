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

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureChecker;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureConstants;
import org.apache.camel.component.xmlsecurity.api.XmlSignatureException;
import org.apache.camel.component.xmlsecurity.util.TestKeystore;
import org.apache.camel.spi.Registry;
import org.apache.camel.support.processor.validation.SchemaValidationException;
import org.apache.camel.test.junit5.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The CamelXmlSignatureSchemaResourceUri header replaces the schemaResourceUri option only when allowSchemaFromHeader
 * is enabled, and a blank header value counts as not set.
 */
public class XmlSignatureSchemaFromHeaderTest extends CamelTestSupport {

    private static final String TEST_XSD = "org/apache/camel/component/xmlsecurity/Test.xsd";
    private static final String TEST_COMPLEX_XSD = "org/apache/camel/component/xmlsecurity/TestComplex.xsd";

    // valid for Test.xsd
    private static final String SIMPLE_BODY
            = "<ns:root xmlns:ns=\"http://test\"><a ID=\"myID\"><b>bValue</b></a></ns:root>";
    // valid for TestComplex.xsd, but not for Test.xsd
    private static final String COMPLEX_BODY
            = "<ns:root xmlns:ns=\"http://test\"><test ID=\"myID\"><b>bValue</b><ts:B xmlns:ts=\"http://testB\">"
              + "<C ID=\"cID\"><D>dvalue</D></C></ts:B></test></ns:root>";

    private final List<Boolean> schemaValidationExecuted = new CopyOnWriteArrayList<>();

    @Override
    protected void bindToRegistry(Registry registry) throws Exception {
        registry.bind("accessor", TestKeystore.getKeyAccessor("bob"));
        registry.bind("selector", TestKeystore.getKeySelector("bob"));
        registry.bind("checker",
                (XmlSignatureChecker) input -> schemaValidationExecuted.add(input.isXmlSchemaValidationExecuted()));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                onException(Exception.class).handled(true).to("mock:exception");

                from("direct:sign")
                        .to("xmlsecurity-sign:schemaDefault?keyAccessor=#accessor&schemaResourceUri=" + TEST_XSD)
                        .to("mock:signed");
                from("direct:signAllowed")
                        .to("xmlsecurity-sign:schemaAllowed?keyAccessor=#accessor&allowSchemaFromHeader=true"
                            + "&schemaResourceUri=" + TEST_XSD)
                        .to("mock:signed");

                from("direct:verifyWithoutSchema")
                        .to("xmlsecurity-sign:enveloped?keyAccessor=#accessor&parentLocalName=root"
                            + "&parentNamespace=http://test&clearHeaders=false")
                        .to("xmlsecurity-verify:withoutSchema?keySelector=#selector&allowSchemaFromHeader=true"
                            + "&xmlSignatureChecker=#checker")
                        .to("mock:verified");
                from("direct:verifyWithSchema")
                        .to("xmlsecurity-sign:enveloped?keyAccessor=#accessor&parentLocalName=root"
                            + "&parentNamespace=http://test&clearHeaders=false")
                        .to("xmlsecurity-verify:withSchema?keySelector=#selector&schemaResourceUri=" + TEST_XSD
                            + "&xmlSignatureChecker=#checker")
                        .to("mock:verified");
            }
        };
    }

    @Test
    public void schemaHeaderIsIgnoredByDefault() throws Exception {
        expectFailure();

        template.sendBodyAndHeader("direct:sign", COMPLEX_BODY,
                XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI, TEST_COMPLEX_XSD);

        MockEndpoint.assertIsSatisfied(context);
        assertCaught(SchemaValidationException.class);
    }

    @Test
    public void schemaHeaderReplacesSchemaWhenAllowed() throws Exception {
        getMockEndpoint("mock:signed").expectedMessageCount(1);
        getMockEndpoint("mock:exception").expectedMessageCount(0);

        template.sendBodyAndHeader("direct:signAllowed", COMPLEX_BODY,
                XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI, "classpath:" + TEST_COMPLEX_XSD);

        MockEndpoint.assertIsSatisfied(context);
    }

    @Test
    public void emptySchemaHeaderUsesConfiguredSchema() throws Exception {
        expectFailure();

        template.sendBodyAndHeader("direct:signAllowed", COMPLEX_BODY,
                XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI, "");

        MockEndpoint.assertIsSatisfied(context);
        assertCaught(SchemaValidationException.class);
    }

    @Test
    public void schemaHeaderWithUnsupportedSchemeIsRejected() throws Exception {
        expectFailure();

        template.sendBodyAndHeader("direct:signAllowed", SIMPLE_BODY,
                XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI, "ref:mySchema");

        MockEndpoint.assertIsSatisfied(context);
        Exception e = assertCaught(XmlSignatureException.class);
        assertTrue(e.getMessage().contains("scheme ref"), e.getMessage());
    }

    @Test
    public void schemaValidationExecutedIsFalseWithoutSchema() throws Exception {
        getMockEndpoint("mock:verified").expectedMessageCount(1);
        getMockEndpoint("mock:exception").expectedMessageCount(0);

        template.sendBodyAndHeader("direct:verifyWithoutSchema", SIMPLE_BODY,
                XmlSignatureConstants.HEADER_SCHEMA_RESOURCE_URI, "");

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(List.of(Boolean.FALSE), schemaValidationExecuted);
    }

    @Test
    public void schemaValidationExecutedIsTrueWithSchema() throws Exception {
        getMockEndpoint("mock:verified").expectedMessageCount(1);
        getMockEndpoint("mock:exception").expectedMessageCount(0);

        template.sendBody("direct:verifyWithSchema", SIMPLE_BODY);

        MockEndpoint.assertIsSatisfied(context);
        assertEquals(List.of(Boolean.TRUE), schemaValidationExecuted);
    }

    private void expectFailure() {
        getMockEndpoint("mock:signed").expectedMessageCount(0);
        getMockEndpoint("mock:exception").expectedMessageCount(1);
    }

    private Exception assertCaught(Class<? extends Exception> expected) {
        Exception e = getMockEndpoint("mock:exception").getExchanges().get(0)
                .getProperty(Exchange.EXCEPTION_CAUGHT, Exception.class);
        assertNotNull(e, "Expected exception " + expected.getName());
        assertEquals(expected, e.getClass(), () -> "Unexpected exception: " + e);
        return e;
    }
}
