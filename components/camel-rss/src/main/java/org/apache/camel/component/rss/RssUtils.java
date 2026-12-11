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
package org.apache.camel.component.rss;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLConnection;

import com.rometools.rome.feed.synd.SyndFeed;
import com.rometools.rome.io.FeedException;
import com.rometools.rome.io.SyndFeedInput;
import com.rometools.rome.io.XmlReader;

public final class RssUtils {

    private RssUtils() {
        // Helper class
    }

    public static SyndFeed createFeed(String feedUri) throws Exception {
        return createFeed(feedUri, Thread.currentThread().getContextClassLoader());
    }

    public static SyndFeed createFeed(String feedUri, ClassLoader classLoader) throws Exception {
        return createFeed(feedUri, classLoader, 0, 0);
    }

    public static SyndFeed createFeed(String feedUri, ClassLoader classLoader, int connectTimeout, int readTimeout)
            throws Exception {
        ClassLoader tccl = Thread.currentThread().getContextClassLoader();
        try {
            Thread.currentThread().setContextClassLoader(classLoader);
            return createSyndFeed(feedUri, connectTimeout, readTimeout);
        } finally {
            Thread.currentThread().setContextClassLoader(tccl);
        }
    }

    private static SyndFeed createSyndFeed(String feedUri, int connectTimeout, int readTimeout)
            throws IOException, FeedException {
        URLConnection connection = URI.create(feedUri).toURL().openConnection();
        // 0 or less keeps the default of the JVM (the sun.net.client.defaultConnectTimeout and defaultReadTimeout
        // system properties, else no timeout)
        if (connectTimeout > 0) {
            connection.setConnectTimeout(connectTimeout);
        }
        if (readTimeout > 0) {
            connection.setReadTimeout(readTimeout);
        }
        if (connection instanceof HttpURLConnection) {
            // the same User-Agent as XmlReader(URL) sent
            Package pkg = XmlReader.class.getPackage();
            String agent = pkg.getImplementationTitle() != null && pkg.getImplementationVersion() != null
                    ? pkg.getImplementationTitle() + "/" + pkg.getImplementationVersion() : "ROME";
            connection.setRequestProperty("User-Agent", agent);
        }
        // the stream is a resource of its own, so it is closed also when the XmlReader constructor fails;
        // for http, XmlReader takes the charset from the Content-Type header, as XmlReader(URL) did
        try (InputStream in = connection.getInputStream();
             XmlReader reader = connection instanceof HttpURLConnection
                     ? new XmlReader(in, connection.getContentType(), true)
                     : new XmlReader(in, true)) {
            SyndFeedInput input = new SyndFeedInput();
            return input.build(reader);
        }
    }

}
