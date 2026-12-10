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
package org.apache.camel.component.ai.guardrail;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;

import org.apache.camel.CamelContext;

/**
 * The guardrail routes of a {@link CamelContext}, by tag. Registered as a context plugin.
 *
 * @since 4.25
 */
public final class AiGuardrailRegistry {

    private static final ReentrantLock FACTORY_LOCK = new ReentrantLock();

    private static final Comparator<AiGuardrailSpec> ORDER
            = Comparator.comparingInt(AiGuardrailSpec::getOrder).thenComparing(AiGuardrailSpec::getName);

    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, Set<AiGuardrailSpec>> guardrails = new HashMap<>();

    AiGuardrailRegistry() {
    }

    /**
     * Returns the registry of the given context, creating it on first use.
     */
    public static AiGuardrailRegistry getOrCreate(CamelContext context) {
        FACTORY_LOCK.lock();
        try {
            AiGuardrailRegistry registry = context.getCamelContextExtension().getContextPlugin(AiGuardrailRegistry.class);
            if (registry == null) {
                registry = new AiGuardrailRegistry();
                context.getCamelContextExtension().addContextPlugin(AiGuardrailRegistry.class, registry);
            }
            return registry;
        } finally {
            FACTORY_LOCK.unlock();
        }
    }

    void put(String tag, AiGuardrailSpec spec) {
        lock.lock();
        try {
            Set<AiGuardrailSpec> set = guardrails.computeIfAbsent(tag, k -> new LinkedHashSet<>());
            AiGuardrailSpec replaced = null;
            for (AiGuardrailSpec existing : set) {
                if (existing.getName().equals(spec.getName()) && existing != spec) {
                    if (!sameRoute(existing, spec)) {
                        throw new IllegalArgumentException(
                                "Duplicate guardrail name '" + spec.getName() + "' under tag '" + tag + "'");
                    }
                    replaced = existing;
                }
            }
            // a restarted route has a new consumer: it replaces the registration of the stopped one
            if (replaced != null) {
                set.remove(replaced);
            }
            set.add(spec);
        } finally {
            lock.unlock();
        }
    }

    private static boolean sameRoute(AiGuardrailSpec a, AiGuardrailSpec b) {
        String routeId = a.getConsumer().getRouteId();
        return routeId != null && routeId.equals(b.getConsumer().getRouteId());
    }

    void remove(String tag, AiGuardrailSpec spec) {
        lock.lock();
        try {
            Set<AiGuardrailSpec> set = guardrails.get(tag);
            if (set != null) {
                set.remove(spec);
                if (set.isEmpty()) {
                    guardrails.remove(tag);
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Checks that every tag has at least one guardrail route, of any type. A guardrail call is stricter: use
     * {@link #validateTags(Collection, AiGuardrailType)} to check the tags of a call of a given type.
     *
     * @throws IllegalStateException when a tag has none: the caller would otherwise run unguarded
     */
    public void validateTags(Collection<String> tags) {
        validateTags(tags, null);
    }

    /**
     * Checks that every tag has at least one guardrail route of the given type, as a guardrail call of that type
     * requires. A stopped or suspended route counts: the call itself is then fatal. Meant for a startup check of the
     * configured tags; routes that start later are checked by the call.
     *
     * @param  type                  the guardrail type, or {@code null} for any type
     * @throws IllegalStateException when a tag has none: the caller would otherwise run unguarded
     */
    public void validateTags(Collection<String> tags, AiGuardrailType type) {
        if (tags == null || tags.isEmpty()) {
            throw new IllegalStateException("No guardrail tag is given");
        }
        lock.lock();
        try {
            for (String tag : tags) {
                Set<AiGuardrailSpec> set = guardrails.get(tag);
                if (set == null) {
                    throw new IllegalStateException("No ai-guardrail route is registered under tag '" + tag + "'");
                }
                if (type != null && set.stream().noneMatch(spec -> spec.getType() == type)) {
                    throw new IllegalStateException("No " + type + " guardrail route for tag '" + tag + "'");
                }
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the number of guardrail routes of the given type registered under the tag, stopped or suspended ones
     * included.
     */
    public int count(String tag, AiGuardrailType type) {
        lock.lock();
        try {
            Set<AiGuardrailSpec> set = guardrails.get(tag);
            return set == null ? 0 : (int) set.stream().filter(spec -> spec.getType() == type).count();
        } finally {
            lock.unlock();
        }
    }

    /**
     * Returns the guardrails of the given type under the given tags, by {@code order} then name, each once. Stopped or
     * suspended guardrails are included: running them is fatal.
     *
     * @throws IllegalStateException when a tag has no guardrail route of the given type
     */
    public List<AiGuardrailSpec> getGuardrails(Collection<String> tags, AiGuardrailType type) {
        lock.lock();
        try {
            validateTags(tags, type);
            Set<AiGuardrailSpec> result = new LinkedHashSet<>();
            for (String tag : tags) {
                for (AiGuardrailSpec spec : guardrails.get(tag)) {
                    if (spec.getType() == type) {
                        result.add(spec);
                    }
                }
            }
            List<AiGuardrailSpec> sorted = new ArrayList<>(result);
            sorted.sort(ORDER);
            return sorted;
        } finally {
            lock.unlock();
        }
    }
}
