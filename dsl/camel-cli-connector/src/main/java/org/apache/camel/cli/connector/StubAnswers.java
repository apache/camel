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
package org.apache.camel.cli.connector;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.Endpoint;
import org.apache.camel.Exchange;
import org.apache.camel.Ordered;
import org.apache.camel.spi.SendHook;
import org.apache.camel.util.json.DeserializationException;
import org.apache.camel.util.json.JsonArray;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The stubs of external systems give the answers of a recording ({@code camel run --stub-answers}, CAMEL-29094), to
 * develop a route without these systems.
 * <p>
 * A message can be any, and not only a recorded one, so a stub gives the answer of the call that is closest to what is
 * sent now, among those to the same endpoint. The same answer can be given many times. A message that
 * {@code camel cmd replay} sends brings its own answers (see {@link ReplayedCalls}), and does not get these.
 */
public final class StubAnswers implements SendHook, Ordered {

    /** The folder with the recorded calls, or with such folders. */
    static final String FOLDER = "camel.jbang.stubAnswers";
    /** How long the stubs wait, see {@link #delay(String)}. */
    static final String DELAY = "camel.jbang.stubDelay";

    private static final Logger LOG = LoggerFactory.getLogger(StubAnswers.class);

    private static final Pattern FILE = Pattern.compile("\\d+\\.calls\\.json");
    // the queue or topic of a dynamic address (toD)
    private static final Pattern DESTINATION = Pattern.compile("Camel\\w+(DestinationName|OverrideTopic)");
    // a dynamic address can be another one for each message
    private static final int MAX_TOLD = 1000;

    private final List<Answer> answers;
    private final double delay;
    private final Map<Exchange, Answer> running = new IdentityHashMap<>();
    // the endpoints that were told about in the log
    private final Set<String> told = new LinkedHashSet<>();

    /** A recorded call, with the file it is from. */
    private static final class Answer extends RecordedCall {
        private final String file;
        // the headers that the endpoint itself refers to, as in where id = :#id
        private final List<String> parameters;
        private long given;

        private Answer(String file, JsonObject json) {
            super(json);
            this.file = file;
            String uri = uri(endpoint());
            this.parameters = headers().keySet().stream()
                    .filter(name -> DESTINATION.matcher(name).matches() && changedHeaders().contains(name)
                            || Pattern.compile("(?<!\\w)" + Pattern.quote(name) + "(?!\\w)").matcher(uri).find())
                    .toList();
        }
    }

    /**
     * How close what is sent now is to what was recorded. The headers that the endpoint refers to say the most, then
     * the body, then the headers that the route had set, and then any other header.
     */
    private record Likeness(long parameters, boolean body, long set, long headers) implements Comparable<Likeness> {

        @Override
        public int compareTo(Likeness o) {
            int answer = Long.compare(parameters, o.parameters);
            answer = answer != 0 ? answer : Boolean.compare(body, o.body);
            answer = answer != 0 ? answer : Long.compare(set, o.set);
            return answer != 0 ? answer : Long.compare(headers, o.headers);
        }
    }

    private StubAnswers(List<Answer> answers, double delay) {
        this.answers = answers;
        this.delay = delay;
    }

    /**
     * Reads the recorded calls.
     *
     * @param  folder      the folder of a recording, or a folder with several of them
     * @param  delay       how long to wait for an answer: 1 is the time the system took, 0 is not at all
     * @throws IOException when a file cannot be read, or is not a JSON list
     */
    static StubAnswers read(Path folder, double delay) throws IOException {
        List<Answer> answers = new ArrayList<>();
        for (Path file : files(folder)) {
            try {
                for (Object call : (JsonArray) Jsoner.deserialize(Files.readString(file))) {
                    if (call instanceof JsonObject jo && jo.getString("endpoint") != null) {
                        answers.add(new Answer(folder.relativize(file).toString(), jo));
                    }
                }
            } catch (DeserializationException | ClassCastException e) {
                throw new IOException("Not a JSON list: " + file, e);
            }
        }
        return new StubAnswers(answers, delay);
    }

    /**
     * The files with the recorded calls (001.calls.json) of the folder and of the folders in it, in their order.
     *
     * @throws IOException when the folder cannot be read
     */
    public static List<Path> files(Path folder) throws IOException {
        try (Stream<Path> files = Files.walk(folder, 2)) {
            return files.filter(f -> FILE.matcher(f.getFileName().toString()).matches() && Files.isRegularFile(f))
                    .sorted().toList();
        }
    }

    /**
     * How long a stub waits before it answers, as a factor of the time the system took: 1 for recorded (also null), 0
     * for none, or a number such as 0.5 or 3.
     *
     * @throws IllegalArgumentException when it is none of them
     */
    public static double delay(String delay) {
        if (delay == null || "recorded".equals(delay)) {
            return 1;
        }
        if ("none".equals(delay)) {
            return 0;
        }
        if (delay.matches("\\d{1,4}(\\.\\d{1,4})?")) {
            return Double.parseDouble(delay);
        }
        throw new IllegalArgumentException("must be recorded, none or a factor such as 0.5 or 3, was: " + delay);
    }

    /** How many calls there are to answer with. */
    int size() {
        return answers.size();
    }

    @Override
    public int getOrder() {
        // right next to the stub
        return Ordered.LOWEST;
    }

    @Override
    public long beforeSend(Exchange exchange, Endpoint endpoint) {
        if (!RecordedCall.isStub(endpoint) || ReplayedCalls.of(exchange) != null) {
            return PROCEED;
        }
        JsonObject message = RecordedCall.dump(exchange);
        String address = RecordedCall.address(endpoint.getEndpointUri(), message);
        List<Answer> candidates = answers.stream().filter(a -> a.isToAddress(address)).toList();
        if (candidates.isEmpty()) {
            if (tell("none " + address)) {
                LOG.warn("No recorded answer for {}: the route goes on with the message it sent", address);
            }
            return PROCEED;
        }
        Answer answer;
        synchronized (this) {
            answer = closest(candidates, message);
            answer.given++;
            running.put(exchange, answer);
        }
        if (isSame(answer, message)) {
            LOG.debug("{} gives the answer of {}", RecordedCall.text(endpoint), answer.file);
        } else if (tell("other " + answer.endpoint())) {
            LOG.info("{} was not recorded with this message: it gives the answer of the closest one, in {}",
                    RecordedCall.text(endpoint), answer.file);
        }
        return answer.elapsed(delay);
    }

    @Override
    public void afterSend(Exchange exchange, Endpoint endpoint) {
        Answer answer;
        synchronized (this) {
            answer = running.remove(exchange);
        }
        if (answer == null || exchange.getException() != null) {
            // not a stub with an answer, or the wait for the answer was interrupted
            return;
        }
        for (String lost : answer.answer(exchange, endpoint)) {
            if (tell("lost " + lost)) {
                LOG.warn("Not as it was recorded in {}: {}", answer.file, lost);
            }
        }
    }

    /** The closest call. Those that are as close take turns, in the order they were recorded. */
    private static Answer closest(List<Answer> candidates, JsonObject message) {
        Map<String, JsonObject> headers = RecordedCall.headers(message);
        Answer answer = null;
        Likeness best = null;
        for (Answer candidate : candidates) {
            Likeness likeness = new Likeness(
                    same(candidate.parameters, candidate, headers), candidate.isSameBody(message),
                    same(candidate.changedHeaders(), candidate, headers),
                    same(candidate.headers().keySet(), candidate, headers));
            int compared = best == null ? 1 : likeness.compareTo(best);
            if (compared > 0 || compared == 0 && candidate.given < answer.given) {
                answer = candidate;
                best = likeness;
            }
        }
        return Objects.requireNonNull(answer);
    }

    private static long same(Iterable<String> names, RecordedCall call, Map<String, JsonObject> headers) {
        long answer = 0;
        for (String name : names) {
            answer += call.isSameHeader(name, headers) ? 1 : 0;
        }
        return answer;
    }

    /** Whether the recorded call was for the same: the values that the endpoint refers to, or else the body. */
    private static boolean isSame(Answer answer, JsonObject message) {
        return answer.parameters.isEmpty()
                ? answer.isSameBody(message)
                : same(answer.parameters, answer, RecordedCall.headers(message)) == answer.parameters.size();
    }

    private synchronized boolean tell(String what) {
        return told.size() < MAX_TOLD && told.add(what);
    }
}
