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
package org.apache.camel.component.stax;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.spi.Registry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * A #bean ContentHandler is looked up per message: a prototype-scoped bean gives a new handler per message, and a
 * singleton bean is shared by all messages.
 */
public class StAXComponentPrototypeRefTest extends CamelTestSupport {

    private static final String XML = "<records><record/><record/></records>";

    private final CountingHandler singleton = new CountingHandler();

    @Override
    protected void bindToRegistry(Registry registry) {
        registry.bindAsPrototype("myPrototypeHandler", CountingHandler.class, CountingHandler::new);
        registry.bind("mySingletonHandler", singleton);
    }

    @Override
    public RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:prototype").to("stax:#myPrototypeHandler");
                from("direct:singleton").to("stax:#mySingletonHandler");
            }
        };
    }

    @Test
    public void testPrototypeBeanIsNewHandlerPerMessage() {
        CountingHandler first = template.requestBody("direct:prototype", XML, CountingHandler.class);
        CountingHandler second = template.requestBody("direct:prototype", XML, CountingHandler.class);

        assertNotSame(first, second);
        assertEquals(3, first.getNumber());
        assertEquals(3, second.getNumber());
    }

    @Test
    public void testSingletonBeanIsSharedByAllMessages() {
        CountingHandler first = template.requestBody("direct:singleton", XML, CountingHandler.class);
        CountingHandler second = template.requestBody("direct:singleton", XML, CountingHandler.class);

        assertSame(singleton, first);
        assertSame(singleton, second);
        assertEquals(6, singleton.getNumber());
    }
}
