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
package org.apache.camel.dataformat.rss;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.feed.synd.SyndFeedImpl;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class RssDataFormatEncodingTest extends CamelTestSupport {

    @Test
    void marshalUsesTheEncodingOfTheFeed() throws Exception {
        SyndFeed feed = feedWithTitle("Caf\u00e9");
        feed.setEncoding("ISO-8859-1");

        String xml = new String(marshal(feed), StandardCharsets.ISO_8859_1);

        assertTrue(xml.contains("encoding=\"ISO-8859-1\""), xml);
        assertTrue(xml.contains("Caf\u00e9"), xml);
    }

    @Test
    void marshalUsesUtf8WhenTheFeedHasNoEncoding() throws Exception {
        String xml = new String(marshal(feedWithTitle("Caf\u00e9")), StandardCharsets.UTF_8);

        assertTrue(xml.contains("Caf\u00e9"), xml);
    }

    private static SyndFeed feedWithTitle(String title) {
        SyndFeed feed = new SyndFeedImpl();
        feed.setFeedType("rss_2.0");
        feed.setTitle(title);
        feed.setLink("http://example.com");
        feed.setDescription("A feed");
        return feed;
    }

    private byte[] marshal(SyndFeed feed) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new RssDataFormat().marshal(new DefaultExchange(context), feed, out);
        return out.toByteArray();
    }
}
