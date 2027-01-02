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
package org.apache.camel.component.file;

import java.io.File;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.spi.ExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * CAMEL-29158: when the retrieved file cannot be released, for example as its download failed, the file and its done
 * file stay to be polled again. A stream only fails the first time it is closed (such as those of the SFTP components),
 * so the file must not be moved or deleted because a second release succeeds.
 */
public class FileDoneFileReleaseFailureTest extends ContextTestSupport {

    private final List<Throwable> reported = new CopyOnWriteArrayList<>();
    private final GenericFileOperationFailedException failure = new GenericFileOperationFailedException("Forced");

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @BeforeEach
    public void bindExceptionHandler() {
        context.getRegistry().bind("reported", new ExceptionHandler() {
            @Override
            public void handleException(Throwable exception) {
                reported.add(exception);
            }

            @Override
            public void handleException(String message, Throwable exception) {
                reported.add(exception);
            }

            @Override
            public void handleException(String message, Exchange exchange, Throwable exception) {
                reported.add(exception);
            }
        });
    }

    @ParameterizedTest
    @ValueSource(strings = { "move=done", "delete=true" })
    public void testCommit(String option) throws Exception {
        complete(option, null);

        assertStaysWithDoneFile();
    }

    @ParameterizedTest
    @ValueSource(strings = { "moveFailed=error", "moveFailed=error&delete=true" })
    public void testRollback(String option) throws Exception {
        complete(option, new IllegalArgumentException("Forced"));

        assertStaysWithDoneFile();
        assertFileNotExists(testFile("error/hello.txt"));
    }

    @Test
    public void testPreMove() throws Exception {
        // the file is no longer where it is polled from, so its done file must not stay for a later file of that name
        complete("preMove=work&move=done", null);

        assertEquals(List.of(failure), reported, "The failure should be reported once");
        assertFileExists(testFile("work/hello.txt"));
        assertFileNotExists(testFile("hello.txt.done"));
        assertFileNotExists(testFile("hello.txt" + FileComponent.DEFAULT_LOCK_FILE_POSTFIX));
    }

    @Test
    public void testWithoutFailure() throws Exception {
        // the same setup moves the file and deletes the done file when the release does not fail
        complete("move=done", null, false);

        assertEquals(List.of(), reported);
        assertFileExists(testFile("done/hello.txt"));
        assertFileNotExists(testFile("hello.txt.done"));
        assertFileNotExists(testFile("hello.txt" + FileComponent.DEFAULT_LOCK_FILE_POSTFIX));
    }

    private void assertStaysWithDoneFile() {
        assertEquals(List.of(failure), reported, "The failure should be reported once");
        assertFileExists(testFile("hello.txt"));
        assertFileExists(testFile("hello.txt.done"));
        // the read lock must be released, or the file is not polled again
        assertFileNotExists(testFile("hello.txt" + FileComponent.DEFAULT_LOCK_FILE_POSTFIX));
    }

    private void complete(String option, Exception routeFailure) throws Exception {
        complete(option, routeFailure, true);
    }

    @SuppressWarnings("unchecked")
    private void complete(String option, Exception routeFailure, boolean failRelease) throws Exception {
        context.start();
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");
        template.sendBodyAndHeader(fileUri(), "", Exchange.FILE_NAME, "hello.txt.done");

        FileEndpoint endpoint = context.getEndpoint(
                fileUri("?doneFileName=${file:name}.done&readLock=markerFile&onCompletionExceptionHandler=#reported&" + option),
                FileEndpoint.class);
        FileConsumer consumer = (FileConsumer) endpoint.createConsumer(e -> {
        });
        FileOperations operations = new FileOperations(endpoint) {
            private boolean released;

            @Override
            public void releaseRetrievedFileResources(Exchange exchange) {
                if (failRelease && !released) {
                    released = true;
                    throw failure;
                }
            }
        };
        GenericFile<File> file = FileConsumer.asGenericFile(
                endpoint.getConfiguration().getDirectory(), testFile("hello.txt").toFile(), null, false);
        Exchange exchange = endpoint.createExchange(file);
        consumer.processStrategy.begin(operations, endpoint, exchange, file);
        assertFileExists(testFile("hello.txt" + FileComponent.DEFAULT_LOCK_FILE_POSTFIX));
        exchange.setException(routeFailure);

        // preMove binds the moved file to the exchange
        GenericFile<File> target = (GenericFile<File>) exchange.getProperty(FileComponent.FILE_EXCHANGE_FILE);
        new GenericFileOnCompletion<>(
                endpoint, operations, consumer.processStrategy, target, testFile("hello.txt").toFile().getAbsolutePath())
                .onCompletion(exchange);
    }
}
