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

import org.apache.camel.Message;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A value loaded from a resource is converted in the same way as a value written in the option.
 */
public class OnceResourceTypeTest extends CamelTestSupport {

    @Test
    public void testResourceValuesAreConverted() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedMessageCount(1);

        MockEndpoint.assertIsSatisfied(context);

        Message msg = mock.getReceivedExchanges().get(0).getMessage();
        assertEquals(Integer.valueOf(456), msg.getBody());
        assertEquals(Integer.valueOf(123), msg.getHeader("inline"));
        assertEquals(Integer.valueOf(456), msg.getHeader("price"));
        assertEquals(Long.valueOf(9876543210L), msg.getHeader("big"));
        assertEquals(Boolean.TRUE, msg.getHeader("flag"));
        assertEquals("1,jack\n2,moe", msg.getHeader("text"));
        assertEquals(Integer.valueOf(456), mock.getReceivedExchanges().get(0).getVariable("price"));
        assertEquals(Integer.valueOf(456), mock.getReceivedExchanges().get(0).getProperty("price"));
        // a line break or spaces around a number or boolean in a resource do not matter
        assertEquals(Integer.valueOf(123), msg.getHeader("numberNewline"));
        assertEquals(Integer.valueOf(789), msg.getHeader("numberSpaces"));
        assertEquals(Boolean.TRUE, msg.getHeader("flagNewline"));
        // any other text from a resource is kept as is, line break included
        assertEquals("hello\n", msg.getHeader("textNewline"));
    }

    @Override
    protected RoutesBuilder createRouteBuilder() throws Exception {
        return new RouteBuilder() {
            @Override
            public void configure() throws Exception {
                from("once:tick?delay=-1&body=classpath:price.txt&header.inline=123&header.price=classpath:price.txt"
                     + "&header.big=classpath:big-number.txt&header.flag=classpath:flag.txt"
                     + "&header.text=file:src/test/resources/data.csv&variable.price=classpath:price.txt"
                     + "&exchangeProperty.price=classpath:price.txt"
                     + "&header.numberNewline=classpath:number-newline.txt&header.numberSpaces=classpath:number-spaces.txt"
                     + "&header.flagNewline=classpath:flag-newline.txt&header.textNewline=classpath:text-newline.txt")
                        .to("mock:result");
            }
        };
    }
}
