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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

import org.apache.camel.support.LRUCacheFactory;

/**
 * Issued tokens by key, each until it expires.
 * <p/>
 * The cache is bounded: beyond its maximum size the earliest cached tokens are dropped, and requested again when
 * needed. The expiry of a token is checked when it is read. At most one token is requested for a key at a time: the
 * callers of the same key wait for it and share its result, also when it fails or is not cached. A failure is not kept:
 * the next caller sends a new request.
 */
final class IssuedTokenCache<K> {

    /**
     * An issued token and when it expires, in epoch milliseconds. When the response had no {@code expires_in}, the
     * refresh token grant uses the default expiry of its config, and the token exchange uses 0: then it is not cached.
     */
    record IssuedToken(String token, long expiresAtMillis) {

        boolean usable(long marginSeconds) {
            return expiresAtMillis > System.currentTimeMillis() + marginSeconds * 1000L;
        }

        @Override
        public String toString() {
            // without the token
            return "IssuedToken[expiresAtMillis=" + expiresAtMillis + "]";
        }
    }

    private final Map<K, IssuedToken> tokens;
    // the running requests only: each is removed when it ends
    private final ConcurrentMap<K, CompletableFuture<IssuedToken>> inFlight = new ConcurrentHashMap<>();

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
        CompletableFuture<IssuedToken> own = new CompletableFuture<>();
        CompletableFuture<IssuedToken> other = inFlight.putIfAbsent(key, own);
        if (other != null) {
            return sharedResult(other);
        }
        try {
            // a request of the same key may have ended between the read above and the registration
            cached = tokens.get(key);
            IssuedToken issued = cached != null && cached.usable(marginSeconds) ? cached : request.get();
            if (issued.usable(marginSeconds)) {
                tokens.put(key, issued);
            } else {
                tokens.remove(key);
            }
            own.complete(issued);
            return issued.token();
        } catch (Throwable e) {
            own.completeExceptionally(e);
            throw e;
        } finally {
            // after the token is cached, so that the next caller finds the request or the token
            inFlight.remove(key, own);
        }
    }

    /**
     * Drops the given token. A newer token of the same key is kept.
     */
    void invalidate(String token) {
        tokens.forEach((key, issued) -> {
            if (issued.token().equals(token)) {
                tokens.remove(key, issued);
            }
        });
    }

    private static String sharedResult(CompletableFuture<IssuedToken> request) {
        try {
            return request.join().token();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException failure) {
                throw failure;
            }
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }

    int size() {
        return tokens.size();
    }
}
