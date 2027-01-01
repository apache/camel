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
package org.apache.camel.processor.aggregate.cassandra;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.List;

import org.apache.camel.Exchange;
import org.apache.camel.RuntimeExchangeException;
import org.apache.camel.processor.aggregate.GroupedBodyAggregationStrategy;
import org.apache.camel.processor.aggregate.GroupedExchangeAggregationStrategy;
import org.apache.camel.processor.aggregate.StringAggregationStrategy;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.malicious.example.Employee;

public class CassandraCamelCodecTest extends CamelTestSupport {

    CassandraCamelCodec codec;

    @BeforeEach
    void setupTest() {
        codec = new CassandraCamelCodec();
    }

    @Test
    public void shouldFailWithRejected() throws IOException {
        Employee emp = new Employee("Mickey", "Mouse");

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ObjectOutputStream oos = new ObjectOutputStream(baos);

        oos.writeObject(emp);

        oos.flush();
        oos.close();

        InputStream is = new ByteArrayInputStream(baos.toByteArray());
        InvalidClassException thrown = Assertions.assertThrows(InvalidClassException.class, () -> {
            codec.unmarshallExchange(context, ByteBuffer.wrap(is.readAllBytes()), "java.**;org.apache.camel.**;!*");
        });

        Assertions.assertEquals("filter status: REJECTED", thrown.getMessage());
    }

    @Test
    public void shouldKeepGroupedBodies() throws Exception {
        GroupedBodyAggregationStrategy strategy = new GroupedBodyAggregationStrategy();

        Exchange group = null;
        for (String body : List.of("m1", "m2", "m3")) {
            group = storeAndLoad(strategy.aggregate(group, exchange(body)));
        }
        strategy.onCompletion(group);

        Assertions.assertEquals(List.of("m1", "m2", "m3"), group.getMessage().getBody());
    }

    @Test
    public void shouldKeepGroupedText() throws Exception {
        StringAggregationStrategy strategy = new StringAggregationStrategy().delimiter(",");

        Exchange group = null;
        for (String body : List.of("m1", "m2", "m3")) {
            group = storeAndLoad(strategy.aggregate(group, exchange(body)));
        }
        strategy.onCompletion(group);

        Assertions.assertEquals("m1,m2,m3", group.getMessage().getBody());
    }

    @Test
    public void shouldFailWithGroupedExchanges() {
        Exchange group = new GroupedExchangeAggregationStrategy().aggregate(null, exchange("m1"));

        RuntimeExchangeException thrown = Assertions.assertThrows(RuntimeExchangeException.class,
                () -> codec.marshallExchange(group, true));

        Assertions.assertTrue(thrown.getMessage().contains("DefaultExchange that cannot be serialized"),
                thrown.getMessage());
    }

    private Exchange exchange(String body) {
        Exchange exchange = new DefaultExchange(context);
        exchange.getMessage().setBody(body);
        return exchange;
    }

    private Exchange storeAndLoad(Exchange exchange) throws Exception {
        return codec.unmarshallExchange(context, codec.marshallExchange(exchange, false),
                "java.**;org.apache.camel.**;!*");
    }
}
