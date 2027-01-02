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

import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.Isolated;
import org.openjdk.jmh.profile.GCProfiler;
import org.openjdk.jmh.results.RunResult;
import org.openjdk.jmh.results.format.ResultFormatFactory;
import org.openjdk.jmh.results.format.ResultFormatType;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.options.ChainedOptionsBuilder;
import org.openjdk.jmh.runner.options.OptionsBuilder;
import org.openjdk.jmh.runner.options.TimeValue;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs {@link SimpleParserBenchmark} by hand. The normal build does not run it: the name of the class does not match
 * the test includes of surefire, and it also needs -Dcamel.simple.benchmark=true. From the root of the project:
 *
 * <pre>
 * mvn package -pl core/camel-core -am -Dtest=SimpleParserBenchmarkRunner -Dsurefire.failIfNoSpecifiedTests=false \
 *     -Dsurefire.rerunFailingTestsCount=0 -Dcamel.surefire.forkTimeout=7200 -Dcamel.simple.benchmark=true
 * </pre>
 *
 * The full run takes about 40 minutes: do not run anything else on the machine. Add -Dcamel.simple.benchmark.quick=true
 * to only check that the benchmark runs, the numbers of that mode mean nothing. The results are written to
 * target/simple-benchmark/ (in the sub directory quick for the quick mode): results.json, results.txt, and the log of
 * JMH for each mode and workload.
 */
@Isolated
@EnabledIfSystemProperty(named = "camel.simple.benchmark", matches = "true")
@Timeout(value = 2, unit = TimeUnit.HOURS)
class SimpleParserBenchmarkRunner {

    @Test
    void benchmark() throws Exception {
        boolean quick = Boolean.getBoolean("camel.simple.benchmark.quick");
        Path directory = Path.of("target", "simple-benchmark").toAbsolutePath();
        if (quick) {
            directory = directory.resolve("quick");
        }
        Map<String, Integer> sizes = SimpleParserWorkloads.prepare(directory);

        // JMH starts the forked JVMs with java.class.path, which under surefire can be only the jar of its booter
        String classPath = System.getProperty("java.class.path");
        System.setProperty("java.class.path", System.getProperty("surefire.test.class.path", classPath));
        List<RunResult> results = new ArrayList<>();
        try {
            for (Map.Entry<String, Integer> entry : sizes.entrySet()) {
                results.addAll(run(directory, entry.getKey(), entry.getValue(), quick));
            }
        } finally {
            System.setProperty("java.class.path", classPath);
        }

        ResultFormatFactory.getInstance(ResultFormatType.JSON, directory.resolve("results.json").toString())
                .writeOut(results);
        Path text = directory.resolve("results.txt");
        try (PrintStream out = new PrintStream(Files.newOutputStream(text), true, StandardCharsets.UTF_8)) {
            if (quick) {
                out.println("QUICK MODE: NOT A MEASUREMENT, it only shows that the benchmark runs");
            }
            out.println("Time and gc.alloc.rate.norm are per parsed input. Inputs per mode/workload: " + sizes);
            ResultFormatFactory.getInstance(ResultFormatType.TEXT, out).writeOut(results);
        }
        System.out.println(Files.readString(text));

        // two parsers and two benchmark methods for each mode and workload
        assertThat(results).hasSize(sizes.size() * 4);
    }

    private static List<RunResult> run(Path directory, String key, int size, boolean quick) throws Exception {
        String[] modeAndWorkload = key.split("/");
        ChainedOptionsBuilder options = new OptionsBuilder()
                .include(SimpleParserBenchmark.class.getName().replace(".", "\\.") + "\\.")
                .param("mode", modeAndWorkload[0])
                .param("workload", modeAndWorkload[1])
                .operationsPerInvocation(size)
                .jvmArgs("-Xms2g", "-Xmx2g", "-D" + SimpleParserBenchmark.WORKLOAD_DIR + "=" + directory)
                .addProfiler(GCProfiler.class)
                .shouldFailOnError(true)
                .output(directory.resolve(key.replace('/', '-') + ".log").toString());
        if (quick) {
            options.forks(1)
                    .warmupIterations(1).warmupTime(TimeValue.seconds(1))
                    .measurementIterations(1).measurementTime(TimeValue.seconds(1));
        }
        return new ArrayList<>(new Runner(options.build()).run());
    }
}
