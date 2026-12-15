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
package org.apache.camel.dsl.xml.io;

import org.apache.camel.NamedNode;
import org.apache.camel.Processor;
import org.apache.camel.Route;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.model.TransactedDefinition;
import org.apache.camel.spi.Policy;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.ResourceHelper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * CAMEL-27580: the transacted of a route configuration loaded from XML wraps the routes it applies to.
 */
public class XmlRouteConfigurationTransactedTest {

    @Test
    public void testTransacted() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.getRegistry().bind("myPolicy", new Policy() {
                @Override
                public void beforeWrap(Route route, NamedNode definition) {
                    // noop
                }

                @Override
                public Processor wrap(Route route, Processor processor) {
                    return exchange -> {
                        exchange.getMessage().setHeader("policy", "myPolicy");
                        processor.process(exchange);
                    };
                }
            });
            PluginHelper.getRoutesLoader(context).loadRoutes(
                    ResourceHelper.fromString("configurations.xml", """
                            <routeConfigurations xmlns="http://camel.apache.org/schema/xml-io">
                              <routeConfiguration id="myconfig">
                                <transacted ref="myPolicy"/>
                              </routeConfiguration>
                            </routeConfigurations>
                            """),
                    ResourceHelper.fromString("routes.xml", """
                            <routes xmlns="http://camel.apache.org/schema/xml-io">
                              <route id="a" routeConfigurationId="myconfig">
                                <from uri="direct:a"/>
                                <to uri="mock:a"/>
                              </route>
                            </routes>
                            """));
            context.start();

            MockEndpoint mock = context.getEndpoint("mock:a", MockEndpoint.class);
            mock.expectedHeaderReceived("policy", "myPolicy");

            context.createProducerTemplate().sendBody("direct:a", "Hello World");

            MockEndpoint.assertIsSatisfied(context);

            // the steps of the route are inside the transacted, as for a route with its own transacted
            TransactedDefinition tx = assertInstanceOf(TransactedDefinition.class,
                    context.getRouteDefinition("a").getOutputs().get(0));
            assertEquals("myPolicy", tx.getRef());
            assertEquals(1, tx.getOutputs().size());
        }
    }
}
