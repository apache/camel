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
package org.apache.camel.component.jcr;

import java.math.BigDecimal;

import javax.jcr.Node;
import javax.jcr.PropertyType;
import javax.jcr.Session;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.junit6.TestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

public class JcrProducerTest extends JcrRouteTestSupport {

    @Test
    public void testJcrProducer() throws Exception {
        Exchange exchange = createExchangeWithBody("<hello>world!</hello>");
        exchange.getIn().setHeader(JcrConstants.JCR_NODE_NAME, "node");
        exchange.getIn().setHeader("my.contents.property", exchange.getIn().getBody());
        Exchange out = template.send("direct:a", exchange);
        assertNotNull(out);
        String uuid = out.getMessage().getBody(String.class);
        Session session = openSession();
        try {
            Node node = session.getNodeByIdentifier(uuid);
            assertNotNull(node);
            assertEquals("/home/test/node", node.getPath());
            assertEquals("<hello>world!</hello>", node.getProperty("my.contents.property").getString());
        } finally {
            if (session != null && session.isLive()) {
                session.logout();
            }
        }
    }

    @Test
    public void testInsertKeepsHeaders() throws Exception {
        Exchange exchange = createExchangeWithBody("<hello>world!</hello>");
        exchange.getIn().setHeader(JcrConstants.JCR_NODE_NAME, "keepHeadersNode");
        exchange.getIn().setHeader("my.contents.property", exchange.getIn().getBody());
        exchange.getIn().setHeader("myHeader", "myValue");
        Exchange out = template.send("direct:a", exchange);
        assertNotNull(out);
        String uuid = out.getMessage().getBody(String.class);
        assertNotNull(uuid);
        assertEquals("myValue", out.getMessage().getHeader("myHeader"));
        assertEquals("<hello>world!</hello>", out.getMessage().getHeader("my.contents.property"));
        assertEquals("keepHeadersNode", out.getMessage().getHeader(JcrConstants.JCR_NODE_NAME));
        Session session = openSession();
        try {
            Node node = session.getNodeByIdentifier(uuid);
            assertEquals("/home/test/keepHeadersNode", node.getPath());
        } finally {
            if (session != null && session.isLive()) {
                session.logout();
            }
        }
    }

    @Test
    public void testNodeTypeIsSpecified() throws Exception {
        Exchange exchange = createExchangeWithBody("Test");
        exchange.getIn().removeHeader("testClass"); //there is no definition of such property in nt:resource
        exchange.getIn().setHeader(JcrConstants.JCR_NODE_NAME, "typedNode");
        exchange.getIn().setHeader(JcrConstants.JCR_NODE_TYPE, "nt:folder");
        Exchange out = template.send("direct:a", exchange);
        assertNotNull(out);
        String uuid = out.getMessage().getBody(String.class);
        Session session = openSession();
        try {
            Node node = session.getNodeByIdentifier(uuid);
            assertNotNull(node);
            assertEquals("/home/test/typedNode", node.getPath());
            assertEquals("nt:folder", node.getPrimaryNodeType().getName());
        } finally {
            if (session != null && session.isLive()) {
                session.logout();
            }
        }
    }

    @Test
    public void testNumericHeadersRoundTrip() throws Exception {
        long longValue = 9_007_199_254_740_993L;
        int intValue = -42;
        double doubleValue = -1.25;
        BigDecimal decimalValue = new BigDecimal("1234567890.123456789");
        Exchange insert = TestSupport.createExchangeWithBody(context, "ignored");
        insert.getIn().setHeader("longValue", longValue);
        insert.getIn().setHeader("intValue", intValue);
        insert.getIn().setHeader("doubleValue", doubleValue);
        insert.getIn().setHeader("decimalValue", decimalValue);
        Exchange inserted = template.send("direct:a", insert);
        assertNull(inserted.getException());
        String uuid = inserted.getMessage().getBody(String.class);
        assertNotNull(uuid);

        Session session = openSession();
        try {
            Node node = session.getNodeByIdentifier(uuid);
            assertEquals(PropertyType.LONG, node.getProperty("longValue").getType());
            assertEquals(longValue, node.getProperty("longValue").getLong());
            assertEquals(PropertyType.LONG, node.getProperty("intValue").getType());
            assertEquals((long) intValue, node.getProperty("intValue").getLong());
            assertEquals(PropertyType.DOUBLE, node.getProperty("doubleValue").getType());
            assertEquals(doubleValue, node.getProperty("doubleValue").getDouble());
            assertEquals(PropertyType.DECIMAL, node.getProperty("decimalValue").getType());
            assertEquals(0, decimalValue.compareTo(node.getProperty("decimalValue").getDecimal()));
        } finally {
            session.logout();
        }

        // Read using a fresh exchange so that the inserted headers cannot hide conversion failures.
        Exchange read = TestSupport.createExchangeWithBody(context, uuid);
        read.getIn().setHeader(JcrConstants.JCR_OPERATION, JcrConstants.JCR_GET_BY_ID);
        Exchange loaded = template.send("direct:a", read);
        assertNull(loaded.getException());
        assertEquals(longValue, loaded.getMessage().getHeader("longValue"));
        assertEquals((long) intValue, loaded.getMessage().getHeader("intValue"));
        assertEquals(doubleValue, loaded.getMessage().getHeader("doubleValue"));
        BigDecimal loadedDecimal = assertInstanceOf(BigDecimal.class, loaded.getMessage().getHeader("decimalValue"));
        assertEquals(0, decimalValue.compareTo(loadedDecimal));
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // START SNIPPET: jcr-create-node
                context.setUseBreadcrumb(false);

                from("direct:a")
                        .to("jcr://user:pass@repository/home/test");
                // END SNIPPET: jcr-create-node
            }
        };
    }

}
