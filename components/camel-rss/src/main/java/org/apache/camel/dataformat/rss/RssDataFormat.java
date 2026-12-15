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

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import com.rometools.rome.feed.synd.SyndFeed;
import org.apache.camel.Exchange;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.DataFormat;
import org.apache.camel.spi.DataFormatName;
import org.apache.camel.spi.annotations.Dataformat;
import org.apache.camel.support.ExchangeHelper;
import org.apache.camel.support.service.ServiceSupport;

/**
 * RSS DataFormat
 * <p/>
 * This data format supports two operations:
 * <ul>
 * <li>marshal = from ROME SyndFeed to XML String</li>
 * <li>unmarshal = from XML String to ROME SyndFeed</li>
 * </ul>
 * <p/>
 * Uses <a href="https://rome.dev.java.net/">ROME</a> for RSS parsing.
 * <p/>
 */
@Dataformat("rss")
@BodyTypes(marshalIn = @BodyType(value = { Carrier.TEXT, Carrier.POJO },
                                 description = "A ROME SyndFeed, such as the rss consumer gives, or the XML text of an RSS or"
                                               + " Atom feed, which is parsed first"),
           marshalOut = @BodyType(value = Carrier.STREAM, format = "xml",
                                  description = "The RSS or Atom XML in the stream cache, or a byte array when stream caching"
                                                + " is off"),
           unmarshalIn = @BodyType(value = { Carrier.TEXT, Carrier.BYTES, Carrier.STREAM, Carrier.FILE }, format = "xml",
                                   description = "An RSS or Atom feed"),
           unmarshalOut = @BodyType(value = Carrier.POJO, javaType = "com.rometools.rome.feed.synd.SyndFeed",
                                    description = "A ROME SyndFeed of the feed"))
public class RssDataFormat extends ServiceSupport implements DataFormat, DataFormatName {

    @Override
    public String getDataFormatName() {
        return "rss";
    }

    @Override
    public void marshal(Exchange exchange, Object body, OutputStream out) throws Exception {
        SyndFeed feed = ExchangeHelper.convertToMandatoryType(exchange, SyndFeed.class, body);
        String xml = RssConverter.feedToXml(feed);
        // SyndFeedOutput writes the encoding of the feed in the prolog, so the bytes must use it too
        String encoding = feed.getEncoding();
        out.write(xml.getBytes(encoding != null ? Charset.forName(encoding) : StandardCharsets.UTF_8));
    }

    @Override
    public Object unmarshal(Exchange exchange, InputStream in) throws Exception {
        String xml = ExchangeHelper.convertToMandatoryType(exchange, String.class, in);
        return RssConverter.xmlToFeed(xml);
    }

    @Override
    protected void doStart() throws Exception {
        // noop
    }

    @Override
    protected void doStop() throws Exception {
        // noop
    }
}
