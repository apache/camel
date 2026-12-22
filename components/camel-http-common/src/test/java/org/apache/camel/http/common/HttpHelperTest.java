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
package org.apache.camel.http.common;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import org.apache.camel.CamelContext;
import org.apache.camel.StreamCache;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.StreamCachingStrategy;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

public class HttpHelperTest {

    @Test
    public void testSanitizeLog() {
        String values[] = { "This is ok", "Bad stuff \nhere\n", "Another bad \rthing here" };
        String expectedValues[] = { "This is ok", "Bad stuff _here_", "Another bad _thing here" };

        String sanitized[] = HttpHelper.sanitizeLog(values);

        assertArrayEquals(expectedValues, sanitized);
    }

    @Test
    public void testSpooledResponseBodyIsCompleteWhenReturned(@TempDir Path dir) throws Exception {
        String body = "This response body is larger than the spool threshold.".repeat(5);
        try (CamelContext context = new DefaultCamelContext()) {
            StreamCachingStrategy strategy = context.getStreamCachingStrategy();
            strategy.setSpoolEnabled(true);
            strategy.setSpoolDirectory(dir.toFile());
            strategy.setSpoolThreshold(16);
            // a block cipher writes its last block only when the output stream of the spool file is closed, so the body
            // can be read only if that stream is not left open until the exchange completes
            strategy.setSpoolCipher("AES/CBC/PKCS5Padding");
            context.start();

            Object cached = HttpHelper.cacheResponseBodyFromInputStream(
                    new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)), new DefaultExchange(context));

            assertFalse(assertInstanceOf(StreamCache.class, cached).inMemory());
            try (InputStream is = assertInstanceOf(InputStream.class, cached)) {
                assertEquals(body, new String(is.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }
}
