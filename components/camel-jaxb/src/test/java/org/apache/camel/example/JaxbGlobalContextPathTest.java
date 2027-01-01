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

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.converter.jaxb.JaxbDataFormat;
import org.apache.camel.foo.bar.PersonType;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@code jaxb()} and {@code jaxb(boolean)} methods of the Java DSL set no contextPath, and are for a contextPath
 * that is configured globally, such as with {@code camel.dataformat.jaxb.contextPath}.
 */
class JaxbGlobalContextPathTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        // Camel Main sets the camel.dataformat.jaxb.* properties on this instance
        ((JaxbDataFormat) context.resolveDataFormat("jaxb")).setContextPath("org.apache.camel.example");
        return context;
    }

    @Test
    void unmarshalUsesGlobalContextPath() {
        Object body = template.requestBody("direct:unmarshal", "<purchaseOrder name=\"Beer\" price=\"2.5\" amount=\"23.0\"/>");

        assertEquals(order(), body);
    }

    @Test
    void marshalUsesGlobalContextPath() {
        // without a JAXBContext that knows the class, prettyPrint=false is ignored
        String xml = template.requestBody("direct:marshal", order(), String.class);

        assertTrue(xml.contains("name=\"Beer\""), xml);
        assertFalse(xml.contains("\n"), xml);
    }

    @Test
    void contextPathOfRouteWinsOverGlobalContextPath() {
        // the global contextPath does not know this class
        Object body = template.requestBody("direct:override", "<Person><firstName>Willem</firstName></Person>");

        assertEquals("Willem", assertInstanceOf(PersonType.class, body).getFirstName());
    }

    private static PurchaseOrder order() {
        PurchaseOrder order = new PurchaseOrder();
        order.setName("Beer");
        order.setAmount(23);
        order.setPrice(2.5);
        return order;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:unmarshal").unmarshal().jaxb();
                from("direct:marshal").marshal().jaxb(false);
                from("direct:override").unmarshal().jaxb("org.apache.camel.foo.bar");
            }
        };
    }
}
