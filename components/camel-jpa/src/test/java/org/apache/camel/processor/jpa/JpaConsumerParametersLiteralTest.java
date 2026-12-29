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
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.examples.Customer;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The producer evaluates the String values of the parameters option as Simple expressions, but a consumer has no
 * message to evaluate them with, so it must use them as they are.
 */
public class JpaConsumerParametersLiteralTest {

    // a value that would change if it was evaluated as a Simple expression
    private static final String NAME = "${body}";
    private static final String URI = "jpa://" + Customer.class.getName()
                                      + "?namedQuery=findAllCustomersWithName&consumeDelete=false&parameters.custName=" + NAME;

    private DefaultCamelContext camelContext;
    private ProducerTemplate template;

    @Test
    public void testConsumer() throws Exception {
        MockEndpoint mock = camelContext.getEndpoint("mock:result", MockEndpoint.class);
        mock.expectedMinimumMessageCount(1);

        camelContext.getRouteController().startRoute("consumer");

        mock.assertIsSatisfied();
        assertEquals(NAME, mock.getExchanges().get(0).getMessage().getBody(Customer.class).getName());
    }

    @Test
    public void testPollingConsumer() {
        Customer customer = camelContext.createConsumerTemplate().receiveBody(URI, 10000, Customer.class);

        assertEquals(NAME, customer.getName());
    }

    @BeforeEach
    public void setUp() throws Exception {
        camelContext = new DefaultCamelContext();
        camelContext.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(URI).routeId("consumer").autoStartup(false)
                        .to("mock:result");

                from("direct:addCustomer")
                        .to("jpa://" + Customer.class.getName());
                from("direct:deleteCustomers")
                        .to("jpa://" + Customer.class.getName() + "?query=delete from " + Customer.class.getName());
            }
        });
        camelContext.start();
        template = camelContext.createProducerTemplate();

        template.sendBody("direct:deleteCustomers", "");
        for (String name : new String[] { "Willem", NAME }) {
            Customer customer = new Customer();
            customer.setName(name);
            template.sendBody("direct:addCustomer", customer);
        }
    }

    @AfterEach
    public void tearDown() {
        camelContext.stop();
    }
}
