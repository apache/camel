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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.apache.camel.Exchange;
import org.apache.camel.NoTypeConversionAvailableException;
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
     * Converts a key to a String, the same way as the CamelCaffeineKey header.
     *
     * @param  exchange                           the exchange
     * @param  key                                the key
     * @return                                    the key as String
     * @throws NoTypeConversionAvailableException when the key does not convert to a String
     */
    public static String toKey(Exchange exchange, Object key) throws NoTypeConversionAvailableException {
        if (key instanceof String text) {
            return text;
        }
        return exchange.getContext().getTypeConverter().mandatoryConvertTo(String.class, exchange, key);
    }

    /**
     * Converts a Map of entries to a Map whose keys are converted to a String, the same way as the CamelCaffeineKey
     * header.
     *
     * @param  exchange                           the exchange
     * @param  entries                            the entries
     * @return                                    the entries with String keys
     * @throws NoTypeConversionAvailableException when a key does not convert to a String
     */
    public static Map<String, Object> toEntries(Exchange exchange, Map<?, ?> entries)
            throws NoTypeConversionAvailableException {
        Map<String, Object> answer = new LinkedHashMap<>(entries.size());
        for (Map.Entry<?, ?> entry : entries.entrySet()) {
            answer.put(toKey(exchange, entry.getKey()), entry.getValue());
        }
        return answer;
    }

    /**
     * Converts the value of the CamelCaffeineKeys header to the Set of keys: the elements of a Set, any other Iterable
     * or array, or the comma separated keys of a String. Each key is converted to a String, the same way as the
     * CamelCaffeineKey header.
     *
     * @param  exchange                           the exchange
     * @param  keys                               the value of the header
     * @return                                    the Set of keys, or null when the value is null
     * @throws IllegalArgumentException           when the value is not a Set, Iterable, array or String
     * @throws NoTypeConversionAvailableException when a key does not convert to a String
     */
    public static Set<String> toKeySet(Exchange exchange, Object keys) throws NoTypeConversionAvailableException {
        if (keys == null) {
            return null;
        }
        Set<String> answer = new LinkedHashSet<>();
        if (keys instanceof String text) {
            for (String k : text.split(",")) {
                String key = k.trim();
                if (!key.isEmpty()) {
                    answer.add(key);
                }
            }
        } else if (keys instanceof Iterable<?> iterable) {
            for (Object key : iterable) {
                answer.add(toKey(exchange, key));
            }
        } else if (keys.getClass().isArray()) {
            int length = Array.getLength(keys);
            for (int i = 0; i < length; i++) {
                answer.add(toKey(exchange, Array.get(keys, i)));
            }
        } else {
            throw new IllegalArgumentException(
                    "The " + CaffeineConstants.KEYS + " header must be a Set, Iterable, array or comma separated String"
                                               + " of keys, but was: " + keys.getClass().getName());
        }
        return answer;
    }

}
