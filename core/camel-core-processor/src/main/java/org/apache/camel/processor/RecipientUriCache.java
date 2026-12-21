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

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReferenceArray;

import org.apache.camel.support.NormalizedUri;

/**
 * The normalized form of the last dynamic recipient uris of one recipient list, routing slip or dynamic router, so that
 * a recipient that comes back is not normalized again on every exchange (CAMEL-26899).
 * <p>
 * It holds a few entries, as one exchange can go to several recipients (such as {@code mock:a,mock:b}), and replaces
 * the oldest entry when it is full. The key is the raw uri that was normalized, after its property placeholders were
 * resolved. A {@link NormalizedUri} is immutable and depends on its raw uri only, so an entry can be shared by
 * concurrent exchanges.
 */
final class RecipientUriCache {

    // A computed uri can contain arbitrary message data. Limit how much a processor retains between exchanges.
    static final int MAX_URI_LENGTH = 4096;

    // a power of two
    private static final int SIZE = 8;

    private final AtomicReferenceArray<NormalizedUri> entries = new AtomicReferenceArray<>(SIZE);
    private final AtomicInteger next = new AtomicInteger();

    /**
     * Gets the normalized uri created from the given raw uri, or {@code null} if it is not cached.
     */
    NormalizedUri get(String uri) {
        if (uri.length() > MAX_URI_LENGTH) {
            return null;
        }
        for (int i = 0; i < SIZE; i++) {
            NormalizedUri entry = entries.getAcquire(i);
            if (entry != null && uri.equals(entry.getRawUri())) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Keeps the normalized uri of a recipient that passed the allowed schemes and resolved to an endpoint, unless it is
     * already cached. Only a uri computed from the message, as {@link ProcessorHelper} creates it, is kept.
     */
    void put(Object recipient) {
        if (!(recipient instanceof NormalizedUri uri) || !uri.isLiteralOptionBinding()) {
            return;
        }
        String raw = uri.getRawUri();
        if (raw == null || raw.length() > MAX_URI_LENGTH) {
            return;
        }
        for (int i = 0; i < SIZE; i++) {
            if (entries.getAcquire(i) == uri) {
                return;
            }
        }
        // the counter wraps around, which the mask keeps in range
        entries.setRelease(next.getAndIncrement() & (SIZE - 1), uri);
    }
}
