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
package org.apache.camel.language.simple.benchmark;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelContext;
import org.apache.camel.Expression;
import org.apache.camel.Predicate;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.pratt.PrattExpressionParser;
import org.apache.camel.util.json.DeserializationException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * Measures the cost of parsing (not of evaluating) the Simple language with the classic and with the Pratt parser.
 * <p>
 * Start it with {@link SimpleParserBenchmarkRunner}, which prepares the inputs: the normal build does not run it. One
 * invocation parses every input of the workload once. The runner sets the operations per invocation to the number of
 * inputs, so the reported time and allocation are per input.
 * <p>
 * The parsers are called through {@link SimpleParserFactory} with a null cache. That is the code that
 * SimpleLanguage.createExpression and createPredicate run on a cache miss when the cache is disabled (option
 * CamelMaximumSimpleCacheSize), without the cache lookup and the check for resource: scripts, which do not depend on
 * the parser. With a cache the parsers would reuse the functions that an earlier input created, and the cache would be
 * measured.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Fork(3)
@Warmup(iterations = 5, time = 3)
@Measurement(iterations = 5, time = 3)
@State(Scope.Benchmark)
public class SimpleParserBenchmark {

    /** The JVM system property with the directory of the prepared inputs. */
    static final String WORKLOAD_DIR = "camel.simple.benchmark.workload";

    @Param({ "classic", "pratt" })
    public String parser;

    @Param({ "expression", "predicate" })
    public String mode;

    @Param({ "corpus", "generated", "errors" })
    public String workload;

    private CamelContext context;
    private String[] inputs;
    private boolean predicate;
    private int expectedFailures;

    @Setup
    public void setup() throws IOException, DeserializationException {
        // the parsers warn about deprecated operators, which would measure the log appender
        Configurator.setLevel("org.apache.camel.language.simple", Level.ERROR);

        context = new DefaultCamelContext();
        context.getGlobalOptions().put(SimpleParserFactory.OPTION, parser);
        context.start();

        boolean pratt
                = SimpleParserFactory.newExpressionParser(context, "", true, false, null) instanceof PrattExpressionParser;
        if (pratt != "pratt".equals(parser)) {
            throw new IllegalStateException("The context does not use the parser " + parser);
        }

        predicate = "predicate".equals(mode);
        Path file = SimpleParserWorkloads.file(Path.of(System.getProperty(WORKLOAD_DIR)), mode, workload);
        inputs = SimpleParserWorkloads.read(file).toArray(String[]::new);
        expectedFailures = "errors".equals(workload) ? inputs.length : 0;
        System.out.println("[" + parser + "] batch size of " + mode + "/" + workload + ": " + inputs.length + " inputs");
    }

    @TearDown
    public void tearDown() {
        context.stop();
    }

    @Benchmark
    public void parse(Blackhole blackhole) {
        int failures = 0;
        for (String input : inputs) {
            try {
                blackhole.consume(parseInput(input));
            } catch (Exception e) {
                blackhole.consume(e);
                failures++;
            }
        }
        verify(failures);
    }

    @Benchmark
    public void parseAndInit(Blackhole blackhole) {
        int failures = 0;
        for (String input : inputs) {
            Object parsed;
            try {
                parsed = parseInput(input);
            } catch (Exception e) {
                blackhole.consume(e);
                failures++;
                continue;
            }
            try {
                init(context, parsed, predicate);
                blackhole.consume(parsed);
            } catch (Exception e) {
                // some inputs parse but cannot be initialized, for example when they refer to an unknown class
                blackhole.consume(e);
            }
        }
        verify(failures);
    }

    private Object parseInput(String input) {
        return parse(context, input, predicate);
    }

    static Object parse(CamelContext context, String input, boolean predicate) {
        if (predicate) {
            return SimpleParserFactory.parsePredicate(context, input, true, false, null);
        }
        return SimpleParserFactory.parseExpression(context, input, true, false, null);
    }

    static void init(CamelContext context, Object parsed, boolean predicate) {
        if (predicate) {
            ((Predicate) parsed).init(context);
        } else {
            ((Expression) parsed).init(context);
        }
    }

    private void verify(int failures) {
        if (failures != expectedFailures) {
            throw new IllegalStateException("Expected " + expectedFailures + " parse failures but got " + failures);
        }
    }
}
