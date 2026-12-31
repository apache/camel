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
package org.apache.camel.processor.validator;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.ValidationException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class ValidatorSimpleExpressionTest extends ContextTestSupport {

    @Test
    public void testValid() throws Exception {
        getMockEndpoint("mock:result").expectedBodiesReceived("an order");

        template.sendBody("direct:start", "an order");

        assertMockEndpointsSatisfied();
    }

    @Test
    public void testInvalid() throws Exception {
        getMockEndpoint("mock:result").expectedMessageCount(0);

        CamelExecutionException e
                = assertThrows(CamelExecutionException.class, () -> template.sendBody("direct:start", "something else"));
        assertInstanceOf(ValidationException.class, e.getCause());

        assertMockEndpointsSatisfied();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                validator().type("text:Order").withExpression(simple("${body} contains 'order'"));

                from("direct:start").inputTypeWithValidate("text:Order").to("mock:result");
            }
        };
    }
}
