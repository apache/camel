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
package org.apache.camel.language.simple.differential;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.differential.SimpleDifferential.Result;
import org.apache.camel.language.simple.pratt.PrattExpressionParser;
import org.apache.camel.language.simple.pratt.PrattPredicateParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the experimental Pratt parser of the Simple language with the classic one. Run with
 * -Dcamel.simple.differential=true.
 */
@Isolated
@EnabledIfSystemProperty(named = "camel.simple.differential", matches = "true")
@Timeout(value = 60, unit = TimeUnit.MINUTES)
class SimplePrattDifferentialTest {

    private static final Path REPORT = Path.of("target", "simple-differential", "pratt-report.txt");

    private Subject reference;
    private Subject candidate;

    @BeforeEach
    void setUp() {
        reference = Subject.newWithParser("classic");
        candidate = Subject.newWithParser("pratt");
    }

    @AfterEach
    void tearDown() {
        reference.context().stop();
        candidate.context().stop();
    }

    @Test
    void prattAgreesWithClassic() throws Exception {
        // without this the test would also pass when both sides used the same parser
        assertThat(SimpleParserFactory.newPredicateParser(candidate.context(), "", true, false, null))
                .isInstanceOf(PrattPredicateParser.class);
        assertThat(SimpleParserFactory.newExpressionParser(candidate.context(), "", true, false, null))
                .isInstanceOf(PrattExpressionParser.class);
        assertThat(SimpleParserFactory.newPredicateParser(reference.context(), "", true, false, null))
                .isNotInstanceOf(PrattPredicateParser.class);

        List<String> corpus = SimpleDifferentialSelfTest.corpus();
        Set<String> inputs = new LinkedHashSet<>(corpus);
        inputs.addAll(SimpleCorpusGenerator.generate(corpus));

        long start = System.nanoTime();
        Result result = new SimpleDifferential(reference, candidate).run(new ArrayList<>(inputs), REPORT);

        System.out.println("pratt against classic\n" + result.summary()
                           + "seconds: " + TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start));
        assertThat(result.comparisons()).isGreaterThan(inputs.size());
        assertThat(result.differences()).isEmpty();
    }
}
