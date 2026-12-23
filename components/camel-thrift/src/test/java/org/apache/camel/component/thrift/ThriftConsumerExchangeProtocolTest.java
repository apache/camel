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

import org.apache.camel.Processor;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.thrift.generated.Calculator;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.thrift.protocol.TBinaryProtocol;
import org.apache.thrift.protocol.TCompactProtocol;
import org.apache.thrift.protocol.TJSONProtocol;
import org.apache.thrift.protocol.TProtocol;
import org.apache.thrift.transport.TSocket;
import org.apache.thrift.transport.TTransport;
import org.apache.thrift.transport.layered.TFramedTransport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The consumer reads the calls with the protocol of the exchangeProtocol option.
 */
public class ThriftConsumerExchangeProtocolTest extends CamelTestSupport {

    private static final String SERVICE = "org.apache.camel.component.thrift.generated.Calculator";
    private static final int NUM1 = 12;
    private static final int NUM2 = 13;
    private static final Processor ADD = exchange -> {
        List<?> args = exchange.getIn().getBody(List.class);
        exchange.getMessage().setBody((Integer) args.get(0) + (Integer) args.get(1));
    };

    @Test
    public void testJsonConsumer() throws Exception {
        assertAdd("json", ThriftExchangeProtocol.JSON);
    }

    @Test
    public void testCompactConsumer() throws Exception {
        assertAdd("compact", ThriftExchangeProtocol.COMPACT);
    }

    @Test
    public void testBinaryConsumer() throws Exception {
        assertAdd("binary", ThriftExchangeProtocol.BINARY);
    }

    @Test
    public void testSimpleJsonConsumerReadsBinary() throws Exception {
        // TSimpleJSONProtocol cannot read: the consumer uses BINARY
        assertAdd("sjson", ThriftExchangeProtocol.BINARY);
    }

    @Test
    public void testJsonProducerToJsonConsumer() throws Exception {
        int port = ((ThriftConsumer) context.getRoute("json").getConsumer()).getLocalPort();
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:json-producer")
                        .to("thrift://localhost:" + port + "/" + SERVICE + "?method=add&exchangeProtocol=JSON");
            }
        });

        Object reply = template.requestBody("direct:json-producer", List.of(NUM1, NUM2));
        assertEquals(NUM1 + NUM2, reply);
    }

    private void assertAdd(String routeId, ThriftExchangeProtocol clientProtocol) throws Exception {
        int port = ((ThriftConsumer) context.getRoute(routeId).getConsumer()).getLocalPort();
        TTransport transport = new TSocket("localhost", port);
        transport.open();
        try {
            TFramedTransport framed = new TFramedTransport(transport);
            TProtocol protocol = switch (clientProtocol) {
                case JSON -> new TJSONProtocol(framed);
                case COMPACT -> new TCompactProtocol(framed);
                default -> new TBinaryProtocol(framed);
            };
            Calculator.Client client = new Calculator.Client(protocol);
            assertEquals(NUM1 + NUM2, client.add(NUM1, NUM2));
        } finally {
            transport.close();
        }
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("thrift://localhost:0/" + SERVICE + "?exchangeProtocol=JSON").routeId("json").process(ADD);
                from("thrift://localhost:0/" + SERVICE + "?exchangeProtocol=COMPACT").routeId("compact").process(ADD);
                from("thrift://localhost:0/" + SERVICE + "?exchangeProtocol=BINARY").routeId("binary").process(ADD);
                from("thrift://localhost:0/" + SERVICE + "?exchangeProtocol=SJSON").routeId("sjson").process(ADD);
            }
        };
    }
}
