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
package org.apache.camel.component.netty.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import io.netty.buffer.Unpooled;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class NettyChannelBufferStreamCacheTest {

    @Test
    void copyHasTheWholeBodyOnTheHeapAndNeedsNoRelease() throws IOException {
        byte[] data = "Hello World".getBytes(StandardCharsets.UTF_8);
        NettyChannelBufferStreamCache cache = new NettyChannelBufferStreamCache(Unpooled.wrappedBuffer(data));
        NettyChannelBufferStreamCache copy;
        NettyChannelBufferStreamCache another;
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            // the copy has the whole body, even when a part of it has been read already
            assertEquals(5, cache.read(new byte[5]));
            copy = (NettyChannelBufferStreamCache) cache.copy(new DefaultExchange(context));
            another = (NettyChannelBufferStreamCache) cache.copy(new DefaultExchange(context));
        } finally {
            release(cache);
        }

        // the copies do not depend on the buffer of the cache, which has been released, nor on each other
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        copy.writeTo(out);
        assertArrayEquals(data, out.toByteArray());
        assertEquals(4, another.read(new byte[4]));
        assertArrayEquals("o World".getBytes(StandardCharsets.UTF_8), another.readAllBytes());

        // and a reader cannot change where a reset of the copy goes back to
        assertEquals(3, copy.read(new byte[3]));
        copy.mark(100);
        assertEquals(2, copy.read(new byte[2]));
        copy.reset();
        assertArrayEquals(data, copy.readAllBytes());
    }

    private static void release(NettyChannelBufferStreamCache cache) {
        // once for the buffer that the test created and once for the retain of the cache
        cache.release();
        cache.release();
    }
}
