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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Exchange;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.language.simple.differential.SimpleDifferential.Difference;
import org.apache.camel.language.simple.differential.SimpleDifferential.Result;
import org.apache.camel.language.simple.types.SimpleIllegalSyntaxException;
import org.apache.camel.support.ExpressionAdapter;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.Jsoner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.Isolated;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests of the differential harness. Run with -Dcamel.simple.differential=true.
 */
@Isolated
@EnabledIfSystemProperty(named = "camel.simple.differential", matches = "true")
@Timeout(value = 60, unit = TimeUnit.MINUTES)
class SimpleDifferentialSelfTest {

    private static final Path REPORTS = Path.of("target", "simple-differential");

    private Subject reference;
    private Subject candidate;

    @BeforeEach
    void setUp() {
        reference = Subject.newWithParser("classic");
        candidate = Subject.newWithParser("classic");
    }

    @AfterEach
    void tearDown() {
        reference.context().stop();
        candidate.context().stop();
    }

    @Test
    void referenceAgreesWithItself() throws Exception {
        List<String> corpus = corpus();
        List<String> generated = SimpleCorpusGenerator.generate(corpus);
        Set<String> inputs = new LinkedHashSet<>(corpus);
        inputs.addAll(generated);

        long start = System.nanoTime();
        Result result = new SimpleDifferential(reference, candidate)
                .run(new ArrayList<>(inputs), REPORTS.resolve("report.txt"));

        System.out.println("corpus: " + corpus.size() + "\ngenerated: " + generated.size() + "\nkeys in brackets: "
                           + SimpleCorpusGenerator.keys().size() + "\ninit blocks: "
                           + SimpleCorpusGenerator.initBlocks().size() + "\n" + result.summary()
                           + "seconds: " + TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start));
        assertThat(result.comparisons()).isGreaterThan(inputs.size());
        assertThat(result.differences()).isEmpty();
    }

    @Test
    void harnessDetectsDifferences() throws Exception {
        String value = "Value ${header.foo}";
        String throwing = "${header.foo} == 'throws'";
        String message = "${header.foo} == 'message";
        String index = "${header.foo} == 'index";
        List<String> inputs = List.of("control ${body}", value, "${header.bar} > 1", throwing, message, "${bad", index);

        Subject deviating = new Deviating(candidate, value, throwing, message, index);
        Result result = new SimpleDifferential(reference, deviating).run(inputs, REPORTS.resolve("self-test-report.txt"));

        Map<String, Set<String>> categories = new TreeMap<>();
        for (Difference d : result.differences()) {
            categories.computeIfAbsent(d.input(), k -> new TreeSet<>()).add(d.category());
        }
        // these inputs are all deterministic and quick, anything else means the harness itself is at fault
        assertThat(result.unstableInputs()).isEmpty();
        assertThat(result.timeoutInputs()).isEmpty();
        assertThat(categories).containsOnly(
                Map.entry(value, Set.of("result differs")),
                Map.entry(throwing, Set.of("one fails the other not")),
                Map.entry(message, Set.of("parse message differs")),
                Map.entry(index, Set.of("index differs")));
    }

    /**
     * Behaves as the wrapped subject, except on four inputs.
     */
    private record Deviating(Subject delegate, String value, String throwing, String message, String index)
            implements
                Subject {

        @Override
        public CamelContext context() {
            return delegate.context();
        }

        @Override
        public Expression createExpression(String text) {
            if (text.equals(throwing)) {
                throw new IllegalStateException("deviation");
            }
            try {
                Expression answer = delegate.createExpression(text);
                return text.equals(value) ? otherValue(answer) : answer;
            } catch (SimpleIllegalSyntaxException e) {
                throw deviate(text, e);
            }
        }

        @Override
        public Predicate createPredicate(String text) {
            if (text.equals(throwing)) {
                throw new IllegalStateException("deviation");
            }
            try {
                Predicate answer = delegate.createPredicate(text);
                return text.equals(value) ? negate(answer) : answer;
            } catch (SimpleIllegalSyntaxException e) {
                throw deviate(text, e);
            }
        }

        private SimpleIllegalSyntaxException deviate(String text, SimpleIllegalSyntaxException e) {
            if (text.equals(message)) {
                return new SimpleIllegalSyntaxException(e.getExpression(), e.getIndex(), e.getShortMessage() + " (other)");
            }
            if (text.equals(index)) {
                return new SimpleIllegalSyntaxException(e.getExpression(), e.getIndex() + 1, e.getShortMessage());
            }
            return e;
        }

        private static Expression otherValue(Expression expression) {
            return new ExpressionAdapter() {
                @Override
                public void init(CamelContext context) {
                    expression.init(context);
                }

                @Override
                public Object evaluate(Exchange exchange) {
                    return expression.evaluate(exchange, String.class) + "!";
                }

                @Override
                public String toString() {
                    return expression.toString();
                }
            };
        }

        private static Predicate negate(Predicate predicate) {
            return new Predicate() {
                @Override
                public void init(CamelContext context) {
                    predicate.init(context);
                }

                @Override
                public boolean matches(Exchange exchange) {
                    return !predicate.matches(exchange);
                }

                @Override
                public String toString() {
                    return predicate.toString();
                }
            };
        }
    }

    static List<String> corpus() throws IOException, DeserializationException {
        List<String> answer = new ArrayList<>();
        try (InputStream is = SimpleDifferentialSelfTest.class.getResourceAsStream("corpus.txt");
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line = reader.readLine();
            while (line != null) {
                answer.add((String) Jsoner.deserialize(line));
                line = reader.readLine();
            }
        }
        return answer;
    }
}
