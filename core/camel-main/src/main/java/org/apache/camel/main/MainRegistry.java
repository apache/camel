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
package org.apache.camel.main;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import org.apache.camel.spi.BeanRepository;
import org.apache.camel.support.DefaultRegistry;

/**
 * {@link org.apache.camel.spi.Registry} used by Camel Main.
 */
public final class MainRegistry extends DefaultRegistry {

    // the beans that Camel Main has looked up as a service of the CamelContext, by type and name
    private final Map<Class<?>, Map<String, Object>> lookedUp = new HashMap<>();

    public MainRegistry(BeanRepository... repositories) {
        super(repositories);
    }

    /**
     * Finds beans in the registry by their type.
     *
     * @param  type the type of the beans
     * @return      the types found. Returns an empty Set if none found.
     */
    public <T> Set<T> findBindingsByType(Class<T> type) {
        return fallbackRegistry.findByType(type);
    }

    /**
     * Remembers the beans that are looked up as a service of the CamelContext, so they are not new bindings.
     */
    void addLookedUp(Class<?> type, Map<String, ?> beans) {
        lookedUp.computeIfAbsent(type, k -> new LinkedHashMap<>()).putAll(beans);
    }

    /**
     * The beans of the type that have been looked up so far.
     */
    Map<String, Object> getLookedUp(Class<?> type) {
        return lookedUp.getOrDefault(type, Map.of());
    }

    /**
     * Finds the beans that are bound to the registry itself, and that have not been looked up before. They count as
     * looked up from now on.
     */
    <T> Map<String, T> findNewBindings(Class<T> type) {
        Map<String, T> answer = new LinkedHashMap<>();
        Map<String, Object> known = getLookedUp(type);
        fallbackRegistry.findByTypeWithName(type).forEach((name, bean) -> {
            // the same bean can be bound with several names
            if (known.values().stream().noneMatch(b -> b == bean) && answer.values().stream().noneMatch(b -> b == bean)) {
                answer.put(name, bean);
            }
        });
        addLookedUp(type, answer);
        return answer;
    }
}
