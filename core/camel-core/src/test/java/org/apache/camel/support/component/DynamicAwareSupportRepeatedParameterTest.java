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
package org.apache.camel.support.component;

import java.util.List;
import java.util.Map;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.URISupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A query parameter that is repeated in the uri (p1=foo&p1=bar) is kept as a list of values in the lenient properties,
 * so the query can be built again with the parameter repeated.
 */
public class DynamicAwareSupportRepeatedParameterTest extends ContextTestSupport {

    private static final String URI = "log:foo?level=WARN&p1=foo&p1=RAW(b&r)&p2=baz";

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testSendDynamicAwareLenientProperties() throws Exception {
        MySendDynamicAware aware = new MySendDynamicAware();
        aware.setCamelContext(context);
        aware.setScheme("log");
        aware.init();

        Exchange exchange = new DefaultExchange(context);
        assertLenientProperties(aware.endpointLenientProperties(exchange, URI));
        assertFalse(aware.endpointProperties(exchange, URI).containsKey("p1"));
    }

    @Test
    public void testPollDynamicAwareLenientProperties() throws Exception {
        MyPollDynamicAware aware = new MyPollDynamicAware();
        aware.setCamelContext(context);
        aware.setScheme("log");
        aware.init();

        Exchange exchange = new DefaultExchange(context);
        assertLenientProperties(aware.endpointLenientProperties(exchange, URI));
        assertFalse(aware.endpointProperties(exchange, URI).containsKey("p1"));
    }

    private static void assertLenientProperties(Map<String, Object> lenient) {
        assertEquals(2, lenient.size());
        assertEquals(List.of("foo", "b&r"), lenient.get("p1"));
        assertEquals("baz", lenient.get("p2"));
        assertEquals("p1=foo&p1=b%26r&p2=baz", URISupport.createQueryString(lenient));
    }

    private static class MySendDynamicAware extends SendDynamicAwareSupport {

        @Override
        public boolean isLenientProperties() {
            return true;
        }

        @Override
        public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) {
            return null;
        }

        @Override
        public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) {
            return null;
        }

        @Override
        public Processor createPreProcessor(Exchange exchange, DynamicAwareEntry entry) {
            return null;
        }

        @Override
        public Processor createPostProcessor(Exchange exchange, DynamicAwareEntry entry) {
            return null;
        }
    }

    private static class MyPollDynamicAware extends PollDynamicAwareSupport {

        @Override
        public boolean isLenientProperties() {
            return true;
        }

        @Override
        public DynamicAwareEntry prepare(Exchange exchange, String uri, String originalUri) {
            return null;
        }

        @Override
        public String resolveStaticUri(Exchange exchange, DynamicAwareEntry entry) {
            return null;
        }
    }
}
