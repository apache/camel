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
package org.apache.camel.converter.stream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import javax.xml.transform.stream.StreamSource;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.util.xml.SourceCache;
import org.apache.camel.util.xml.StreamSourceCache;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class StreamSourceCacheTest extends ContextTestSupport {

    @Test
    public void testStreamSourceCache() throws Exception {
        Exchange exchange = new DefaultExchange(context);

        StreamSource source = context.getTypeConverter().convertTo(StreamSource.class, "<foo>bar</foo>");
        StreamSourceCache cache = new StreamSourceCache(source, exchange);

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        cache.writeTo(bos);
        String s = context.getTypeConverter().convertTo(String.class, bos);
        assertEquals("<foo>bar</foo>", s);
    }

    @Test
    public void testStreamSourceCacheIsEmpty() throws Exception {
        Exchange exchange = new DefaultExchange(context);

        StreamSource source = context.getTypeConverter().convertTo(StreamSource.class, "");
        StreamSourceCache cache = new StreamSourceCache(source, exchange);
        Assertions.assertTrue(cache.isEmpty());

        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        cache.writeTo(bos);
        String s = context.getTypeConverter().convertTo(String.class, bos);
        assertEquals("", s);

        source = context.getTypeConverter().convertTo(StreamSource.class, "<foo>bar</foo>");
        cache = new StreamSourceCache(source, exchange);
        Assertions.assertFalse(cache.isEmpty());

        bos = new ByteArrayOutputStream();
        cache.writeTo(bos);
        s = context.getTypeConverter().convertTo(String.class, bos);
        assertEquals("<foo>bar</foo>", s);
    }

    @Test
    public void testCopyKeepsTheIdentifiers() throws Exception {
        Exchange exchange = new DefaultExchange(context);

        StreamSource source = new StreamSource(
                new ByteArrayInputStream("<foo>bar</foo>".getBytes(StandardCharsets.UTF_8)), "urn:orders:123");
        StreamSourceCache cache = new StreamSourceCache(source, exchange);
        cache.setPublicId("-//Orders//EN");
        StreamSourceCache copy = (StreamSourceCache) cache.copy(exchange);

        assertEquals("urn:orders:123", copy.getSystemId());
        assertEquals("-//Orders//EN", copy.getPublicId());
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        copy.writeTo(bos);
        assertEquals("<foo>bar</foo>", context.getTypeConverter().convertTo(String.class, bos));
    }

    @Test
    public void testSourceCacheCopyKeepsTheIdentifiers() throws Exception {
        SourceCache cache = new SourceCache("<foo>bar</foo>");
        cache.setSystemId("urn:orders:123");
        cache.setPublicId("-//Orders//EN");
        SourceCache copy = (SourceCache) cache.copy(new DefaultExchange(context));

        assertEquals("urn:orders:123", copy.getSystemId());
        assertEquals("-//Orders//EN", copy.getPublicId());
        assertEquals("<foo>bar</foo>", copy.getText());
    }

}
