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

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import org.apache.camel.dsl.jbang.verify.Result.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The acceptance route of the first pull request of the verify module: E1 of {@code design/verify.adoc}, the
 * {@code jpa-idempotent-repository} example of camel-quarkus-examples. The steps are built here by hand, as the route
 * reader comes later; the repository is read from the source {@code JpaIdempotentRoute.java} by {@link BeanReader},
 * from the {@code @Produces @Named} method that declares it. The verdicts, the run and the other settings are those of
 * "Using it" in the design.
 */
class E1AcceptanceTest {

    static final VerifyRoute E1 = VerifyRoute.of(
            new FileConsumerModel("target/input-files"),
            LocalStep.log(),
            new IdempotentConsumerModel(
                    "${body}",
                    RepositoryClasses.repository("jpaIdempotentRepository",
                            BeanReader.readJava(source("/JpaIdempotentRoute.java"))),
                    LocalStep.log(),
                    new RemoteSend("http:costly-api-call").label("the API")));

    static final Bounds BOUNDS
            = Bounds.of(new VerifyMessage("f1", "A"), new VerifyMessage("f2", "A"), new VerifyMessage("f3", "B"));

    static String source(String resource) {
        try (InputStream in = E1AcceptanceTest.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("no test resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void givesTheVerdictsOfTheDesign() {
        Result result = Verifier.check(E1, BOUNDS);

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.OK);
        assertThat(result.guarantee()).isEqualTo("at most once");
        assertThat(result.states()).isEqualTo(808);
    }

    @Test
    void printsTheReportOfTheDesign() {
        assertThat(TextReport.render(E1, BOUNDS)).isEqualTo(
                """
                        Route    file:target/input-files -> log -> idempotentConsumer(${body}) -> log -> http:costly-api-call
                        Models   file, idempotentConsumer (Camel 4.25.0); http:costly-api-call is a remote send
                        Assumed  jpaIdempotentRepository is persistent (class JpaMessageIdRepository, from its @Produces method; its database
                                 is not in the route files)
                                 idempotentConsumer eager=true (default), removeOnFailure=true (default)
                                 http:costly-api-call keeps a message once the send to it returns (options that make a send return before
                                 that, such as requestRequiredAcks=0 of kafka or deliveryPersistent=false of jms, are not checked)
                        Bounds   3 files (2 with the same body), at most 1 crash, at most 1 failed call

                        NoLoss              FAILED   counterexample below
                        NoDuplicateEffect   ok       no counterexample within these bounds

                        Guarantee: at most once. A file can be moved to .camel before the API gets its body.

                        How it happens:
                          1. f1 (body A) is read. Key A is stored. The API is called with A. f1 is moved to .camel.
                          2. f2 (body A) is read. Key A is stored already, by f1, whose call happened: f2 is skipped as a duplicate (an
                             intended drop) and moved to .camel.
                          3. f3 (body B) is read. Key B is stored (eager=true).
                          4. The JVM crashes before the API call. f3 stays in the inbox.
                          5. The application starts again. f3 is read again.
                          6. Key B is stored already, by f3 before the crash, whose call never happened: f3 is skipped as a duplicate and
                             moved to .camel.
                          The API never got B, and no step meant to drop it. No error was logged.

                        Other settings, same bounds:
                          eager=false         at least once: a crash after the call and before the key is stored calls the API twice
                          memory repository   at least once: the keys are gone after a crash, so A can be sent again
                        """);
    }

    @Test
    void takesTheWorseOfTheTwoAnswersForAHazelcastRepository() {
        // a Hazelcast repository without a map store is emptied by a crash, with one it is not: the route files do
        // not say which, so the verdicts are the worse of the two, and the route has no guarantee
        String source = """
                import org.apache.camel.BindToRegistry;
                import org.apache.camel.processor.idempotent.hazelcast.HazelcastIdempotentRepository;

                public class Repositories {

                    @BindToRegistry
                    public HazelcastIdempotentRepository keys(HazelcastInstance hazelcast) {
                        return new HazelcastIdempotentRepository(hazelcast, "keys");
                    }
                }
                """;
        VerifyRoute route = VerifyRoute.of(
                new FileConsumerModel("target/input-files"),
                LocalStep.log(),
                new IdempotentConsumerModel(
                        "${body}",
                        RepositoryClasses.repository("keys", BeanReader.readJava(source)),
                        LocalStep.log(),
                        new RemoteSend("http:costly-api-call").label("the API")));

        Result result = Verifier.check(route, BOUNDS);

        assertThat(result.verdict(Property.NO_LOSS)).isEqualTo(Verdict.FAILED);
        assertThat(result.verdict(Property.NO_DUPLICATE_EFFECT)).isEqualTo(Verdict.FAILED);
        assertThat(result.guarantee()).isEqualTo("none");
        assertThat(TextReport.render(route, BOUNDS)).isEqualTo(
                """
                        Route    file:target/input-files -> log -> idempotentConsumer(${body}) -> log -> http:costly-api-call
                        Models   file, idempotentConsumer (Camel 4.25.0); http:costly-api-call is a remote send
                        Assumed  keys is persistent or in memory, both are checked (class HazelcastIdempotentRepository, from its
                                 @BindToRegistry method; a crash empties it when this JVM is the only Hazelcast member that holds its data,
                                 without a map store or persistence)
                                 idempotentConsumer eager=true (default), removeOnFailure=true (default)
                                 http:costly-api-call keeps a message once the send to it returns (options that make a send return before
                                 that, such as requestRequiredAcks=0 of kafka or deliveryPersistent=false of jms, are not checked)
                        Bounds   3 files (2 with the same body), at most 1 crash, at most 1 failed call

                        NoLoss              FAILED   counterexample below
                        NoDuplicateEffect   FAILED   counterexample below

                        Guarantee: none. A file can be moved to .camel before the API gets its body (with keys persistent), and the keys are
                        gone after a crash, so A can be sent again (with keys in memory).

                        How NoLoss fails (with keys persistent):
                          1. f1 (body A) is read. Key A is stored. The API is called with A. f1 is moved to .camel.
                          2. f2 (body A) is read. Key A is stored already, by f1, whose call happened: f2 is skipped as a duplicate (an
                             intended drop) and moved to .camel.
                          3. f3 (body B) is read. Key B is stored (eager=true).
                          4. The JVM crashes before the API call. f3 stays in the inbox.
                          5. The application starts again. f3 is read again.
                          6. Key B is stored already, by f3 before the crash, whose call never happened: f3 is skipped as a duplicate and
                             moved to .camel.
                          The API never got B, and no step meant to drop it. No error was logged.

                        How NoDuplicateEffect fails (with keys in memory):
                          1. f1 (body A) is read. Key A is stored. The API is called with A.
                          2. The JVM crashes. f1 stays in the inbox. The keys in keys are gone.
                          3. The application starts again. f1 is read again.
                          4. Key A is stored. The API is called with A.
                          So f1 calls the API twice.

                        Other settings, same bounds:
                          eager=false           at least once: a crash after the call and before the key is stored calls the API twice
                          persistent repository at most once: a file can be moved to .camel before the API gets its body
                          memory repository     at least once: the keys are gone after a crash, so A can be sent again
                        """);
    }
}
