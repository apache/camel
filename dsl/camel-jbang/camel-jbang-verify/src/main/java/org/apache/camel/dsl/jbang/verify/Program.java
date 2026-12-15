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
package org.apache.camel.dsl.jbang.verify;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The routes ready for the search: the steps of each route as a flat list of instructions, where a step with a block
 * (an idempotent consumer, a split, a filter, an aggregator) is followed by its block and an instruction for its end. A
 * send to {@code direct} is replaced by the steps of the route it calls, so that route is not a route of its own here.
 * Each instruction has an id across all routes, and so has the end of each route: effects and drops are counted by
 * these ids.
 * <p>
 * Each exchange runs on a thread: the consumer that reads the messages of the bounds has one, each {@code seda}
 * consumer has its {@code concurrentConsumers}, and each aggregator has the single thread it sends its completed groups
 * on. Only the first exchange of a thread runs; the others wait their turn.
 */
final class Program {

    /**
     * An instruction of a route.
     *
     * @param step  the step, or null for the end of the block of the step at {@code enter}
     * @param enter for the end of a block, the index of its step, else -1
     * @param end   for a step with a block, the index of the end of its block, else -1
     * @param id    the id of the instruction, across all routes
     */
    record Instr(Step step, int enter, int end, int id) {
    }

    /**
     * A route of the program.
     *
     * @param input   its consumer
     * @param instrs  its instructions
     * @param endId   the id of the end of the route
     * @param threads the threads its consumer starts exchanges on
     */
    record Route(ConsumerModel input, List<Instr> instrs, int endId, List<Integer> threads) {
    }

    private final List<Route> routes = new ArrayList<>();
    private final List<int[]> ids = new ArrayList<>();
    private final Map<String, VerifyMessage> messages = new LinkedHashMap<>();
    private final Map<String, VerifyMessage> units = new HashMap<>();
    private final Map<String, VerifyRoute> directs = new HashMap<>();
    private final Map<String, Integer> sedaRoutes = new HashMap<>();
    private final Map<Integer, Integer> aggregatorThreads = new LinkedHashMap<>();
    private final Set<String> limitations = new LinkedHashSet<>();
    private final List<Model> models = new ArrayList<>();
    private final List<ConsumerModel> routeInputs = new ArrayList<>();
    private final Map<String, Integer> queueSizes = new HashMap<>();
    private final Map<String, Set<Integer>> senders = new HashMap<>();
    private final Map<Integer, Set<String>> vias = new HashMap<>();
    private final Set<String> inMemory;
    // a step whose repository is taken in memory for one answer, once per step, so a step stays one model
    private final Map<Step, Step> memorySteps = new HashMap<>();
    private int inputRoute = -1;

    /**
     * Compiles the route, with each step that is a key of {@code replace} replaced by its value.
     */
    Program(VerifyRoute route, Bounds bounds, Map<Step, Step> replace) {
        this(VerifyIntegration.of(route), bounds, replace);
    }

    /**
     * Compiles the routes, with each step that is a key of {@code replace} replaced by its value.
     */
    Program(VerifyIntegration integration, Bounds bounds, Map<Step, Step> replace) {
        this(integration, bounds, replace, Set.of());
    }

    /**
     * Compiles the routes, with each step that is a key of {@code replace} replaced by its value, and each repository
     * named in {@code inMemory} in memory: one answer for the repositories that may be either.
     */
    Program(VerifyIntegration integration, Bounds bounds, Map<Step, Step> replace, Set<String> inMemory) {
        this.inMemory = Set.copyOf(inMemory);
        for (VerifyMessage m : bounds.messages()) {
            messages.put(m.name(), m);
            units.put(m.name(), m);
            for (int i = 1; i <= m.parts(); i++) {
                units.put(m.part(i).name(), m.part(i));
            }
        }
        for (VerifyRoute route : integration.routes()) {
            if (route.input() instanceof DirectConsumerModel direct
                    && directs.putIfAbsent(direct.endpoint(), route) != null) {
                limitations.add(direct.text() + ": two routes consume it, which Camel does not start");
            }
        }
        int thread = 0;
        for (VerifyRoute route : integration.routes()) {
            if (route.input() instanceof DirectConsumerModel) {
                continue;
            }
            int index = routes.size();
            ConsumerModel input = route.input();
            if (input instanceof FileConsumerModel file && file.idempotentRepository() != null
                    && this.inMemory.contains(file.idempotentRepository().name())) {
                input = file.idempotentRepository(Repository.memory(file.idempotentRepository().name()));
            }
            models.add(input);
            routeInputs.add(input);
            List<Instr> instrs = new ArrayList<>();
            compile(route.steps(), replace, index, instrs, new ArrayList<>(), null);
            List<Integer> threads = new ArrayList<>();
            int count = route.input() instanceof SedaConsumerModel seda ? Math.max(1, seda.concurrentConsumers()) : 1;
            for (int i = 0; i < count; i++) {
                threads.add(thread++);
            }
            ids.add(new int[] { index, instrs.size() });
            routes.add(new Route(input, List.copyOf(instrs), ids.size() - 1, List.copyOf(threads)));
            if (input.readsBounds()) {
                if (inputRoute >= 0) {
                    limitations.add(input.text() + ": a second route reads the messages of the bounds, which"
                                    + " the search does not have");
                }
                inputRoute = index;
            }
            if (route.input() instanceof SedaConsumerModel seda
                    && sedaRoutes.putIfAbsent(seda.endpoint(), index) != null) {
                limitations.add(seda.text() + ": two routes consume the queue, which the seda model does not have");
            }
        }
        Set<Step> aggregators = new HashSet<>();
        for (Route route : routes) {
            for (Instr instr : route.instrs()) {
                if (instr.step() instanceof AggregatorModel aggregator) {
                    aggregatorThreads.put(instr.id(), thread++);
                    if (!aggregators.add(aggregator)) {
                        // the steps of a direct route are copied to each call, but Camel has one AggregateProcessor
                        limitations.add(aggregator.text() + ": in a direct route that is called from more than one"
                                        + " place, which shares one group in Camel and is not in the model");
                    }
                }
                if (instr.step() instanceof SedaProducerModel seda) {
                    if (!sedaRoutes.containsKey(seda.endpoint())) {
                        limitations.add(seda.text() + ": no route consumes the queue, which the seda model does not have");
                    }
                    size(seda.endpoint(), seda.size(), seda.text());
                }
            }
            if (route.input() instanceof SedaConsumerModel seda) {
                size(seda.endpoint(), seda.size(), seda.text());
            }
        }
        for (Route route : routes) {
            for (int pc = 0; pc < route.instrs().size(); pc++) {
                if (route.instrs().get(pc).step() instanceof SedaProducerModel seda) {
                    int aggregator = enclosingAggregator(route, pc);
                    senders.computeIfAbsent(seda.endpoint(), q -> new HashSet<>())
                            .addAll(aggregator >= 0 ? List.of(aggregatorThreads.get(aggregator)) : route.threads());
                }
            }
        }
        if (inputRoute < 0) {
            throw new IllegalArgumentException("No route reads the messages of the bounds");
        }
        copies(inputRoute, "");
        for (Map.Entry<Integer, Set<String>> e : vias.entrySet()) {
            if (e.getValue().size() > 1) {
                for (Instr instr : routes.get(e.getKey()).instrs()) {
                    if (instr.step() instanceof AggregatorModel || instr.step() instanceof IdempotentConsumerModel) {
                        limitations.add(instr.step().text() + ": in a route that more than one send reaches, as "
                                        + routes.get(e.getKey()).input().text() + " is, which the model does not have");
                    }
                }
            }
        }
    }

    /**
     * Follows the sends to seda from the route, for the copy of a message it runs, to find the copies each route runs.
     * A send by a producer that the copy already went through is not followed again.
     */
    private void copies(int route, String via) {
        vias.computeIfAbsent(route, r -> new LinkedHashSet<>()).add(via);
        for (Instr instr : routes.get(route).instrs()) {
            if (instr.step() instanceof SedaProducerModel seda && sedaRoutes.containsKey(seda.endpoint())
                    && !List.of(via.split("/")).contains(String.valueOf(instr.id()))) {
                copies(sedaRoutes.get(seda.endpoint()), via + "/" + instr.id());
            }
        }
    }

    /**
     * The copy of a message that the route runs, the first one found when it runs more than one.
     */
    String via(int route) {
        Set<String> found = vias.get(route);
        return found == null ? "" : found.iterator().next();
    }

    /**
     * The id of the innermost aggregator whose block has instruction {@code pc}, or -1: the steps of that block run on
     * the thread of the aggregator.
     */
    private static int enclosingAggregator(Route route, int pc) {
        int id = -1;
        for (int at = 0; at < pc; at++) {
            Instr instr = route.instrs().get(at);
            if (instr.step() instanceof AggregatorModel && instr.end() > pc) {
                id = instr.id();
            }
        }
        return id;
    }

    private void size(String queue, int size, String text) {
        if (size > 0 && queueSizes.containsKey(queue) && queueSizes.get(queue) != size) {
            limitations.add(text + ": another endpoint of the queue gives it another size, so one of them does not start");
        } else if (size > 0) {
            queueSizes.put(queue, size);
        }
    }

    private void compile(
            List<Step> steps, Map<Step, Step> replace, int route, List<Instr> instrs, List<String> calls, Step outer) {
        ConsumerModel routeInput = routeInputs.get(route);
        for (Step original : steps) {
            Step step = inMemory(replace.getOrDefault(original, original));
            if (step instanceof DirectCallModel call) {
                VerifyRoute target = directs.get(call.endpoint());
                if (target == null) {
                    limitations.add(call.text() + ": no route consumes it, which the model does not have");
                } else if (calls.contains(call.endpoint())) {
                    limitations.add(call.text() + ": a route that calls itself through direct is not in the model");
                } else {
                    calls.add(call.endpoint());
                    compile(target.steps(), replace, route, instrs, calls, outer);
                    calls.remove(calls.size() - 1);
                }
                continue;
            }
            if (outer instanceof SplitModel && (step instanceof SplitModel || step instanceof IdempotentConsumerModel)) {
                limitations.add(step.text() + ": inside a split, which the model does not have");
            }
            if (outer instanceof AggregatorModel && step instanceof SplitModel) {
                limitations.add(step.text() + ": a split of a completed group is not in the model");
            }
            if (outer instanceof AggregatorModel && step instanceof AggregatorModel) {
                limitations.add(step.text() + ": an aggregator of completed groups, which counts each group as one"
                                + " exchange, is not in the model");
            }
            if (step instanceof SplitModel && !routeInput.readsBounds()) {
                limitations.add(step.text() + ": a split in a route that takes its messages from another route is not"
                                + " in the model");
            }
            if (!models.contains(step)) {
                models.add(step);
            }
            int index = instrs.size();
            instrs.add(null);
            ids.add(new int[] { route, index });
            int id = ids.size() - 1;
            int end = -1;
            if (step.hasBlock()) {
                compile(step.block(), replace, route, instrs, calls,
                        step instanceof SplitModel || step instanceof AggregatorModel ? step : outer);
                end = instrs.size();
                ids.add(new int[] { route, end });
                instrs.add(new Instr(null, index, -1, ids.size() - 1));
            }
            instrs.set(index, new Instr(step, -1, end, id));
        }
    }

    /**
     * The step with its repository in memory, when this answer takes it in memory, else the step.
     */
    private Step inMemory(Step step) {
        if (step instanceof IdempotentConsumerModel consumer && inMemory.contains(consumer.repository().name())) {
            return memorySteps.computeIfAbsent(step,
                    s -> consumer.repository(Repository.memory(consumer.repository().name())));
        }
        if (step instanceof AggregatorModel aggregator && inMemory.contains(aggregator.repo().name())) {
            return memorySteps.computeIfAbsent(step,
                    s -> aggregator.repository(Repository.memory(aggregator.repo().name())));
        }
        return step;
    }

    /**
     * The limitation rules of the routes as a whole, as "step: rule".
     */
    List<String> limitations() {
        return List.copyOf(limitations);
    }

    int routes() {
        return routes.size();
    }

    Route route(int route) {
        return routes.get(route);
    }

    /**
     * The index of the route that reads the messages of the bounds.
     */
    int inputRoute() {
        return inputRoute;
    }

    ConsumerModel input() {
        return routes.get(inputRoute).input();
    }

    int size(int route) {
        return routes.get(route).instrs().size();
    }

    Instr instr(int route, int pc) {
        return routes.get(route).instrs().get(pc);
    }

    /**
     * The id of instruction {@code pc} of the route, or of the end of the route.
     */
    int id(int route, int pc) {
        return pc == size(route) ? routes.get(route).endId() : instr(route, pc).id();
    }

    /**
     * The step of an id, or null for the end of a block or of a route.
     */
    Step step(int id) {
        int[] at = ids.get(id);
        return at[1] == size(at[0]) ? null : instr(at[0], at[1]).step();
    }

    int[] at(int id) {
        return ids.get(id);
    }

    /**
     * The route that consumes the seda queue, or -1.
     */
    int sedaRoute(String queue) {
        return sedaRoutes.getOrDefault(queue, -1);
    }

    /**
     * The capacity of the seda queue: as its endpoints set it, else the default of 1000 ({@code SedaComponent} uses its
     * {@code queueSize} for a size that is not set, or 0 or less).
     */
    int queueSize(String queue) {
        return queueSizes.getOrDefault(queue, 1000);
    }

    /**
     * Whether one thread at most sends to the seda queue.
     */
    boolean oneSender(String queue) {
        return senders.getOrDefault(queue, Set.of()).size() <= 1;
    }

    /**
     * The ids of the aggregators, in the order of the routes.
     */
    List<Integer> aggregators() {
        return List.copyOf(aggregatorThreads.keySet());
    }

    AggregatorModel aggregator(int id) {
        return (AggregatorModel) step(id);
    }

    int aggregatorThread(int id) {
        return aggregatorThreads.get(id);
    }

    /**
     * The aggregator whose thread this is, or null for the thread of a route.
     */
    AggregatorModel aggregatorOf(int thread) {
        for (Map.Entry<Integer, Integer> e : aggregatorThreads.entrySet()) {
            if (e.getValue() == thread) {
                return aggregator(e.getKey());
            }
        }
        return null;
    }

    /**
     * Whether the end of each route stands in for the effect of a message, as the routes have no effect step.
     */
    boolean endIsEffect() {
        return models.stream().noneMatch(RemoteSend.class::isInstance);
    }

    /**
     * The properties to check: GroupCompletes when a route aggregates, NoDeadlock when a send to seda waits for its
     * reply: it sends InOut, or it always waits, or it waits when a reply is expected and the input expects one.
     */
    List<Property> properties() {
        List<Property> properties = new ArrayList<>(List.of(Property.NO_LOSS, Property.NO_DUPLICATE_EFFECT));
        boolean replies = input().replies();
        if (models.stream().anyMatch(m -> m instanceof SedaProducerModel seda && seda.canWait(replies))) {
            properties.add(Property.NO_DEADLOCK);
        }
        if (!aggregatorThreads.isEmpty()) {
            properties.add(Property.GROUP_COMPLETES);
        }
        return properties;
    }

    /**
     * A message of the bounds, or one of its records, by name.
     */
    VerifyMessage message(String name) {
        return units.get(name);
    }

    /**
     * What an exchange carries: a message, or a group of messages.
     */
    VerifyMessage message(Exchange x) {
        return message(x.units());
    }

    VerifyMessage message(List<String> names) {
        if (names.size() == 1) {
            return message(names.get(0));
        }
        return new VerifyMessage(String.join("+", names), "the group of " + names(names));
    }

    /**
     * The names, as "a", "a and b" or "a, b and c".
     */
    static String names(List<String> names) {
        if (names.size() == 1) {
            return names.get(0);
        }
        return String.join(", ", names.subList(0, names.size() - 1)) + " and " + names.get(names.size() - 1);
    }

    List<VerifyMessage> messages() {
        return List.copyOf(messages.values());
    }

    /**
     * Every model of the routes: the consumers and the steps, each once.
     */
    List<Model> models() {
        return List.copyOf(models);
    }

    /**
     * The names of the repositories that may be persistent or in memory, in the order of the routes: those of the file
     * consumers, the idempotent consumers and the aggregators of every route.
     */
    List<String> eitherRepositories() {
        Set<String> names = new LinkedHashSet<>();
        for (Model model : models) {
            Repository repository = switch (model) {
                case FileConsumerModel file -> file.idempotentRepository();
                case IdempotentConsumerModel consumer -> consumer.repository();
                case AggregatorModel aggregator -> aggregator.repo();
                default -> null;
            };
            if (repository != null && repository.either()) {
                names.add(repository.name());
            }
        }
        return List.copyOf(names);
    }

    /**
     * The model that registered the completion: the consumer, or a step.
     */
    Model owner(Completion completion) {
        return completion.owner() == Completion.INPUT
                ? routes.get(completion.route()).input()
                : Objects.requireNonNull(instr(completion.route(), completion.owner()).step());
    }
}
