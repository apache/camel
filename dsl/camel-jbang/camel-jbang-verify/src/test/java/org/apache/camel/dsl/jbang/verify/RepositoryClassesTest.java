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

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.verify.RepositoryClasses.Entry;
import org.apache.camel.dsl.jbang.verify.RepositoryClasses.Kind;
import org.apache.camel.dsl.jbang.verify.RepositoryClasses.Storage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The repository of a step from the bean its option names: in memory or persistent by the class of the bean, and the
 * assumption the report prints when that is not known from the route files.
 */
class RepositoryClassesTest {

    private static final String MEMORY_AGGREGATION = "org.apache.camel.processor.aggregate.MemoryAggregationRepository";

    @Test
    void takesTheRepositoryOfE1AsPersistentFromItsProducesMethod() {
        Repository repository = RepositoryClasses.repository("jpaIdempotentRepository",
                BeanReader.readJava(E1AcceptanceTest.source("/JpaIdempotentRoute.java")));

        assertThat(repository).isEqualTo(Repository.persistent("jpaIdempotentRepository")
                .assumed("class JpaMessageIdRepository, from its @Produces method; its database is not in the route"
                         + " files"));
    }

    @Test
    void knowsThatACrashEmptiesAMemoryAggregationRepositoryOfTheXmlDsl() {
        Repository repository = RepositoryClasses.repository("#aggregatorRepo",
                List.of(BeanReader.xmlBean("aggregatorRepo", MEMORY_AGGREGATION)));

        assertThat(repository).isEqualTo(Repository.memory("aggregatorRepo"));
    }

    @Test
    void printsTheLimitOfAMemoryIdempotentRepository() {
        Repository repository = RepositoryClasses.repository("#bean:keys",
                List.of(new DeclaredBean("keys", "MemoryIdempotentRepository", "its @BindToRegistry method")));

        assertThat(repository).isEqualTo(Repository.memory("keys")
                .assumed("class MemoryIdempotentRepository, from its @BindToRegistry method; it keeps the last 1000"
                         + " keys by default, the model keeps every key"));
    }

    @Test
    void takesAClassItDoesNotKnowAsPersistent() {
        Repository repository = RepositoryClasses.repository("keys",
                List.of(new DeclaredBean("keys", "com.foo.MemoryIdempotentRepository", "its @Bean method")));

        assertThat(repository).isEqualTo(Repository.persistent("keys")
                .assumed("class MemoryIdempotentRepository, from its @Bean method, is not one the model knows"));
    }

    @Test
    void takesARepositoryWhoseAnswerDependsOnItsConfigurationAsPersistent() {
        Repository repository = RepositoryClasses.repository("keys", List.of(new DeclaredBean(
                "keys", "org.apache.camel.processor.idempotent.hazelcast.HazelcastIdempotentRepository",
                "its @Bean method")));

        assertThat(repository.persistent()).isTrue();
        String expected = "class HazelcastIdempotentRepository, from its @Bean method; a crash empties it when this JVM is"
                          + " the only Hazelcast member that holds its data, without a map store or persistence";
        assertThat(repository.assumption()).isEqualTo(expected);
    }

    @Test
    void takesABeanTheRouteFilesDoNotDeclareAsPersistent() {
        assertThat(RepositoryClasses.repository("#keys", List.of())).isEqualTo(
                Repository.persistent("keys").assumed("its bean is not declared in the route files"));
        assertThat(RepositoryClasses.repository("keys", List.of(BeanReader.xmlBean("keys", null)))).isEqualTo(
                Repository.persistent("keys").assumed("its bean element gives no class"));
    }

    @Test
    void readsTheClassOfAClassReference() {
        String reference = "#class:org.apache.camel.support.processor.idempotent.FileIdempotentRepository";
        Repository repository = RepositoryClasses.repository(reference, List.of());

        assertThat(repository.name()).isEqualTo(reference);
        assertThat(repository.persistent()).isTrue();
        String expected = "class FileIdempotentRepository, from the #class: reference; it drops the oldest 1000 keys once"
                          + " its file is over 32 MB by default, the model keeps every key";
        assertThat(repository.assumption()).isEqualTo(expected);
    }

    @Test
    void givesEachClassReferenceOfAStepItsOwnRepository() {
        String reference = "#class:org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository";

        Repository first = RepositoryClasses.repository(reference, List.of(), "step 1");
        Repository second = RepositoryClasses.repository(reference, List.of(), "step 2");

        assertThat(first.name()).isEqualTo(reference + " of step 1");
        assertThat(first.name()).isNotEqualTo(second.name());
        // a bean by its name is the same bean for every step
        List<DeclaredBean> beans = List.of(BeanReader.xmlBean("keys", MEMORY_AGGREGATION));
        assertThat(RepositoryClasses.repository("#keys", beans, "step 1"))
                .isEqualTo(RepositoryClasses.repository("#keys", beans, "step 2"));
    }

    @Test
    void takesTheLastDeclarationOfAName() {
        Repository repository = RepositoryClasses.repository("keys", List.of(
                new DeclaredBean("keys", "JpaMessageIdRepository", "its @Produces method"),
                BeanReader.xmlBean("keys", MEMORY_AGGREGATION)));

        assertThat(repository).isEqualTo(Repository.memory("keys"));
    }

    @Test
    void findsAClassByItsFullNameOrBySimpleName() {
        assertThat(RepositoryClasses.find(MEMORY_AGGREGATION)).map(Entry::storage).contains(Storage.MEMORY);
        assertThat(RepositoryClasses.find("MemoryAggregationRepository")).map(Entry::storage).contains(Storage.MEMORY);
        assertThat(RepositoryClasses.find("com.foo.MemoryAggregationRepository")).isEmpty();
        assertThat(RepositoryClasses.find(null)).isEmpty();
    }

    @Test
    void listsEachClassOnceWithItsKind() {
        List<Entry> entries = RepositoryClasses.entries();
        Set<String> simpleNames = entries.stream().map(Entry::simpleName).collect(Collectors.toSet());
        // a simple name finds one class
        assertThat(simpleNames).hasSize(entries.size());
        for (Entry e : entries) {
            assertThat(e.simpleName()).endsWith("Repository");
            if (e.kind() == Kind.AGGREGATION) {
                assertThat(e.simpleName()).contains("Aggregation");
            } else {
                assertThat(e.simpleName()).containsAnyOf("Idempotent", "MessageId");
            }
            if (e.storage() == Storage.CONFIGURED) {
                assertThat(e.note()).isNotNull();
            }
        }
    }

    @Test
    void givesAtLeastOnceForE1WithAMemoryRepositoryOfTheXmlDsl() {
        // E1 with a memory repository from the XML DSL: a crash empties the keys, so the API can get A twice
        VerifyRoute route = VerifyRoute.of(
                new FileConsumerModel("target/input-files"),
                new IdempotentConsumerModel(
                        "${body}",
                        RepositoryClasses.repository("keys", List.of(BeanReader.xmlBean("keys",
                                "#class:org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository"))),
                        new RemoteSend("http:costly-api-call").label("the API")));

        assertThat(Verifier.check(route, E1AcceptanceTest.BOUNDS).guarantee()).isEqualTo("at least once");
    }
}
