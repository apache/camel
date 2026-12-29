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
package org.apache.camel.component.discord.client;

import java.net.ConnectException;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import org.apache.logging.log4j.Level;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What an operator sees of the session at the default log level.
 */
@Isolated("captures the logger of the gateway, which other tests use too")
class DiscordGatewayLogTest extends DiscordGatewayFixture {

    private static final String CONTENT = "private words";

    private LogCapture log;

    @BeforeEach
    void capture() {
        log = new LogCapture(DiscordGateway.class);
    }

    @AfterEach
    void nothingSecretIsLogged() {
        log.close();
        assertThat(log.all()).noneMatch(
                line -> line.contains(TOKEN) || line.contains(CONTENT) || line.contains("encoding=json"));
    }

    @ParameterizedTest
    @ValueSource(ints = { -1, 1000, 1001, 4000 })
    void aRoutineResumeIsQuiet(int code) {
        becomeReady();
        receive(message(2, CONTENT));

        loseAndReconnect(code);
        receive(HELLO);
        receive(RESUMED);

        assertThat(warnings()).isEmpty();
        assertThat(infos()).isEmpty();
        assertThat(log.at(Level.DEBUG)).hasSize(1);
    }

    @Test
    void anOutageIsReportedOnceAndSoIsItsEnd() {
        becomeReady();
        for (int outage = 1; outage <= 2; outage++) {
            close(-1);
            assertThat(warnings()).as("the loss alone is routine").hasSize(outage - 1);

            delayUntilNextConnect();
            failConnect();
            assertThat(warnings()).hasSize(outage).last().asString().contains("ConnectException");
            for (int i = 0; i < 30; i++) {
                delayUntilNextConnect();
                failConnect();
            }
            assertThat(warnings()).hasSize(outage);
            assertThat(infos()).hasSize(outage - 1);

            delayUntilNextConnect();
            open();
            receive(HELLO);
            receive(RESUMED);
            assertThat(warnings()).hasSize(outage);
            assertThat(infos()).hasSize(outage).last().asString().contains("back");
        }
    }

    @ParameterizedTest
    @ValueSource(ints = { 4007, 4009 })
    void aSessionThatACloseEndsIsReported(int code) {
        becomeReady();

        close(code);

        assertThat(warnings()).singleElement().asString()
                .contains("messages may have been missed").contains(String.valueOf(code));
        delayUntilNextConnect();
        open();
        receive(HELLO);
        assertThat(infos()).isEmpty();
        receive(READY);
        assertThat(warnings()).hasSize(1);
        assertThat(infos()).hasSize(1);
    }

    @Test
    void aRejectedResumeIsReportedOnce() {
        becomeReady();
        loseAndReconnect(4000);
        receive(HELLO);

        for (int i = 0; i < 5; i++) {
            receive("{\"op\":9,\"d\":false}");
            delayUntilNextConnect();
            open();
            receive(HELLO);
        }

        assertThat(warnings()).singleElement().asString().contains("messages may have been missed");
        receive(READY);
        assertThat(infos()).hasSize(1);
    }

    @Test
    void aSessionGivenUpAfterThreeResumesIsReported() {
        becomeReady();
        for (int i = 0; i < 3; i++) {
            loseAndReconnect(4000);
            receive(HELLO);
        }
        assertThat(warnings()).as("the outage").hasSize(1).noneMatch(line -> line.contains("missed"));

        close(4000);

        assertThat(warnings()).hasSize(2).last().asString().contains("messages may have been missed");
    }

    @Test
    void aStartWithoutASessionLosesNone() {
        start();
        for (int i = 0; i < 3; i++) {
            open();
            receive(HELLO);
            receive("{\"op\":9,\"d\":false}");
            delayUntilNextConnect();
        }

        // the consumer that waits for the session fails with the reason
        assertThat(warnings()).isEmpty();
    }

    @Test
    void anUnexpectedFailureIsReportedWithItsClass() {
        becomeReady();
        transport.connection(0).failSends(new IllegalStateException(TOKEN + CONTENT));

        scheduler.advance(20_000);

        assertThat(warnings()).singleElement().asString().contains("java.lang.IllegalStateException");
    }

    @Test
    void anUnexpectedFailureThatRepeatsIsReportedOnce() {
        start("wss://not a host");

        scheduler.advance(10 * MINUTE);

        assertThat(events.log).hasSizeGreaterThan(10);
        assertThat(warnings()).singleElement().asString().contains("java.lang.IllegalArgumentException");
    }

    @Test
    void aUsedUpQuotaIsReportedOnce() {
        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 0, MINUTE));
        start();

        scheduler.advance(10 * MINUTE);
        assertThat(warnings()).singleElement().asString().contains("daily limit").contains("60 s");

        gatewayBot = CompletableFuture.completedFuture(gatewayBot(FIRST_URL, 1000, 0));
        delayUntilNextConnect();
        open();
        receive(HELLO);
        receive(READY);
        assertThat(infos()).hasSize(1);
    }

    @Test
    void theOwnStopIsQuiet() {
        becomeReady();

        gateway.stop();
        scheduler.advance(MINUTE);

        assertThat(log.all()).isEmpty();
    }

    private void failConnect() {
        transport.failConnect(new ConnectException("to wss://gateway.test" + QUERY + " with " + TOKEN));
        scheduler.advance(0);
    }

    private List<String> warnings() {
        return log.at(Level.WARN);
    }

    private List<String> infos() {
        return log.at(Level.INFO);
    }
}
