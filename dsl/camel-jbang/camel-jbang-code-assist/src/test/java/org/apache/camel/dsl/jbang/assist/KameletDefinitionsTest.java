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
package org.apache.camel.dsl.jbang.assist;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KameletDefinitionsTest {

    @AfterEach
    void realLoader() {
        KameletDefinitions.setTestLoader(null);
        KameletDefinitions.setTestRetryAfter(null);
    }

    /** CAMEL-28346: a catalog that could not be downloaded is asked for again, but not by every lookup. */
    @Test
    void aFailedLoadIsRetriedAfterAWhile() {
        AtomicInteger calls = new AtomicInteger();
        KameletDefinitions.setTestLoader(version -> {
            calls.incrementAndGet();
            throw new IllegalStateException("offline");
        });

        assertThat(KameletDefinitions.catalog("9.9.9-test")).isEmpty();
        assertThat(KameletDefinitions.catalog("9.9.9-test")).isEmpty();
        assertThat(calls).hasValue(1);

        KameletDefinitions.setTestRetryAfter(Duration.ZERO);
        assertThat(KameletDefinitions.catalog("9.9.9-test")).isEmpty();
        assertThat(calls).hasValue(2);
    }
}
