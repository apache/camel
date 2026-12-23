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
package org.apache.camel.component.caffeine;

import java.lang.reflect.Array;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.apache.camel.util.ObjectHelper;

public final class CaffeineHelper {

    private CaffeineHelper() {
    }

    public static void defineBuilder(Caffeine<?, ?> builder, CaffeineConfiguration configuration) {
        if (configuration.getEvictionType() == EvictionType.SIZE_BASED) {
            if (configuration.getInitialCapacity() != null) {
                builder.initialCapacity(configuration.getInitialCapacity());
            }
            if (configuration.getMaximumSize() != null) {
                builder.maximumSize(configuration.getMaximumSize());
            }
        } else if (configuration.getEvictionType() == EvictionType.TIME_BASED) {
            builder.expireAfterAccess(configuration.getExpireAfterAccessTime(), TimeUnit.SECONDS);
            builder.expireAfterWrite(configuration.getExpireAfterWriteTime(), TimeUnit.SECONDS);
        }
        if (configuration.isStatsEnabled()) {
            if (ObjectHelper.isEmpty(configuration.getStatsCounter())) {
                builder.recordStats();
            } else {
                builder.recordStats(configuration::getStatsCounter);
            }
        }
        if (ObjectHelper.isNotEmpty(configuration.getRemovalListener())) {
            builder.removalListener(configuration.getRemovalListener());
        }
    }

    /**
     * Converts the value of the CamelCaffeineKeys header to the Set of keys: a Set as it is, the elements of an
     * Iterable or array, or the comma separated keys of a String.
     *
     * @param  keys                     the value of the header
     * @return                          the Set of keys, or null when the value is null
     * @throws IllegalArgumentException when the value is not a Set, Iterable, array or String
     */
    @SuppressWarnings("unchecked")
    public static Set<Object> toKeySet(Object keys) {
        if (keys == null) {
            return null;
        }
        if (keys instanceof Set<?> set) {
            return (Set<Object>) set;
        }
        Set<Object> answer = new LinkedHashSet<>();
        if (keys instanceof String text) {
            for (String k : text.split(",")) {
                String key = k.trim();
                if (!key.isEmpty()) {
                    answer.add(key);
                }
            }
        } else if (keys instanceof Iterable<?> iterable) {
            iterable.forEach(answer::add);
        } else if (keys.getClass().isArray()) {
            int length = Array.getLength(keys);
            for (int i = 0; i < length; i++) {
                answer.add(Array.get(keys, i));
            }
        } else {
            throw new IllegalArgumentException(
                    "The " + CaffeineConstants.KEYS + " header must be a Set, Iterable, array or comma separated String"
                                               + " of keys, but was: " + keys.getClass().getName());
        }
        return answer;
    }

}
