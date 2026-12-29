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
package org.apache.camel.processor.jpa;

import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.examples.Customer;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The polling consumer does not evaluate the parameters option, so a dynamic pollEnrich must give it the value that is
 * computed from the message, and not the text of the expression in the route (CAMEL-28884).
 */
public class JpaPollEnrichParametersTest {

    // the text of the expression in the route, and a value that would change if it was evaluated as an expression
    private static final String EXPRESSION = "${header.name}";
    private static final String BODY_EXPRESSION = "${body}";
    private static final String SPECIAL_NAME = "Tom & Jerry+Co";

    private DefaultCamelContext camelContext;
    private ProducerTemplate template;

    @Test
    public void testValueFromTheMessage() {
        assertEquals("Willem", pollByName("Willem"));
        assertEquals("Claus", pollByName("Claus"));
    }

    @Test
    public void testValueFromTheMessageIsNotEvaluated() {
        // the value comes from the message, so it is data and never an expression
        assertEquals(BODY_EXPRESSION, pollByName(BODY_EXPRESSION));
    }

    @Test
    public void testRawValueFromTheMessageIsKept() {
        // without RAW, the & ends the value and the + is decoded to a space
        assertEquals(SPECIAL_NAME, template.requestBodyAndHeader("direct:byRawName", "Hi", "name", SPECIAL_NAME, Customer.class)
                .getName());
    }

    private String pollByName(String name) {
        return template.requestBodyAndHeader("direct:byName", "Hi", "name", name, Customer.class).getName();
    }

    @BeforeEach
    public void setUp() throws Exception {
        camelContext = new DefaultCamelContext();
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:byName")
                        .pollEnrich().simple("jpa://" + Customer.class.getName()
                                             + "?namedQuery=findAllCustomersWithName&parameters.custName=" + EXPRESSION)
                        .timeout(10000);
                from("direct:byRawName")
                        .pollEnrich().simple("jpa://" + Customer.class.getName()
                                             + "?namedQuery=findAllCustomersWithName&parameters.custName=RAW(" + EXPRESSION
                                             + ")")
                        .timeout(10000);

                from("direct:addCustomer")
                        .to("jpa://" + Customer.class.getName());
                from("direct:deleteCustomers")
                        .to("jpa://" + Customer.class.getName() + "?query=delete from " + Customer.class.getName());
            }
        });
        camelContext.start();
        template = camelContext.createProducerTemplate();

        template.sendBody("direct:deleteCustomers", "");
        addCustomer("Willem");
        addCustomer("Claus");
        addCustomer(EXPRESSION);
        addCustomer(BODY_EXPRESSION);
        addCustomer(SPECIAL_NAME);
    }

    private void addCustomer(String name) {
        Customer customer = new Customer();
        customer.setName(name);
        template.sendBody("direct:addCustomer", customer);
    }

    @AfterEach
    public void tearDown() {
        camelContext.stop();
    }
}
