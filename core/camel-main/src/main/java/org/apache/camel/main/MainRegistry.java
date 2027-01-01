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
import java.util.HashSet;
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
    // the service of each type that was in use after the last lookup
    private final Map<Class<?>, Object> inUse = new HashMap<>();
    // the types that allow one bean, of which the first lookup found several
    private final Set<Class<?>> several = new HashSet<>();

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
     * Forgets the lookups of a previous run, as Camel Main uses the same registry when it is started again.
     */
    void clearLookups() {
        lookedUp.clear();
        inUse.clear();
        several.clear();
    }

    void setInUse(Class<?> type, Object service) {
        inUse.put(type, service);
    }

    /**
     * The service that was in use after the last lookup, which is not the current one when it was set in code or by the
     * configuration since then.
     */
    Object getInUse(Class<?> type) {
        return inUse.get(type);
    }

    void addSeveral(Class<?> type) {
        several.add(type);
    }

    boolean removeSeveral(Class<?> type) {
        return several.remove(type);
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
