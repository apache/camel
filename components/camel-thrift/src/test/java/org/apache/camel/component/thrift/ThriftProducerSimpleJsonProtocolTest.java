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
package org.apache.camel.component.thrift;

import java.util.List;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * TSimpleJSONProtocol (exchangeProtocol SJSON) can only write: the producer fails the calls of a method with a reply
 * before it sends them, and makes the calls of a oneway method.
 */
public class ThriftProducerSimpleJsonProtocolTest extends ThriftProducerBaseTest {

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void testCallWithReplyFailsFast(boolean synchronous) {
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.requestBody("direct:add-" + synchronous, List.of(THRIFT_TEST_NUM1, THRIFT_TEST_NUM2)));

        assertInstanceOf(IllegalStateException.class, e.getCause());
        assertEquals("exchangeProtocol SJSON cannot read replies, and the method add of Calculator has a reply:"
                     + " use SJSON only for oneway methods",
                e.getCause().getMessage());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    public void testOnewayCallIsMade(boolean synchronous) {
        assertDoesNotThrow(() -> template.requestBody("direct:zip-" + synchronous, (Object) null));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                for (boolean synchronous : new boolean[] { true, false }) {
                    for (String method : new String[] { "add", "zip" }) {
                        from("direct:" + method + "-" + synchronous)
                                .to("thrift://localhost:" + thriftTestPort
                                    + "/org.apache.camel.component.thrift.generated.Calculator?method=" + method
                                    + "&exchangeProtocol=SJSON&synchronous=" + synchronous);
                    }
                }
            }
        };
    }
}
