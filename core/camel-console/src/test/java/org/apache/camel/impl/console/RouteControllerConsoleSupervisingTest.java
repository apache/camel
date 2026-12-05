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
package org.apache.camel.impl.console;

import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.console.DevConsole;
import org.apache.camel.spi.SupervisingRouteController;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.support.DefaultConsumer;
import org.apache.camel.support.DefaultEndpoint;
import org.apache.camel.util.backoff.BackOffTimer;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The text output of the route-controller console for a route that the supervising controller keeps restarting.
 */
public class RouteControllerConsoleSupervisingTest extends AbstractDevConsoleTest {

    private static final long ONE_HOUR = Duration.ofHours(1).toMillis();

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testTextShowsElapsedAndTimeUntilNextAttempt() throws Exception {
        context.addComponent("failing", new DefaultComponent() {
            @Override
            protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) {
                return new DefaultEndpoint(uri, this) {
                    @Override
                    public Producer createProducer() {
                        throw new UnsupportedOperationException();
                    }

                    @Override
                    public Consumer createConsumer(Processor processor) {
                        return new DefaultConsumer(this, processor) {
                            @Override
                            protected void doStart() {
                                throw new IllegalStateException("Cannot connect");
                            }
                        };
                    }
                };
            }
        });
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("failing:start").routeId("failing").to("mock:result");
            }
        });

        // the back-off multiplies the delay before every attempt: the first restart attempt comes after 1 x 2000 ms,
        // the next one after 1 x 2000 x 2000 ms capped to one hour, so the route stays restarting with its next
        // attempt far in the future while the console is called
        SupervisingRouteController src = context.getRouteController().supervising();
        src.setInitialDelay(10);
        src.setBackOffDelay(1);
        src.setBackOffMultiplier(2000);
        src.setBackOffMaxDelay(ONE_HOUR);
        context.start();

        await().atMost(Duration.ofSeconds(20)).until(() -> {
            BackOffTimer.Task state = src.getRestartingRouteState("failing");
            return state != null && state.getFirstAttemptTime() > 0 && state.getNextAttemptTime() > 0;
        });

        DevConsole con = assertConsoleExists("route-controller", "camel");
        String out = callText(con);

        // the total is on its own line, not glued to the line before it
        assertTrue(out.contains("\nTotal Routes: 1"), out);

        // the elapsed time is the sum of the back-off delays, including the pending one (about one hour here), not the
        // epoch timestamp of the first attempt printed as a duration (which reads as thousands of days)
        String elapsed = valueOf(out, "Elapsed");
        assertFalse(elapsed.isEmpty(), out);
        assertFalse(elapsed.contains("d"), "elapsed should be less than a day but was: " + elapsed);

        // the next attempt is about one hour away (59 minutes and some seconds), not 0ms
        String next = valueOf(out, "Next Attempt");
        assertTrue(next.matches("5\\dm\\d+s.*"), "next attempt should be in about one hour but was: " + next);
    }

    private static String valueOf(String text, String label) {
        Matcher m = Pattern.compile("^\\s*" + label + ": (.*)$", Pattern.MULTILINE).matcher(text);
        assertTrue(m.find(), "no " + label + " line in: " + text);
        return m.group(1).trim();
    }
}
