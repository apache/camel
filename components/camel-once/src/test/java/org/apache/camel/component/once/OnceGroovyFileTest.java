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
package org.apache.camel.component.once;

import java.util.concurrent.TimeUnit;

import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

public class OnceGroovyFileTest extends CamelTestSupport {

    @Override
    public boolean isUseAdviceWith() {
        // defer the start of the context, so the mock expectations are set before the route fires
        return true;
    }

    @Test
    public void testOnce() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived(369);

        // the route fires once at once when the context starts: start it only now that the expectations are set
        context.start();

        // the first evaluation of a groovy script is slow on a loaded machine
        MockEndpoint.assertIsSatisfied(context, 30, TimeUnit.SECONDS);
    }

    @Override
    protected RoutesBuilder createRouteBuilder() throws Exception {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                from("once:tick?delay=-1&body=language:groovy:file:src/test/resources/calc.groovy&variable.amount=123")
                        .to("mock:result");
            }
        };
    }
}
