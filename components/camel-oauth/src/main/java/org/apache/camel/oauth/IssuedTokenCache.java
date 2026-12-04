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
package org.apache.camel.oauth;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

import org.apache.camel.support.LRUCacheFactory;

/**
 * Issued tokens by key, each until it expires.
 * <p/>
 * The cache is bounded: beyond its maximum size the earliest cached tokens are dropped, and requested again when
 * needed. The expiry of a token is checked when it is read. At most one token is requested for a key at a time: the
 * callers of the same key wait for it, as {@link JwksCache} does for a JWKS endpoint.
 */
final class IssuedTokenCache<K> {

    /**
     * An issued token and when it expires, in epoch milliseconds; 0 when the response had no {@code expires_in}, and
     * then it is not cached.
     */
    record IssuedToken(String token, long expiresAtMillis) {

        boolean usable(long marginSeconds) {
            return expiresAtMillis > System.currentTimeMillis() + marginSeconds * 1000L;
        }
    }

    private final Map<K, IssuedToken> tokens;
    private final ConcurrentMap<K, ReentrantLock> locks = new ConcurrentHashMap<>();

    IssuedTokenCache(int maximumSize) {
        this.tokens = LRUCacheFactory.newLRUCache(maximumSize);
    }

    /**
     * The cached token of the key when it does not expire within the margin, otherwise a token from the request, which
     * is cached when it does not expire within the margin either.
     */
    String token(K key, long marginSeconds, Supplier<IssuedToken> request) {
        IssuedToken cached = tokens.get(key);
        if (cached != null && cached.usable(marginSeconds)) {
            return cached.token();
        }
        ReentrantLock lock = locks.computeIfAbsent(key, k -> new ReentrantLock());
        lock.lock();
        try {
            // a caller of the same key may have requested it while this one waited
            cached = tokens.get(key);
            if (cached != null && cached.usable(marginSeconds)) {
                return cached.token();
            }
            IssuedToken issued = request.get();
            if (issued.usable(marginSeconds)) {
                tokens.put(key, issued);
            } else {
                tokens.remove(key);
            }
            return issued.token();
        } finally {
            lock.unlock();
            // the lock only serves the callers that wait now, so the locks do not grow with every caller. A caller that
            // took this lock but has not locked it yet may then lock a removed lock while a new caller locks a new one;
            // both read the cache again under their lock, so a second request is sent only when the token was not cached
            if (!lock.hasQueuedThreads()) {
                locks.remove(key, lock);
            }
        }
    }

    int size() {
        return tokens.size();
    }
}
