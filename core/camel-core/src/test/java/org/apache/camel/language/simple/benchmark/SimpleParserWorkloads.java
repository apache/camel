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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.language.simple.SimpleParserFactory;
import org.apache.camel.language.simple.differential.SimpleCorpusGenerator;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.Jsoner;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.config.Configurator;

/**
 * The inputs of {@link SimpleParserBenchmark}. They are decided once with the classic parser and written to files, so
 * that the forked JVMs of the benchmark only run the parser that they measure: parsing with the classic parser in a
 * fork of the Pratt parser would change what the JIT compiler knows about the code that the two share.
 */
final class SimpleParserWorkloads {

    private static final int SAMPLE_SIZE = 5000;

    private SimpleParserWorkloads() {
    }

    /**
     * Writes the inputs of every mode and workload, and returns the number of inputs of each, with the key
     * mode/workload.
     */
    static Map<String, Integer> prepare(Path directory) throws Exception {
        Configurator.setLevel("org.apache.camel.language.simple", Level.ERROR);
        Files.createDirectories(directory);

        List<String> corpus;
        try (InputStream is = SimpleCorpusGenerator.class.getResourceAsStream("corpus.txt")) {
            corpus = read(is);
        }
        List<String> generated = SimpleCorpusGenerator.generate(corpus);

        Map<String, Integer> sizes = new LinkedHashMap<>();
        for (String mode : List.of("expression", "predicate")) {
            boolean predicate = "predicate".equals(mode);
            List<String> successes = new ArrayList<>();
            List<String> errors = new ArrayList<>();
            try (DefaultCamelContext context = newContext()) {
                for (String input : generated) {
                    (parses(context, input, predicate) ? successes : errors).add(input);
                }
            }
            Map<String, List<String>> workloads = new LinkedHashMap<>();
            workloads.put("corpus", stable(corpus, predicate, true));
            workloads.put("generated", stable(sample(successes), predicate, true));
            workloads.put("errors", stable(sample(errors), predicate, false));
            for (Map.Entry<String, List<String>> entry : workloads.entrySet()) {
                List<String> inputs = entry.getValue();
                Path file = file(directory, mode, entry.getKey());
                Files.write(file, inputs.stream().map(Jsoner::serialize).toList());
                if (!read(file).equals(inputs)) {
                    throw new IllegalStateException("The inputs are not the same when read back from " + file);
                }
                sizes.put(mode + "/" + entry.getKey(), inputs.size());
                System.out.println(mode + "/" + entry.getKey() + ": " + inputs.size() + " inputs, of which "
                                   + initFailures(inputs, predicate) + " parse but fail in init");
            }
        }
        return sizes;
    }

    private static DefaultCamelContext newContext() {
        DefaultCamelContext context = new DefaultCamelContext();
        context.getGlobalOptions().put(SimpleParserFactory.OPTION, "classic");
        context.start();
        return context;
    }

    /**
     * The inputs that parse (or fail to parse) when the list is the only thing that a new context has seen, which is
     * the state of a forked JVM. Parsing can change the context: an init block registers its functions, so that a later
     * input which calls one of them parses. That is why the outcome must be the same on the first and on the second
     * pass, and why the list is checked again until nothing is removed.
     */
    private static List<String> stable(List<String> inputs, boolean predicate, boolean success)
            throws IOException {
        List<String> answer = inputs;
        while (true) {
            List<String> kept = new ArrayList<>();
            try (DefaultCamelContext context = newContext()) {
                List<Boolean> first = answer.stream().map(input -> parses(context, input, predicate)).toList();
                for (int i = 0; i < answer.size(); i++) {
                    if (first.get(i) == success && parses(context, answer.get(i), predicate) == success) {
                        kept.add(answer.get(i));
                    }
                }
            }
            if (kept.size() == answer.size()) {
                return kept;
            }
            answer = kept;
        }
    }

    static Path file(Path directory, String mode, String workload) {
        return directory.resolve(mode + "-" + workload + ".jsonl");
    }

    static List<String> read(Path file) throws IOException, DeserializationException {
        try (InputStream is = Files.newInputStream(file)) {
            return read(is);
        }
    }

    private static List<String> read(InputStream is) throws IOException, DeserializationException {
        List<String> answer = new ArrayList<>();
        BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
        String line = reader.readLine();
        while (line != null) {
            answer.add((String) Jsoner.deserialize(line));
            line = reader.readLine();
        }
        return answer;
    }

    /** At most {@link #SAMPLE_SIZE} inputs, evenly spread over the list. */
    private static List<String> sample(List<String> inputs) {
        int size = Math.min(SAMPLE_SIZE, inputs.size());
        List<String> answer = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            answer.add(inputs.get((int) ((long) i * inputs.size() / size)));
        }
        return answer;
    }

    private static boolean parses(CamelContext context, String input, boolean predicate) {
        try {
            SimpleParserBenchmark.parse(context, input, predicate);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static int initFailures(List<String> inputs, boolean predicate) throws IOException {
        int answer = 0;
        try (DefaultCamelContext context = newContext()) {
            for (String input : inputs) {
                Object parsed;
                try {
                    parsed = SimpleParserBenchmark.parse(context, input, predicate);
                } catch (Exception e) {
                    // the inputs of the errors workload
                    continue;
                }
                try {
                    SimpleParserBenchmark.init(context, parsed, predicate);
                } catch (Exception e) {
                    answer++;
                }
            }
        }
        return answer;
    }
}
