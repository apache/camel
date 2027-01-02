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

import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.Exchange;
import org.apache.camel.Ordered;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.GenericFileOperationFailedException;
import org.apache.camel.spi.ExceptionHandler;
import org.apache.camel.support.SynchronizationAdapter;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.camel.util.ObjectHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The reply of the server to a streamed download must be read before the done file is deleted. Otherwise another
 * command takes the reply: with sendNoop=false the delete does, so a file that the server cut short looks like a whole
 * file and is moved, and with sendNoop=true the noop does, and the consumer then waits for a reply until soTimeout. In
 * both cases the done file is gone although the file must be polled again.
 */
class FtpStreamDownloadDoneFileTest extends CamelTestSupport {

    private final List<Throwable> failures = new CopyOnWriteArrayList<>();
    private final List<String> completed = new CopyOnWriteArrayList<>();
    private FakeFtpServer server;

    @BeforeEach
    void startServer() throws Exception {
        server = new FakeFtpServer();
        // the failure of the commit or rollback, not of the route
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
    @CsvSource({ "delete=true,true", "delete=true,false", "move=done,true", "move=done,false" })
    void fileCutShortStaysWithItsDoneFile(String option, boolean sendNoop) throws Exception {
        addFiles("a.txt", "a.txt.done");
        server.cutDownloadsShort();

        addRoute("doneFileName=${file:name}.done&sendNoop=" + sendNoop + "&" + option, false);

        awaitCompleted("a.txt");
        assertCutShortReportedOnce();
        assertEquals(Set.of("/inbox/a.txt", "/inbox/a.txt.done"), server.files().keySet());
    }

    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void fileCutShortStaysWithItsDoneFileWhenTheRouteFails(boolean sendNoop) throws Exception {
        addFiles("a.txt", "a.txt.done");
        server.cutDownloadsShort();

        addRoute("doneFileName=${file:name}.done&moveFailed=failed&sendNoop=" + sendNoop, true);

        awaitCompleted("a.txt");
        assertCutShortReportedOnce();
        assertEquals(Set.of("/inbox/a.txt", "/inbox/a.txt.done"), server.files().keySet());
    }

    @Test
    void wholeFileIsMovedAndItsDoneFileDeleted() throws Exception {
        addFiles("a.txt", "a.txt.done");

        addRoute("doneFileName=${file:name}.done&move=done", false);

        awaitCompleted("a.txt");
        assertEquals(List.of(), failures);
        assertEquals(Set.of("/inbox/done/a.txt"), server.files().keySet());
    }

    @Test
    void sharedDoneFileStaysForTheFileCutShort() throws Exception {
        // the last file of the poll is fine, and must not delete the done file that the first one still needs
        addFiles("a.txt", "b.txt", "ready");
        server.cutDownloadsShort(path -> path.endsWith("a.txt"));

        addRoute("doneFileName=ready&move=done&sortBy=file:name", false);

        awaitCompleted("a.txt", "b.txt");
        assertCutShortReportedOnce();
        assertEquals(Set.of("/inbox/a.txt", "/inbox/done/b.txt", "/inbox/ready"), server.files().keySet());
    }

    @Test
    void fileCutShortIsConsumedByTheNextPoll() throws Exception {
        addFiles("a.txt", "b.txt", "ready");
        AtomicBoolean cut = new AtomicBoolean();
        server.cutDownloadsShort(path -> path.endsWith("a.txt") && cut.compareAndSet(false, true));

        addRoute("doneFileName=ready&move=done&sortBy=file:name&delay=500", false);

        // the done file is deleted before the last file is moved
        await().atMost(30, TimeUnit.SECONDS).until(() -> server.files().keySet()
                .equals(Set.of("/inbox/done/a.txt", "/inbox/done/b.txt")));
        assertCutShortReportedOnce();
    }

    @Test
    void fileStaysWithItsDoneFileWhenTheServerDoesNotReply() throws Exception {
        addFiles("a.txt", "a.txt.done");
        server.stallOn(command -> command.startsWith("RETR"), FakeFtpServer.Stall.MID_TRANSFER);

        // the route does not read the file, so only the reply to the download is missing
        addRoute("doneFileName=${file:name}.done&move=done&soTimeout=2000", false, false);

        awaitCompleted("a.txt");
        assertEquals(1, failures.size(), () -> "The timeout should be reported once: " + failures);
        assertNotNull(ObjectHelper.getException(SocketTimeoutException.class, failures.get(0)));
        assertEquals(List.of(), server.commandsOnSilentConnections(), "No command should wait for the server again");
        assertEquals(Set.of("/inbox/a.txt", "/inbox/a.txt.done"), server.files().keySet());
    }

    private void addFiles(String... names) {
        for (String name : names) {
            server.addFile("/inbox/" + name, "Hello World!".getBytes(StandardCharsets.UTF_8));
        }
    }

    private void addRoute(String options, boolean fail) throws Exception {
        addRoute(options, fail, true);
    }

    private void addRoute(String options, boolean fail, boolean read) throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("ftp://camel@127.0.0.1:" + server.port() + "/inbox?password=secret&passiveMode=true&stepwise=false"
                     + "&streamDownload=true&initialDelay=0"
                // a file that is left in place is not polled again, unless the test wants it
                     + (options.contains("delay=") ? "" : "&delay=60000")
                     + "&onCompletionExceptionHandler=#failures&" + options)
                        .noStreamCaching()
                        .process(e -> {
                            String name = e.getMessage().getHeader(Exchange.FILE_NAME_ONLY, String.class);
                            // runs after the file is moved or deleted, or has failed to
                            e.getExchangeExtension().addOnCompletion(new SynchronizationAdapter() {
                                @Override
                                public void onDone(Exchange exchange) {
                                    completed.add(name);
                                }

                                @Override
                                public int getOrder() {
                                    return Ordered.LOWEST;
                                }
                            });
                            if (read) {
                                e.getMessage().getBody(String.class);
                            }
                            if (fail) {
                                throw new IllegalStateException("Forced");
                            }
                        });
            }
        });
    }

    private void awaitCompleted(String... names) {
        await().atMost(30, TimeUnit.SECONDS).until(() -> completed.size() == names.length);
        assertEquals(List.of(names), completed);
    }

    private void assertCutShortReportedOnce() {
        assertEquals(1, failures.size(), () -> "The cut download should be reported once: " + failures);
        assertEquals(426,
                assertInstanceOf(GenericFileOperationFailedException.class, failures.get(0)).getCode());
    }
}
