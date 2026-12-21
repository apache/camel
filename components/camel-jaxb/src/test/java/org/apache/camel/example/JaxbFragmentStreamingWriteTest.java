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
package org.apache.camel.example;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.converter.jaxb.JaxbDataFormat;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.test.junit6.TestSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Writes one large XML file as a stream: the start tag, each element marshalled with fragment=true and appended, then
 * the end tag (the example in the Fragment section of jaxb-dataformat.adoc).
 */
public class JaxbFragmentStreamingWriteTest extends CamelTestSupport {

    private static final String NS = "http://www.camel.apache.org/jaxb/example/order/1";

    @TempDir
    Path testDirectory;

    @Test
    public void testWriteLargeXmlFile() throws Exception {
        template.sendBody("direct:export", "start");

        Path file = testDirectory.resolve("orders.xml");
        String xml = Files.readString(file);
        // only the XML declaration written with the start tag
        assertEquals(xml.indexOf("<?xml"), xml.lastIndexOf("<?xml"));

        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document doc = factory.newDocumentBuilder().parse(file.toFile());
        assertEquals("orders", doc.getDocumentElement().getLocalName());
        assertEquals(3, doc.getElementsByTagNameNS(NS, "order").getLength());
        assertTrue(xml.contains("order-3"));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                JaxbDataFormat jaxb = new JaxbDataFormat("org.apache.camel.example");
                jaxb.setFragment(true);

                String uri = TestSupport.fileUri(testDirectory, "?fileName=orders.xml");

                bindToRegistry("orderService", new OrderService());

                from("direct:export")
                        // the XML declaration and the start tag of the root element, in a new file
                        .setBody(constant("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<orders>\n"))
                        .to(uri + "&fileExist=Override")
                        // returns an Iterator of Order objects
                        .to("bean:orderService?method=findOrders")
                        // each order is marshalled on its own and appended to the file
                        .split(body()).streaming()
                            .marshal(jaxb)
                            .to(uri + "&fileExist=Append")
                        .end()
                        // the end tag of the root element
                        .setBody(constant("</orders>\n"))
                        .to(uri + "&fileExist=Append");
            }
        };
    }

    public static class OrderService {
        public Iterator<Order> findOrders() {
            List<Order> orders = new ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                Order order = new Order();
                order.setId("order-" + i);
                orders.add(order);
            }
            return orders.iterator();
        }
    }
}
