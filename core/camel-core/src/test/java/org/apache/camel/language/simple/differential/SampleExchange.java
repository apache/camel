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
package org.apache.camel.language.simple.differential;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.support.DefaultExchange;

/**
 * The exchanges every input is evaluated on. A new instance is built for each evaluation, as evaluation may change it.
 */
enum SampleExchange {

    STANDARD {
        @Override
        void populate(Exchange exchange) {
            Message in = exchange.getIn();
            in.setHeader("foo", "abc");
            in.setHeader("bar", 123);
            in.setBody("<hello id='m123'>world!</hello>");
            exchange.setProperty("foobar", "cba");
            exchange.setVariable("cheese", "gauda");
        }
    },
    EMPTY {
        @Override
        void populate(Exchange exchange) {
            exchange.getIn().setBody(null);
        }
    },
    LIST {
        @Override
        void populate(Exchange exchange) {
            Message in = exchange.getIn();
            in.setBody(new ArrayList<>(List.of("a", "b", "c")));
            in.setHeader("date", new Date(1_700_000_000_000L));
            in.setHeader("long", 42L);
            in.setHeader("flag", Boolean.TRUE);
            in.setHeader("big", new BigDecimal("12345.6789"));
            in.setHeader("empty", "");
            in.setHeader("map", new LinkedHashMap<>(Map.of("key", "value")));
            in.setHeader("array", new String[] { "x", "y" });
        }
    },
    MAP {
        @Override
        void populate(Exchange exchange) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("name", "Camel");
            body.put("id", 42);
            body.put("tags", new ArrayList<>(List.of("x", "y")));
            exchange.getIn().setBody(body);
            // something for the keys in brackets to find
            exchange.getIn().setHeader(".order", order());
            exchange.getIn().setHeader("order", order());
            exchange.setVariable("order", order());
            exchange.setProperty("order", order());
        }
    },
    POJO {
        @Override
        void populate(Exchange exchange) {
            exchange.getIn().setBody(new Person());
            exchange.setException(new IllegalStateException("boom"));
        }
    },
    JSON {
        @Override
        void populate(Exchange exchange) {
            exchange.getIn().setBody("{\"id\": 123, \"name\": \"scott\", \"tags\": [\"a\",\"b\"]}");
            exchange.getIn().setHeader("number", "0012");
        }
    };

    abstract void populate(Exchange exchange);

    private static Map<String, Object> order() {
        Map<String, Object> order = new LinkedHashMap<>();
        order.put("id", 42);
        order.put("lines", new ArrayList<>(List.of("x", "y")));
        return order;
    }

    Exchange create(CamelContext context) {
        Exchange exchange = new DefaultExchange(context);
        populate(exchange);
        return exchange;
    }

    public static class Person {
        private final Address address = new Address();

        public String getName() {
            return "Claus";
        }

        public int getAge() {
            return 44;
        }

        public Address getAddress() {
            return address;
        }

        @Override
        public String toString() {
            return "Person[Claus]";
        }
    }

    public static class Address {
        private final List<String> lines = new ArrayList<>(List.of("line1", "line2"));

        public String getStreet() {
            return "Main Street";
        }

        public String getZip() {
            return "2200";
        }

        public List<String> getLines() {
            return lines;
        }

        @Override
        public String toString() {
            return "Address[2200]";
        }
    }
}
