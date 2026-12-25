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
package org.apache.camel.component.dfdl;

import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import org.apache.camel.CamelContext;
import org.apache.camel.dataformat.dfdl.DfdlDataFormat;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The selection of the root element with rootElement and rootNamespace, and the errors of a schema that cannot be
 * loaded.
 */
public class DfdlSchemaTest {

    private static final String NS = "http://example.com/roots";

    @Test
    public void testFirstGlobalElementByDefault() throws Exception {
        assertEquals("{}first", parse("dfdl:roots.dfdl.xsd"));
    }

    @Test
    public void testRootElementInNoNamespace() throws Exception {
        assertEquals("{}second", parse("dfdl:roots.dfdl.xsd?rootElement=second"));
    }

    @Test
    public void testRootElementAloneInfersNamespace() throws Exception {
        assertEquals("{" + NS + "}second", parse("dfdl:roots-ns.dfdl.xsd?rootElement=second"));
    }

    @Test
    public void testRootElementAndNamespace() throws Exception {
        assertEquals("{" + NS + "}second", parse("dfdl:roots-ns.dfdl.xsd?rootElement=second&rootNamespace=" + NS));
    }

    @Test
    public void testDataFormatRootElementAlone() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            DfdlDataFormat dataFormat = new DfdlDataFormat();
            dataFormat.setCamelContext(context);
            dataFormat.setSchemaUri("roots.dfdl.xsd");
            dataFormat.setRootElement("second");
            dataFormat.init();
            Object answer = dataFormat.unmarshal(new DefaultExchange(context),
                    new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)));
            assertEquals("{}second", rootName((Document) answer));
        }
    }

    @Test
    public void testMissingSchema() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            Exception e = assertThrows(Exception.class, () -> context.getEndpoint("dfdl:missing.dfdl.xsd"));
            FileNotFoundException cause = ObjectHelper.getException(FileNotFoundException.class, e);
            assertNotNull(cause, "Expected a FileNotFoundException, was: " + e);
            assertTrue(cause.getMessage().contains("missing.dfdl.xsd"), cause.getMessage());
        }
    }

    @Test
    public void testDataFormatMissingSchema() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            DfdlDataFormat dataFormat = new DfdlDataFormat();
            dataFormat.setCamelContext(context);
            dataFormat.setSchemaUri("file:target/missing.dfdl.xsd");
            Exception e = assertThrows(Exception.class, dataFormat::init);
            FileNotFoundException cause = ObjectHelper.getException(FileNotFoundException.class, e);
            assertNotNull(cause, "Expected a FileNotFoundException, was: " + e);
            assertTrue(cause.getMessage().contains("missing.dfdl.xsd"), cause.getMessage());
        }
    }

    @Test
    public void testSchemaWithoutUrl() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("mySchema", "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\"/>");
            context.start();
            Exception e = assertThrows(Exception.class, () -> context.getEndpoint("dfdl:ref:mySchema"));
            IOException cause = ObjectHelper.getException(IOException.class, e);
            assertNotNull(cause, "Expected an IOException, was: " + e);
            assertTrue(cause.getMessage().contains("ref:mySchema"), cause.getMessage());
            assertTrue(cause.getMessage().contains("not supported"), cause.getMessage());
        }
    }

    private static String parse(String uri) throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.start();
            Document document = context.createProducerTemplate().requestBody(uri, "hello", Document.class);
            return rootName(document);
        }
    }

    private static String rootName(Document document) {
        Element root = document.getDocumentElement();
        String name = root.getLocalName() != null ? root.getLocalName() : root.getNodeName();
        String ns = root.getNamespaceURI() != null ? root.getNamespaceURI() : "";
        return "{" + ns + "}" + name;
    }
}
