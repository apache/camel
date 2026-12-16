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
package org.apache.camel.component.langchain4j.agent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import dev.langchain4j.service.AiServices;
import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.StartupListener;
import org.apache.camel.component.ai.guardrail.AiGuardrailExecutor;
import org.apache.camel.component.ai.guardrail.AiGuardrailRegistry;
import org.apache.camel.component.ai.guardrail.AiGuardrailType;
import org.apache.camel.component.langchain4j.agent.api.AgentConfiguration;
import org.apache.camel.component.langchain4j.core.guardrails.CamelRouteInputGuardrail;
import org.apache.camel.component.langchain4j.core.guardrails.CamelRouteOutputGuardrail;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The guardrailTags option: attaches the ai-guardrail routes of the tags to the agent. Only loaded when the option is
 * set, as camel-ai-guardrail is an optional dependency.
 * <p>
 * Each type is attached for the tags that have a route of that type: the input adapter gets the tags with an input
 * route, the output adapter the tags with an output route, and an adapter without tags is not attached. The split is
 * made when the context has started all routes (a call before that gets both adapters with every tag), and made again
 * when a tag gains a route of a new type. A type a tag once had stays attached, also after its routes are removed or
 * the agent restarts: the adapters keep their strict check at call time, so the call fails closed.
 */
final class RouteGuardrailsSupport {

    static final String REGISTRY_CLASS = "org.apache.camel.component.ai.guardrail.AiGuardrailRegistry";

    private static final Logger LOG = LoggerFactory.getLogger(RouteGuardrailsSupport.class);

    private static final ReentrantLock FULL_START_LOCK = new ReentrantLock();
    // the splits read and update the known types of an endpoint, which its producers share. Splits are rare: at start,
    // and when a tag gains a route of a new type
    private static final ReentrantLock RESOLVE_LOCK = new ReentrantLock();

    private RouteGuardrailsSupport() {
    }

    /**
     * The adapters to attach, {@code null} for a type that no tag has a route of. typesByTag: the types each tag had
     * routes of when the split was fixed.
     */
    record Attachment(
            CamelRouteInputGuardrail input, CamelRouteOutputGuardrail output, Map<String, Set<AiGuardrailType>> typesByTag) {
    }

    /**
     * Whether a tag has a route of a type it had none of when the split was fixed, so the split must be fixed again.
     */
    static boolean isStale(CamelContext camelContext, Attachment attachment) {
        AiGuardrailRegistry registry = AiGuardrailRegistry.getOrCreate(camelContext);
        for (Map.Entry<String, Set<AiGuardrailType>> entry : attachment.typesByTag().entrySet()) {
            for (AiGuardrailType type : AiGuardrailType.values()) {
                if (!entry.getValue().contains(type) && registry.count(entry.getKey(), type) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Runs the callbacks of the started producers once the context has started all routes. One per context: the context
     * never removes a startup listener, so the producers register and unregister their callback here.
     */
    static final class FullStartListener implements StartupListener {

        final Set<Runnable> callbacks = ConcurrentHashMap.newKeySet();

        @Override
        public void onCamelContextStarted(CamelContext context, boolean alreadyStarted) {
            // all routes are started only in onCamelContextFullyStarted
        }

        @Override
        public void onCamelContextFullyStarted(CamelContext context, boolean alreadyStarted) {
            for (Runnable callback : List.copyOf(callbacks)) {
                callback.run();
            }
        }
    }

    /**
     * Runs the callback when the context has started all routes, until {@link #removeOnFullStart} is called.
     */
    static void onFullStart(CamelContext camelContext, Runnable callback) throws Exception {
        FullStartListener listener;
        FULL_START_LOCK.lock();
        try {
            listener = camelContext.getCamelContextExtension().getContextPlugin(FullStartListener.class);
            if (listener == null) {
                listener = new FullStartListener();
                camelContext.getCamelContextExtension().addContextPlugin(FullStartListener.class, listener);
                camelContext.addStartupListener(listener);
            }
        } finally {
            FULL_START_LOCK.unlock();
        }
        listener.callbacks.add(callback);
    }

    static void removeOnFullStart(CamelContext camelContext, Runnable callback) {
        FullStartListener listener = camelContext.getCamelContextExtension().getContextPlugin(FullStartListener.class);
        if (listener != null) {
            listener.callbacks.remove(callback);
        }
    }

    static List<String> parseTags(String guardrailTags, String agentId) {
        List<String> tags = Arrays.stream(guardrailTags.split(","))
                .map(String::trim)
                .filter(tag -> !tag.isEmpty())
                .distinct()
                .toList();
        if (tags.isEmpty()) {
            throw new IllegalArgumentException(
                    "guardrailTags of langchain4j-agent:" + agentId + " is empty: '" + guardrailTags
                                               + "'. Set at least one tag, or remove the option.");
        }
        return tags;
    }

    /**
     * Sets the route guardrails as the guardrail instances of the AI service. The agent builds its AI service on each
     * call, so the customizer reads the attachment then. LangChain4j runs the instances before the guardrail classes of
     * the configuration. They are set after the aiServicesCustomizer, so a customizer cannot remove them: guardrail
     * instances that a customizer sets for an attached type are replaced.
     */
    static void attach(AgentConfiguration agentConfiguration, Supplier<Attachment> attachment) {
        Consumer<AiServices<?>> customizer = agentConfiguration.getAiServicesCustomizer();
        agentConfiguration.withAiServicesCustomizer(builder -> {
            if (customizer != null) {
                customizer.accept(builder);
            }
            Attachment current = attachment.get();
            if (current.input() != null) {
                builder.inputGuardrails(List.of(current.input()));
            }
            if (current.output() != null) {
                builder.outputGuardrails(List.of(current.output()));
            }
        });
    }

    /**
     * Runs the call with the exchange as the caller of its route guardrails, so they continue its trace.
     */
    static <T> T withCaller(Exchange exchange, Supplier<T> call) {
        return AiGuardrailExecutor.withCaller(exchange, call);
    }

    /**
     * Both adapters with every tag, for a call before the context has started all routes: a type with no route of a tag
     * then fails the call closed. Not recorded and not logged.
     */
    static Attachment allTypes(CamelContext camelContext, List<String> tags) {
        return new Attachment(
                new CamelRouteInputGuardrail(camelContext, tags), new CamelRouteOutputGuardrail(camelContext, tags),
                Map.of());
    }

    /**
     * The startup check: every tag needs at least one route, of any type.
     *
     * @throws IllegalStateException naming the tag and the agent, when a tag has no route
     */
    static void validate(CamelContext camelContext, List<String> tags, String agentId) {
        AiGuardrailRegistry registry = AiGuardrailRegistry.getOrCreate(camelContext);
        for (String tag : tags) {
            if (registry.count(tag, AiGuardrailType.input) == 0 && registry.count(tag, AiGuardrailType.output) == 0) {
                throw new IllegalStateException(
                        "guardrailTags of langchain4j-agent:" + agentId
                                                + ": No ai-guardrail route is registered under tag '" + tag
                                                + "'. Each tag needs at least one ai-guardrail route.");
            }
        }
    }

    /**
     * Splits the tags by the types they have routes of, or had: a type is never dropped. Logs one line per tag.
     *
     * @param knownTypes the types (by name) each tag had routes of, updated with the types found now. Shared by the
     *                   producers of the endpoint: the split runs under a lock, so a type that another producer saw
     *                   before its route was removed is never missed
     */
    static Attachment resolve(
            CamelContext camelContext, List<String> tags, String agentId, Map<String, Set<String>> knownTypes) {
        RESOLVE_LOCK.lock();
        try {
            return doResolve(camelContext, tags, agentId, knownTypes);
        } finally {
            RESOLVE_LOCK.unlock();
        }
    }

    private static Attachment doResolve(
            CamelContext camelContext, List<String> tags, String agentId, Map<String, Set<String>> knownTypes) {
        AiGuardrailRegistry registry = AiGuardrailRegistry.getOrCreate(camelContext);
        List<String> inputTags = new ArrayList<>();
        List<String> outputTags = new ArrayList<>();
        Map<String, Set<AiGuardrailType>> typesByTag = new LinkedHashMap<>();
        for (String tag : tags) {
            int input = registry.count(tag, AiGuardrailType.input);
            int output = registry.count(tag, AiGuardrailType.output);
            Set<String> known = knownTypes.getOrDefault(tag, Set.of());
            Set<AiGuardrailType> types = EnumSet.noneOf(AiGuardrailType.class);
            for (AiGuardrailType type : AiGuardrailType.values()) {
                int count = type == AiGuardrailType.input ? input : output;
                if (count > 0) {
                    types.add(type);
                } else if (known.contains(type.name())) {
                    types.add(type);
                    LOG.warn("ai-guardrail: agent {}: tag '{}' has no {} route any more: the calls of the agent fail"
                             + " closed until one is registered",
                            agentId, tag, type);
                }
            }
            if (types.isEmpty()) {
                LOG.warn("ai-guardrail: agent {}: tag '{}' has no ai-guardrail route: the calls of the agent fail closed"
                         + " until a route of the tag is registered",
                        agentId, tag);
                inputTags.add(tag);
                outputTags.add(tag);
                typesByTag.put(tag, types);
                continue;
            }
            String line = "ai-guardrail: agent {}: tag '{}': input={} route(s), output={} route(s)";
            // one-sided tags are normal: INFO, not WARN
            LOG.info(line, agentId, tag, input, output);
            if (types.contains(AiGuardrailType.input)) {
                inputTags.add(tag);
            }
            if (types.contains(AiGuardrailType.output)) {
                outputTags.add(tag);
            }
            typesByTag.put(tag, types);
            knownTypes.merge(tag, types.stream().map(AiGuardrailType::name).collect(Collectors.toUnmodifiableSet()),
                    (a, b) -> Stream.concat(a.stream(), b.stream()).collect(Collectors.toUnmodifiableSet()));
        }
        return new Attachment(
                inputTags.isEmpty() ? null : new CamelRouteInputGuardrail(camelContext, inputTags),
                outputTags.isEmpty() ? null : new CamelRouteOutputGuardrail(camelContext, outputTags),
                Map.copyOf(typesByTag));
    }
}
