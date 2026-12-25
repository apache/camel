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

import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import org.apache.camel.dsl.jbang.verify.RepositoryClasses.Entry;
import org.apache.camel.dsl.jbang.verify.RepositoryClasses.Kind;
import org.apache.camel.dsl.jbang.verify.RepositoryClasses.Storage;
import org.apache.camel.spi.AggregationRepository;
import org.apache.camel.spi.IdempotentRepository;
import org.apache.camel.spi.InMemoryStrategy;
import org.apache.camel.spi.RecoverableAggregationRepository;
import org.apache.camel.support.scan.DefaultPackageScanClassResolver;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The list of {@link RepositoryClasses} against the classes themselves, which are on the test classpath (test-scoped
 * dependencies of this module): the {@code InMemoryStrategy} of each class gives the answer of the list, and every
 * repository class of these modules is in the list. A new repository class, or a class whose answer changes, fails here
 * until the list says the same.
 */
class RepositoryClassesStrategyTest {

    @Test
    void everyClassOfTheListIsARepositoryOfItsKind() {
        for (Entry entry : RepositoryClasses.entries()) {
            Class<?> type = load(entry);
            Class<?> expected = entry.kind() == Kind.IDEMPOTENT ? IdempotentRepository.class : AggregationRepository.class;

            assertThat(expected.isAssignableFrom(type)).as("%s is a %s", entry.className(), expected.getSimpleName())
                    .isTrue();
            assertThat(Modifier.isAbstract(type.getModifiers())).as("%s is not abstract", entry.className()).isFalse();
        }
    }

    @Test
    void anAggregationRepositoryIsRecoverableWhenItsClassIs() {
        for (Entry entry : RepositoryClasses.entries()) {
            boolean recoverable = entry.kind() == Kind.IDEMPOTENT
                    || RecoverableAggregationRepository.class.isAssignableFrom(load(entry));

            assertThat(entry.recoverable()).as("recoverable of %s", entry.className()).isEqualTo(recoverable);
        }
    }

    @Test
    void aClassInMemoryOrDependingOnItsConfigurationHasAnInMemoryStrategy() {
        for (Entry entry : RepositoryClasses.entries()) {
            boolean strategy = InMemoryStrategy.class.isAssignableFrom(load(entry));

            // a persistent class that gets an InMemoryStrategy may answer true for some configuration: check it again
            assertThat(strategy).as("%s (%s) is an InMemoryStrategy", entry.className(), entry.storage())
                    .isEqualTo(entry.storage() != Storage.PERSISTENT);
        }
    }

    @Test
    void aClassInMemoryAnswersInMemory() throws Exception {
        List<Entry> memory = RepositoryClasses.entries().stream().filter(e -> e.storage() == Storage.MEMORY).toList();
        assertThat(memory).isNotEmpty();

        for (Entry entry : memory) {
            InMemoryStrategy repository = (InMemoryStrategy) load(entry).getDeclaredConstructor().newInstance();

            assertThat(repository.isInMemory()).as("%s is in memory", entry.className()).isTrue();
        }
    }

    @Test
    void everyRepositoryClassOfTheModulesIsInTheList() {
        Set<String> listed = RepositoryClasses.entries().stream().map(Entry::className).collect(Collectors.toSet());

        assertThat(shipped(IdempotentRepository.class)).isSubsetOf(listed);
        assertThat(shipped(AggregationRepository.class)).isSubsetOf(listed);
    }

    private static Set<String> shipped(Class<?> repositoryType) {
        DefaultPackageScanClassResolver resolver = new DefaultPackageScanClassResolver();
        return resolver.findImplementations(repositoryType, "org.apache.camel").stream()
                .filter(c -> !c.isInterface() && !Modifier.isAbstract(c.getModifiers()))
                .filter(c -> Modifier.isPublic(c.getModifiers()) && c.getEnclosingClass() == null)
                .map(Class::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Class<?> load(Entry entry) {
        try {
            return Class.forName(entry.className(), false, RepositoryClassesStrategyTest.class.getClassLoader());
        } catch (ClassNotFoundException e) {
            throw new AssertionError(
                    entry.className() + " is not on the test classpath: add its module as a test"
                                     + " dependency of camel-jbang-verify, or remove it from the list",
                    e);
        }
    }
}
