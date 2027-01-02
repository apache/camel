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
package org.apache.camel.dsl.jbang.core.commands.test;

import java.nio.charset.StandardCharsets;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.SAXParserFactory;
import javax.xml.validation.SchemaFactory;

import org.citrusframework.Citrus;
import org.citrusframework.CitrusInstanceManager;
import org.citrusframework.TestCaseRunner;
import org.citrusframework.base.DefaultTestCaseRunner;
import org.citrusframework.context.TestContext;
import org.citrusframework.endpoint.direct.DirectEndpoint;
import org.citrusframework.exceptions.TestCaseFailedException;
import org.citrusframework.message.DefaultMessageQueue;
import org.citrusframework.message.MessageType;
import org.citrusframework.validation.context.xml.XmlMessageValidationContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.xml.xsd.SimpleXsdSchema;

import static org.citrusframework.actions.ReceiveMessageAction.Builder.receive;
import static org.citrusframework.actions.SendMessageAction.Builder.send;
import static org.citrusframework.validation.context.xml.XpathMessageValidationContext.Builder.xpath;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-29085: Citrus brings an old Xerces, which replaces the XML parser of the JDK in the whole launcher, and fails
 * there for the components that set the JAXP properties to restrict the access to external resources. It is left out,
 * and the XML validation of Citrus works with the parser of the JDK.
 */
class CitrusXmlValidationTest {

    private static final String ORDER = """
            <?xml version="1.0" encoding="UTF-8"?>
            <o:order xmlns:o="http://camel.apache.org/order" id="42">
              <!-- a comment -->
              <o:item>Camel &amp; Co</o:item>
              <o:note><![CDATA[as <fast> as possible]]></o:note>
            </o:order>
            """;

    private static final String SCHEMA = """
            <?xml version="1.0" encoding="UTF-8"?>
            <xs:schema xmlns:xs="http://www.w3.org/2001/XMLSchema" targetNamespace="http://camel.apache.org/order"
                       elementFormDefault="qualified">
              <xs:element name="order">
                <xs:complexType>
                  <xs:sequence>
                    <xs:element name="item" type="xs:string"/>
                    <xs:element name="note" type="xs:string"/>
                  </xs:sequence>
                  <xs:attribute name="id" type="xs:int"/>
                </xs:complexType>
              </xs:element>
            </xs:schema>
            """;

    private Citrus citrus;
    private TestContext context;
    private DirectEndpoint orders;

    @BeforeEach
    void setUp() throws Exception {
        citrus = CitrusInstanceManager.newInstance();
        context = citrus.getCitrusContext().createTestContext();

        SimpleXsdSchema schema = new SimpleXsdSchema(new ByteArrayResource(SCHEMA.getBytes(StandardCharsets.UTF_8)));
        schema.afterPropertiesSet();
        context.getReferenceResolver().bind("orderSchema", schema);

        orders = new DirectEndpoint();
        orders.getEndpointConfiguration().setQueue(new DefaultMessageQueue("orders"));
        orders.getEndpointConfiguration().setTimeout(5000);
    }

    @AfterEach
    void tearDown() {
        citrus.close();
    }

    @Test
    void theXmlParserIsTheOneOfTheJdk() {
        assertNull(getClass().getClassLoader().getResource("org/apache/xerces/jaxp/DocumentBuilderFactoryImpl.class"));
        assertEquals("java.xml", DocumentBuilderFactory.newInstance().getClass().getModule().getName());
        assertEquals("java.xml", SAXParserFactory.newInstance().getClass().getModule().getName());

        // what Hazelcast does
        assertDoesNotThrow(() -> {
            SchemaFactory factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        });
    }

    @Test
    void xmlIsCompared() {
        // another prefix, no comment, escaped instead of CDATA, and other white space: the same XML
        String same = """
                <order xmlns="http://camel.apache.org/order" id="42"><item>Camel &amp; Co</item>
                    <note>as &lt;fast&gt; as possible</note></order>
                """;
        receiveAndValidate(ORDER, same);
        receiveAndValidate(ORDER, same.replace("Camel &amp; Co", "@ignore@"));

        Exception e = assertThrows(TestCaseFailedException.class,
                () -> receiveAndValidate(ORDER, same.replace("42", "43")));
        assertTrue(e.getMessage().contains("42") && e.getMessage().contains("43"), e.getMessage());
    }

    @Test
    void xpathIsEvaluated() {
        TestCaseRunner runner = new DefaultTestCaseRunner(context);
        runner.run(send().endpoint(orders).message().type(MessageType.XML).body(ORDER));
        runner.run(receive().endpoint(orders).message().type(MessageType.XML)
                .validate(xpath()
                        .expression("/o:order/@id", "42")
                        .expression("/o:order/o:note", "as <fast> as possible")));

        runner.run(send().endpoint(orders).message().type(MessageType.XML).body(ORDER));
        assertThrows(TestCaseFailedException.class, () -> runner.run(receive().endpoint(orders).message()
                .type(MessageType.XML).validate(xpath().expression("/o:order/@id", "43"))));
    }

    @Test
    void xmlIsValidatedWithTheSchema() {
        receiveAndValidateSchema(ORDER);

        Exception e = assertThrows(TestCaseFailedException.class,
                () -> receiveAndValidateSchema(ORDER.replace("42", "forty-two")));
        assertTrue(e.getMessage().contains("forty-two"), e.getMessage());
    }

    private void receiveAndValidate(String body, String expected) {
        TestCaseRunner runner = new DefaultTestCaseRunner(context);
        runner.run(send().endpoint(orders).message().type(MessageType.XML).body(body));
        runner.run(receive().endpoint(orders).message().type(MessageType.XML).body(expected));
    }

    private void receiveAndValidateSchema(String body) {
        TestCaseRunner runner = new DefaultTestCaseRunner(context);
        runner.run(send().endpoint(orders).message().type(MessageType.XML).body(body));
        runner.run(receive().endpoint(orders).message().type(MessageType.XML)
                .validate(XmlMessageValidationContext.Builder.xml().schemaValidation(true).schema("orderSchema")));
    }
}
