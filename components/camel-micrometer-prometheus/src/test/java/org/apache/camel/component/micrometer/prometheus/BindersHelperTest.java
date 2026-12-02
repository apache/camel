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
package org.apache.camel.component.micrometer.prometheus;

import java.io.IOException;
import java.util.List;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.spi.ClassResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class BindersHelperTest {

    private DefaultCamelContext camelContext;
    private ClassResolver classResolver;

    @BeforeEach
    void setUp() throws Exception {
        camelContext = new DefaultCamelContext();
        camelContext.disableJMX();
        classResolver = camelContext.getClassResolver();
    }

    @AfterEach
    void tearDown() throws Exception {
        camelContext.stop();
    }

    /**
     * CAMEL-28007 bug 2: unknown binder names must produce a warning (verified here by asserting they are absent from
     * the returned list) and not silently produce an empty result without any diagnostic.
     * <p>
     * The warning itself is emitted to the logger; this test validates the returned list contract — an unknown name
     * must NOT appear in the result — and that recognised names (e.g. "jvm-memory") ARE resolved.
     */
    @Test
    void unknownBinderNameIsExcludedFromResult() throws IOException {
        // "does-not-exist" is not a valid binder name; it must be excluded from the result
        List<String> result = BindersHelper.discoverBinders(classResolver, "jvm-memory,does-not-exist");

        // known binder resolves to a fully-qualified class name
        assertThat(result).anyMatch(fqn -> fqn.contains("JvmMemoryMetrics"));
        // The result must have exactly 1 entry — the unknown name must not appear
        assertThat(result).hasSize(1);
    }

    @Test
    void blankEntriesAreSkipped() throws IOException {
        // empty entry produced by "a,,b" split must not cause a warning or appear in results
        List<String> result = BindersHelper.discoverBinders(classResolver, "jvm-memory,,processor");

        assertThat(result).hasSize(2);
        assertThat(result).anyMatch(fqn -> fqn.contains("JvmMemoryMetrics"));
        assertThat(result).anyMatch(fqn -> fqn.contains("ProcessorMetrics"));
    }

    @Test
    void allUnknownBindersYieldsEmptyList() throws IOException {
        List<String> result = BindersHelper.discoverBinders(classResolver, "no-such-binder,another-fake");

        assertThat(result).isEmpty();
    }

    @Test
    void knownBinderIsResolved() throws IOException {
        List<String> result = BindersHelper.discoverBinders(classResolver, "processor");

        assertThat(result).hasSize(1);
        assertThat(result.get(0)).contains("ProcessorMetrics");
    }
}
