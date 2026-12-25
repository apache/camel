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
    void takesAClassItDoesNotKnowAsEither() {
        Repository repository = RepositoryClasses.repository("keys",
                List.of(new DeclaredBean("keys", "com.foo.MemoryIdempotentRepository", "its @Bean method")));

        assertThat(repository).isEqualTo(Repository.either(
                "keys", "class MemoryIdempotentRepository, from its @Bean method, is not one the model knows"));
    }

    @Test
    void takesARepositoryWhoseAnswerDependsOnItsConfigurationAsEither() {
        Repository repository = RepositoryClasses.repository("keys", List.of(new DeclaredBean(
                "keys", "org.apache.camel.processor.idempotent.hazelcast.HazelcastIdempotentRepository",
                "its @Bean method")));

        assertThat(repository.either()).isTrue();
        String expected = "class HazelcastIdempotentRepository, from its @Bean method; a crash empties it when this JVM is"
                          + " the only Hazelcast member that holds its data, without a map store or persistence";
        assertThat(repository.assumption()).isEqualTo(expected);
    }

    @Test
    void takesABeanTheRouteFilesDoNotDeclareAsEither() {
        assertThat(RepositoryClasses.repository("#keys", List.of())).isEqualTo(
                Repository.either("keys", "its bean is not declared in the route files"));
        assertThat(RepositoryClasses.repository("keys", List.of(BeanReader.xmlBean("keys", null)))).isEqualTo(
                Repository.either("keys", "its bean element gives no class"));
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
    void findsTheOneBeanOfATypeReference() {
        List<DeclaredBean> beans = List.of(
                new DeclaredBean("emf", "jakarta.persistence.EntityManagerFactory", "its @Produces method"),
                new DeclaredBean(
                        "jpaIdempotentRepository", "org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository",
                        "its @Produces method"));

        Repository byInterface = RepositoryClasses.repository("#type:org.apache.camel.spi.IdempotentRepository", beans);
        Repository byClass = RepositoryClasses.repository("#type:JpaMessageIdRepository", beans);

        // the bean by its name, so it shares its keys with a step that names it
        assertThat(byInterface.name()).isEqualTo("jpaIdempotentRepository");
        assertThat(byInterface).isEqualTo(RepositoryClasses.repository("jpaIdempotentRepository", beans)
                .assumed("class JpaMessageIdRepository, from its @Produces method, the one bean of type"
                         + " IdempotentRepository; its database is not in the route files"));
        assertThat(byClass.name()).isEqualTo("jpaIdempotentRepository");
        assertThat(byClass.persistent()).isTrue();
        assertThat(byClass.either()).isFalse();
    }

    @Test
    void keepsATypeReferenceWithoutOneBeanOfItsTypeUnknown() {
        String reference = "#type:org.apache.camel.spi.IdempotentRepository";
        List<DeclaredBean> two = List.of(
                new DeclaredBean("first", "JpaMessageIdRepository", "its @Produces method"),
                BeanReader.xmlBean("second", "org.apache.camel.support.processor.idempotent.MemoryIdempotentRepository"));

        for (List<DeclaredBean> beans : List.of(List.<DeclaredBean> of(), two)) {
            Repository repository = RepositoryClasses.repository(reference, beans);

            assertThat(repository).isEqualTo(Repository.either(reference,
                    "class IdempotentRepository, from the #type: reference, is not one the model knows"));
        }
        // a later declaration of a name replaces the earlier one, so there is one bean of the type
        List<DeclaredBean> replaced = List.of(two.get(0), BeanReader.xmlBean("first", MEMORY_AGGREGATION));
        assertThat(RepositoryClasses.repository(reference, replaced).name()).isEqualTo(reference);
        assertThat(RepositoryClasses.repository("#type:AggregationRepository", replaced).name()).isEqualTo("first");
    }

    @Test
    void knowsWhichAggregationRepositoriesRecover() {
        // every aggregation repository class of the list is a RecoverableAggregationRepository but Memory and JCache
        assertThat(RepositoryClasses.entries().stream()
                .filter(e -> e.kind() == RepositoryClasses.Kind.AGGREGATION && !e.recoverable())
                .map(RepositoryClasses.Entry::simpleName))
                .containsExactly("MemoryAggregationRepository", "JCacheAggregationRepository");
        List<DeclaredBean> beans = List.of(
                BeanReader.xmlBean("jcache",
                        "org.apache.camel.component.jcache.processor.aggregate.JCacheAggregationRepository"),
                BeanReader.xmlBean("jdbc", "org.apache.camel.processor.aggregate.jdbc.JdbcAggregationRepository"));
        assertThat(RepositoryClasses.repository("jcache", beans).recovers()).isFalse();
        assertThat(RepositoryClasses.repository("jdbc", beans).recovers()).isTrue();
        assertThat(RepositoryClasses.repository("#class:JCacheAggregationRepository", beans).recovers()).isFalse();
        // a crash empties a memory repository, which has nothing to recover: no "no recover task" assumption
        assertThat(RepositoryClasses.repository("#class:MemoryAggregationRepository", List.of()))
                .isEqualTo(Repository.memory("#class:MemoryAggregationRepository"));
    }

    @Test
    void assumesABeanWithoutAClassIsNotOfTheTypeOfATypeReference() {
        String reference = "#type:org.apache.camel.spi.IdempotentRepository";
        DeclaredBean jpa = new DeclaredBean(
                "jpaIdempotentRepository", "org.apache.camel.processor.idempotent.jpa.JpaMessageIdRepository",
                "its @Produces method");
        DeclaredBean classless = new DeclaredBean("other", null, "its @BindToRegistry method");

        // the one bean keeps its storage and its keys; when the bean without a class is of the type too, Camel finds
        // two beans and the route does not start, so the Assumed line takes it not to be of the type
        Repository found = RepositoryClasses.repository(reference, List.of(jpa, classless));
        assertThat(found.name()).isEqualTo("jpaIdempotentRepository");
        assertThat(found.either()).isFalse();
        assertThat(found.persistent()).isTrue();
        assertThat(found.assumption()).contains(
                "; bean other, from its @BindToRegistry method, gives no class and is taken not to be of type"
                                                + " IdempotentRepository: if it is, Camel finds two beans and the route"
                                                + " does not start");
        // a bean of a class the model does not know may implement the type as well, so the Assumed line names it too
        DeclaredBean mine = new DeclaredBean("mine", "com.acme.MyRepo", "its @BindToRegistry method");
        Repository unknown = RepositoryClasses.repository(reference, List.of(jpa, mine));
        assertThat(unknown.name()).isEqualTo("jpaIdempotentRepository");
        assertThat(unknown.persistent()).isTrue();
        assertThat(unknown.assumption()).contains(
                "; bean mine, from its @BindToRegistry method, is of a class the model does not know (MyRepo) and is"
                                                  + " taken not to be of type IdempotentRepository: if it is, Camel finds"
                                                  + " two beans and the route does not start");
        // and it names every such bean, not only the first
        String both = "; bean other, from its @BindToRegistry method, gives no class; bean mine, from its"
                      + " @BindToRegistry method, is of a class the model does not know (MyRepo); each is taken not to"
                      + " be of type IdempotentRepository: if one is, Camel finds two beans and the route does not start";
        assertThat(RepositoryClasses.repository(reference, List.of(classless, jpa, mine)).assumption()).contains(both);
        // a bean of a class known not to be of the type, of the list or of the JDK or Jakarta EE, does not change the
        // answer and is not named
        DeclaredBean emf = new DeclaredBean("emf", "jakarta.persistence.EntityManagerFactory", "its @Produces method");
        DeclaredBean groups = BeanReader.xmlBean("groups", MEMORY_AGGREGATION);
        // java.lang classes by their simple names, primitives and arrays cannot be repositories either
        Repository known = RepositoryClasses.repository(reference, List.of(jpa, emf, groups,
                new DeclaredBean("name", "String", "its @BindToRegistry method"),
                new DeclaredBean("size", "int", "its @BindToRegistry method"),
                new DeclaredBean("names", "String[]", "its @BindToRegistry method"),
                new DeclaredBean("list", "java.util.List<String>", "its @BindToRegistry method")));
        assertThat(known.name()).isEqualTo("jpaIdempotentRepository");
        assertThat(known.assumption()).doesNotContain("taken not to be");
        // a #type: reference to a bean of a class the model does not know is either, as a #class: reference is
        Repository byType = RepositoryClasses.repository("#type:com.acme.MyRepo",
                List.of(new DeclaredBean("mine", "com.acme.MyRepo", "its @BindToRegistry method")));
        assertThat(byType.either()).isTrue();
        assertThat(byType.assumption()).endsWith("is not one the model knows");
        assertThat(RepositoryClasses.repository("#class:com.acme.MyRepo", List.of()).either()).isTrue();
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
