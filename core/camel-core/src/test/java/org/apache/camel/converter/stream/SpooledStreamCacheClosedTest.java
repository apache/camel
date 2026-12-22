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
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import javax.xml.transform.stream.StreamSource;

import org.apache.camel.CamelContext;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.support.DefaultExchange;
import org.apache.camel.support.UnitOfWorkHelper;
import org.apache.camel.support.builder.OutputStreamBuilder;
import org.apache.camel.util.xml.StreamSourceCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * A stream that is cached in a spool file must have the output stream of that file closed once it is copied, not when
 * the exchange completes: a split would otherwise hold a file descriptor for every part until it ends.
 * <p>
 * The tests use a block cipher to see this, as it writes its last block only when the output stream is closed: the
 * cached stream can be read here only if that has happened. Counting the open files of the JVM would depend on the
 * tests that run at the same time.
 */
class SpooledStreamCacheClosedTest extends ContextTestSupport {

    // not a multiple of the block size, so the last block holds data too
    private static final String BODY = "This body is larger than the spool threshold.".repeat(5);

    private Exchange exchange;

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();
        context.setStreamCaching(true);
        context.getStreamCachingStrategy().setSpoolDirectory(testDirectory().toFile());
        context.getStreamCachingStrategy().setSpoolEnabled(true);
        context.getStreamCachingStrategy().setSpoolThreshold(16);
        context.getStreamCachingStrategy().setSpoolCipher("AES/CBC/PKCS5Padding");
        return context;
    }

    @Override
    @BeforeEach
    public void setUp() throws Exception {
        super.setUp();
        // without a route builder, the context is not started by the setup
        context.start();
        exchange = new DefaultExchange(context);
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void inputStreamConvertedToStreamCache() throws Exception {
        assertSpooledAndReadable(StreamCacheConverter.convertToStreamCache(content(), exchange));
    }

    @Test
    void streamSourceCache() throws Exception {
        assertSpooledAndReadable(new StreamSourceCache(new StreamSource(content()), exchange).getInputStream());
    }

    @Test
    void outputStreamBuilder() throws Exception {
        // the builder is not closed here, as in the marshal EIP
        OutputStreamBuilder builder = OutputStreamBuilder.withExchange(exchange);
        content().transferTo(builder);
        assertSpooledAndReadable(builder.build());
    }

    private static InputStream content() {
        return new ByteArrayInputStream(BODY.getBytes(StandardCharsets.UTF_8));
    }

    private void assertSpooledAndReadable(Object cache) throws Exception {
        FileInputStreamCache spooled = assertInstanceOf(FileInputStreamCache.class, cache);
        assertEquals(BODY, new String(spooled.readAllBytes(), StandardCharsets.UTF_8));
        // the spool file is kept, so the body can be read again
        spooled.reset();
        assertEquals(BODY, new String(spooled.readAllBytes(), StandardCharsets.UTF_8));
        assertEquals(1, spoolFiles());

        // the spool file is deleted when the exchange completes, which also closes the reader
        UnitOfWorkHelper.doneSynchronizations(exchange, exchange.getExchangeExtension().handoverCompletions());
        assertEquals(0, spoolFiles());
    }

    private int spoolFiles() {
        return testDirectory().toFile().listFiles(File::isFile).length;
    }
}
