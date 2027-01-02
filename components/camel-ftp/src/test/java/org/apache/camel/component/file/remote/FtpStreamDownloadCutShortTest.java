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
package org.apache.camel.component.file.remote;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * A file that the server cuts short looks like a whole file to the route, which reads to the end of the stream. Only
 * the reply of the server tells, so the file must not be deleted or moved, as the rest of it would be lost.
 */
class FtpStreamDownloadCutShortTest extends CamelTestSupport {

    private final List<Throwable> failures = new CopyOnWriteArrayList<>();
    private final List<String> bodies = new CopyOnWriteArrayList<>();
    private FakeFtpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = new FakeFtpServer();
        // the failure of the commit, not of the route
        context.getRegistry().bind("failures", new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                failures.add(exception);
            }

            @Override
            public void handleException(String message, Throwable exception) {
                failures.add(exception);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                failures.add(exception);
            }
        });
    }

    @AfterEach
    void stopServer() throws Exception {
        server.close();
    }

    @ParameterizedTest
    @ValueSource(strings = { "delete=true", "move=done" })
    void fileStaysInPlace(String option) throws Exception {
        server.addFile("/inbox/a.txt", "Hello World!".getBytes(StandardCharsets.UTF_8));
        server.cutDownloadsShort();

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ftp://camel@127.0.0.1:" + server.port() + "/inbox?password=secret&passiveMode=true&stepwise=false"
                     + "&streamDownload=true&initialDelay=0&delay=60000&onCompletionExceptionHandler=#failures&" + option)
                        .noStreamCaching()
                        .process(e -> bodies.add(e.getMessage().getBody(String.class)));
            }
        });

        // the commit has run when its failure is reported
        await().atMost(20, TimeUnit.SECONDS).until(() -> !failures.isEmpty());

        assertEquals(List.of("Hello "), bodies, "The route should get what the server has sent");
        GenericFileOperationFailedException failure
                = assertInstanceOf(GenericFileOperationFailedException.class, failures.get(0));
        assertEquals(426, failure.getCode());
        assertEquals(Set.of("/inbox/a.txt"), server.files().keySet(), "The file should stay in place");
    }
}
