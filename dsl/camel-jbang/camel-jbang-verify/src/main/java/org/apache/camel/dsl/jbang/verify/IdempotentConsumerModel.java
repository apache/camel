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
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.camel.dsl.jbang.verify.State.Completion;
import org.apache.camel.dsl.jbang.verify.State.Exchange;

/**
 * The model of the idempotent consumer EIP and its repository.
 * <ul>
 * <li>With {@code eager=true} (the default) the key is stored when the exchange reaches the step, before the steps of
 * its block; with {@code eager=false} it is checked then, and stored when the exchange completes, or when the block
 * ends with {@code completionEager=true}.</li>
 * <li>When the exchange fails, {@code removeOnFailure=true} (the default) removes the key.</li>
 * <li>A message whose key is stored already is a duplicate: with {@code skipDuplicate=true} (the default) it skips the
 * block, and the steps after the block run. The skip is an intended drop only when the message that stored the key has
 * produced the effects of the block, or was dropped as intended, by the time the run is at rest.</li>
 * <li>A crash empties a repository that is in memory; a persistent one keeps every key.</li>
 * </ul>
 * Its conformance tests are {@code IdempotentConsumerConformanceTest} and
 * {@code IdempotentConsumerCrashConformanceTest} in the camel-core tests, and
 * {@code IdempotentRepositoryCrashConformanceTest} in the camel-support tests.
 */
public final class IdempotentConsumerModel extends Step {

    private final String expression;
    private final Repository repository;
    private final Options options;
    private final List<Step> block;

    /**
     * An idempotent consumer.
     *
     * @param expression the key, {@code ${body}} or {@code ${header.CamelFileName}}
     * @param repository its idempotent repository
     * @param block      the steps up to its end; without an {@code end()}, the rest of the route
     */
    public IdempotentConsumerModel(String expression, Repository repository, Step... block) {
        this(expression, repository, Options.NONE, List.of(block));
    }

    private IdempotentConsumerModel(String expression, Repository repository, Options options, List<Step> block) {
        this.expression = expression;
        this.repository = repository;
        this.options = options;
        this.block = block;
    }

    /**
     * This idempotent consumer, with an option of the EIP, such as {@code eager=false}.
     */
    public IdempotentConsumerModel option(String name, String value) {
        return new IdempotentConsumerModel(expression, repository, options.with(name, value), block);
    }

    /**
     * This idempotent consumer, with another repository.
     */
    public IdempotentConsumerModel repository(Repository repository) {
        return new IdempotentConsumerModel(expression, repository, options, block);
    }

    /**
     * The repository of this idempotent consumer.
     */
    Repository repository() {
        return repository;
    }

    private boolean eager() {
        return options.bool("eager", true);
    }

    private boolean removeOnFailure() {
        return options.bool("removeOnFailure", true);
    }

    private boolean completionEager() {
        return options.bool("completionEager", false);
    }

    private boolean skipDuplicate() {
        return options.bool("skipDuplicate", true);
    }

    private String key(VerifyMessage m) {
        return switch (expression) {
            case "${body}" -> m.body();
            case "${header.CamelFileName}", "${file:name}" -> m.name();
            default -> null;
        };
    }

    @Override
    public String text() {
        return "idempotentConsumer(" + expression + ")";
    }

    @Override
    String name() {
        return "idempotentConsumer";
    }

    @Override
    List<Step> block() {
        return block;
    }

    @Override
    boolean hasBlock() {
        return true;
    }

    @Override
    List<String> limitations() {
        List<String> rules = new ArrayList<>(
                options.unreadFlags(List.of("eager", "removeOnFailure", "completionEager", "skipDuplicate")));
        if (key(new VerifyMessage("", "")) == null) {
            rules.add("the key " + expression + " is not one the model can evaluate (${body} or"
                      + " ${header.CamelFileName})");
        }
        return rules;
    }

    @Override
    List<String> assumptions() {
        List<String> lines = new ArrayList<>();
        if (repository.assumption() != null) {
            lines.add(repository.describe());
        }
        String defaults = Stream.of("eager", "removeOnFailure").filter(o -> !options.isSet(o))
                .map(o -> o + "=true (default)").collect(Collectors.joining(", "));
        if (!defaults.isEmpty()) {
            lines.add("idempotentConsumer " + defaults);
        }
        return lines;
    }

    /**
     * The other value of {@code eager}, and the other kind of the repository. A repository that may be either has its
     * two answers checked by {@link Verifier} already, so it has no variant here.
     */
    @Override
    List<Variant> variants() {
        Variant eager = new Variant("eager=" + !eager(), option("eager", String.valueOf(!eager())));
        if (repository.either()) {
            return List.of(eager);
        }
        Repository other = new Repository(repository.name(), !repository.persistent(), null);
        return List.of(
                eager,
                new Variant(other.persistent() ? "persistent repository" : "memory repository", repository(other)));
    }

    @Override
    void process(Search.Successors next, Exchange x) {
        VerifyMessage m = next.message(x);
        String key = key(m);
        Change change = next.branch();
        String storer = change.storer(repository, key);
        if (storer == null) {
            if (eager()) {
                change.store(repository, key, m.name());
                change.event(new Event.KeyStored(key, m, true, change.id()));
            } else {
                change.event(new Event.KeyNotStored(key));
            }
            change.push(new Completion(x.route(), x.pc(), key, completionEager()));
            change.advance();
        } else {
            change.event(new Event.Duplicate(key, m, storer, skipDuplicate(), change.id()));
            if (skipDuplicate()) {
                change.drop(key, storer);
                change.skipBlock();
            } else {
                change.advance();
            }
        }
    }

    @Override
    boolean acts(Completion completion, boolean failed) {
        return failed ? removeOnFailure() : !eager();
    }

    @Override
    void complete(Change change, Exchange x, Completion completion) {
        VerifyMessage m = change.message(x);
        if (x.failed()) {
            change.remove(repository, completion.key());
            change.event(new Event.KeyRemoved(completion.key()));
        } else if (change.storer(repository, completion.key()) == null) {
            change.store(repository, completion.key(), m.name());
            change.event(new Event.KeyStored(completion.key(), m, false, change.id(completion)));
        }
    }

    @Override
    void crash(Change change) {
        if (!repository.persistent()) {
            change.clear(repository);
        }
    }
}
