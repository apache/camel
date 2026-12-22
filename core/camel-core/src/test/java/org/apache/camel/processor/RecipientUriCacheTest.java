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
package org.apache.camel.processor;

import org.apache.camel.support.NormalizedUri;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class RecipientUriCacheTest {

    private final RecipientUriCache cache = new RecipientUriCache();

    @Test
    void getsAnEntryByItsRawUri() {
        NormalizedUri orders = uri("mock:orders?retainLast=5&copyOnExchange=false");
        cache.put(orders);

        assertSame(orders, cache.get("mock:orders?retainLast=5&copyOnExchange=false"));
        // another raw uri of the same endpoint is another entry, as a component can use the raw uri
        assertNull(cache.get("mock:orders?copyOnExchange=false&retainLast=5"));
    }

    @Test
    void replacesTheOldestEntryWhenFull() {
        NormalizedUri[] uris = new NormalizedUri[9];
        for (int i = 0; i < uris.length; i++) {
            uris[i] = uri("mock:target" + i);
            cache.put(uris[i]);
        }

        assertNull(cache.get("mock:target0"));
        for (int i = 1; i < uris.length; i++) {
            assertSame(uris[i], cache.get("mock:target" + i));
        }
    }

    @Test
    void anEntryIsKeptOnce() {
        NormalizedUri orders = uri("mock:orders");
        cache.put(orders);
        NormalizedUri[] others = new NormalizedUri[7];
        for (int i = 0; i < others.length; i++) {
            others[i] = uri("mock:target" + i);
            cache.put(others[i]);
            // a recipient that comes back is put again after each exchange, which must not take another entry
            cache.put(orders);
        }

        assertSame(orders, cache.get("mock:orders"));
        for (int i = 0; i < others.length; i++) {
            assertSame(others[i], cache.get("mock:target" + i));
        }
    }

    @Test
    void keepsOnlyUrisOfLimitedLength() {
        String atLimit = "mock:" + "x".repeat(RecipientUriCache.MAX_URI_LENGTH - "mock:".length());
        String oversized = atLimit + "x";
        // fill the cache, with the uri at the limit as the oldest entry
        NormalizedUri kept = uri(atLimit);
        cache.put(kept);
        NormalizedUri[] others = new NormalizedUri[7];
        for (int i = 0; i < others.length; i++) {
            others[i] = uri("mock:target" + i);
            cache.put(others[i]);
        }

        // an oversized uri takes no entry, so it does not replace the oldest one
        cache.put(uri(oversized));

        assertSame(kept, cache.get(atLimit));
        assertNull(cache.get(oversized));
        for (int i = 0; i < others.length; i++) {
            assertSame(others[i], cache.get("mock:target" + i));
        }
    }

    @Test
    void keepsOnlyUrisComputedFromTheMessage() {
        // the option values of a uri that was not computed from the message are not bound as literal text, so such a
        // uri must not be used for a recipient
        cache.put(NormalizedUri.newNormalizedUri("mock:orders", false));
        cache.put("mock:audit");

        assertNull(cache.get("mock:orders"));
        assertNull(cache.get("mock:audit"));
    }

    private static NormalizedUri uri(String uri) {
        return NormalizedUri.newNormalizedUri(uri, false, true);
    }
}
