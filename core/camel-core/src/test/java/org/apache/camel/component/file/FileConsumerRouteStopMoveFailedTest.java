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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.camel.CamelExchangeException;
import org.apache.camel.ContextTestSupport;
import org.apache.camel.Exchange;
import org.apache.camel.Processor;
import org.apache.camel.RouteStoppingException;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.support.KeyValueIdempotentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CAMEL-28794: nothing failed in a route that is stopped while it processes a file, so the file is not moved to
 * moveFailed. It stays in place, and is consumed again when the route is started again.
 */
public class FileConsumerRouteStopMoveFailedTest extends ContextTestSupport {

    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch proceed = new CountDownLatch(1);
    private final AtomicBoolean interrupted = new AtomicBoolean();
    private final AtomicInteger polled = new AtomicInteger();

    @AfterEach
    public void releaseStep() {
        proceed.countDown();
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    public void testCutOffFileStaysInPlaceAndIsConsumedAfterRestart() throws Exception {
        startRoute("?moveFailed=error", false);
        cutOff();

        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("error/hello.txt"));

        assertConsumedAfterRestart();
        assertFileExists(testFile(".camel/hello.txt"));
    }

    @Test
    public void testCutOffFileStaysInPlaceWithDelete() throws Exception {
        startRoute("?delete=true&moveFailed=error", false);
        cutOff();

        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("error/hello.txt"));
    }

    @Test
    public void testCutOffInsideSplitStaysInPlace() throws Exception {
        startRoute("?moveFailed=error", true);
        cutOff();

        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("error/hello.txt"));
    }

    @Test
    public void testCutOffFileIsConsumedAgainWhenReadLockKeyIsKeptOnRollback() throws Exception {
        // a rollback would confirm the key, and the file would never be consumed again
        context.getRegistry().bind("repo", new KeyValueIdempotentRepository());
        startRoute("?readLock=idempotent&idempotentRepository=#repo&readLockRemoveOnRollback=false", false);
        cutOff();

        assertConsumedAfterRestart();
    }

    @Test
    public void testCutOffFileWithPreMoveIsMovedBackByMoveFailed() throws Exception {
        // the documented way to have a pre moved file consumed again: without it, the file is left in the preMove folder
        startRoute("?preMove=inprogress&moveFailed=RAW(${file:onlyname})", false);
        cutOff();

        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("inprogress/hello.txt"));
        assertConsumedAfterRestart();
    }

    @Test
    public void testStepInterruptedByTheStopStaysInPlace() throws Exception {
        startRoute("?moveFailed=error", false, e -> {
            started.countDown();
            try {
                proceed.await();
            } catch (InterruptedException ie) {
                interrupted.set(true);
                throw ie;
            }
        });
        cutOff();
        assertTrue(interrupted.get(), "the stop must interrupt the step");

        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("error/hello.txt"));
        assertConsumedAfterRestart();
    }

    @Test
    public void testStepThatWrapsTheInterruptOfTheStopStaysInPlace() throws Exception {
        startRoute("?moveFailed=error", false, e -> {
            started.countDown();
            try {
                proceed.await();
            } catch (InterruptedException ie) {
                interrupted.set(true);
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while calling a service", ie);
            }
        });
        cutOff();
        assertTrue(interrupted.get(), "the stop must interrupt the step");

        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("error/hello.txt"));
        assertConsumedAfterRestart();
    }

    @Test
    public void testInterruptWithoutStopIsMovedToMoveFailed() throws Exception {
        // the route is not being stopped, so something else interrupted the step, which is a failure
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri("?moveFailed=error&initialDelay=0&delay=10")).routeId("foo")
                        .process(e -> {
                            throw new InterruptedException("Forced");
                        });
            }
        });
        context.start();
        template.sendBodyAndHeader(atomicFileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertFileExists(testFile("error/hello.txt")));
        assertFileNotExists(testFile("hello.txt"));
    }

    @Test
    public void testCutOffByStopOfCalledRouteIsConsumedAtNextPoll() throws Exception {
        // the route of the file keeps running, so the file is consumed again without a restart of it
        startRouteThatCalls("direct:called");
        cutOff("called");

        // the second attempt waits in direct for the consumer, so the first one was cut off and released the file
        await().atMost(20, TimeUnit.SECONDS).until(() -> polled.get() > 1);
        assertEquals(0, getMockEndpoint("mock:result").getReceivedCounter(), "the exchange must be cut off");
        assertFileNotExists(testFile("error/hello.txt"));

        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello World");
        context.getRouteController().startRoute("called");
        mock.assertIsSatisfied();

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertFileExists(testFile(".camel/hello.txt")));
        assertFileNotExists(testFile("error/hello.txt"));
        assertEquals(2, polled.get(), "the file must be consumed again from the start of its route");
    }

    @Test
    public void testCalledRouteThatStaysStoppedMovesToMoveFailed() throws Exception {
        // the first attempt is cut off, but the next one fails, as there is no route to call, so there is no endless retry
        startRouteThatCalls("direct:called?block=false");
        cutOff("called");

        await().atMost(20, TimeUnit.SECONDS).untilAsserted(() -> assertFileExists(testFile("error/hello.txt")));
        assertFileNotExists(testFile("hello.txt"));
        assertEquals(2, polled.get(), "the cut-off file must be consumed again, and then fail");
    }

    @Test
    public void testContextStopLeavesFileInPlace() throws Exception {
        context.getShutdownStrategy().setTimeout(100);
        context.getShutdownStrategy().setTimeUnit(TimeUnit.MILLISECONDS);
        startRoute("?moveFailed=error", false, e -> {
            started.countDown();
            try {
                proceed.await();
            } catch (InterruptedException ie) {
                interrupted.set(true);
                throw ie;
            }
        });
        FileEndpoint endpoint = (FileEndpoint) context.getRoute("foo").getEndpoint();
        template.sendBodyAndHeader(atomicFileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");
        assertTrue(started.await(20, TimeUnit.SECONDS), "the file must be in flight");
        String name = testFile("hello.txt").toFile().getPath();

        context.stop();

        await().atMost(20, TimeUnit.SECONDS).until(() -> !endpoint.getInProgressRepository().contains(name));
        assertTrue(interrupted.get(), "the stop must interrupt the step");
        assertFileExists(testFile("hello.txt"));
        assertFileNotExists(testFile("error/hello.txt"));
    }

    @Test
    public void testDoneFileIsKeptForCutOffFile() throws Exception {
        context.start();
        template.sendBodyAndHeader(fileUri(), "", Exchange.FILE_NAME, "hello.txt.done");
        startRoute("?doneFileName=RAW(${file:name}.done)&moveFailed=error", false);
        cutOff();

        assertFileExists(testFile("hello.txt.done"));
        assertConsumedAfterRestart();
    }

    @Test
    public void testSharedDoneFileIsKeptForCutOffFileWhenTheLastFileCompletesLater() {
        context.start();
        template.sendBodyAndHeader(fileUri(), "A", Exchange.FILE_NAME, "a.txt");
        template.sendBodyAndHeader(fileUri(), "B", Exchange.FILE_NAME, "b.txt");
        template.sendBodyAndHeader(fileUri(), "", Exchange.FILE_NAME, "ready");

        FileEndpoint endpoint = context.getEndpoint(fileUri("?doneFileName=ready&moveFailed=error"), FileEndpoint.class);
        FileConsumer consumer = createConsumer(endpoint);
        GenericFileKeptDoneFiles.Batch batch = new GenericFileKeptDoneFiles().batch();

        complete(endpoint, consumer, "a.txt", batch, false, new RouteStoppingException("stopping"));
        complete(endpoint, consumer, "b.txt", batch, true, null);

        assertFileExists(testFile("a.txt"));
        assertFileExists(testFile("ready"));
    }

    @Test
    public void testPollEnrichReadLockKeyIsRemovedWhenCutOff() throws Exception {
        // the strategy returns the original exchange, which does not have the properties of the polled exchange
        KeyValueIdempotentRepository repo = new KeyValueIdempotentRepository();
        context.getRegistry().bind("repo", repo);
        String uri = fileUri("?readLock=idempotent&idempotentRepository=#repo&moveFailed=error&initialDelay=0&delay=10");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:enrich").pollEnrich(uri, 20000, (oldExchange, newExchange) -> oldExchange)
                        .process(e -> {
                            throw new RouteStoppingException("stopping");
                        });
            }
        });
        context.start();
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");
        String key = testFile("hello.txt").toFile().getPath();

        Exchange out = template.request("direct:enrich", e -> {
        });

        assertInstanceOf(RouteStoppingException.class, out.getException());
        assertFileExists(testFile("hello.txt"));
        // the key can be added again, so the file is not locked
        assertTrue(repo.add(key), "the read lock key must be removed");
    }

    @Test
    public void testFailedFileIsMovedToMoveFailed() {
        assertMovedToMoveFailed(new IllegalArgumentException("Forced"));
    }

    @Test
    public void testFailureWithSuppressedCutOffIsMovedToMoveFailed() {
        // such as a parallel multicast where a branch failed, and another was cut off
        IllegalArgumentException failure = new IllegalArgumentException("Forced");
        failure.addSuppressed(new RouteStoppingException("stopping"));
        assertMovedToMoveFailed(failure);
    }

    @Test
    public void testCutOffWithSuppressedFailureIsMovedToMoveFailed() {
        RouteStoppingException cutOff = new RouteStoppingException("stopping");
        cutOff.addSuppressed(new IllegalArgumentException("Forced"));
        assertMovedToMoveFailed(cutOff);
        assertMovedToMoveFailed(new CamelExchangeException("wrapped", context.getEndpoint("mock:a").createExchange(), cutOff));
    }

    @Test
    public void testCutOffWrappedWithSuppressedFailureIsMovedToMoveFailed() {
        // such as a split that is cut off, and then a doFinally that fails
        Exception wrapper = new CamelExchangeException(
                "wrapped", context.getEndpoint("mock:a").createExchange(), new RouteStoppingException("stopping"));
        wrapper.addSuppressed(new IllegalArgumentException("Forced"));
        assertMovedToMoveFailed(wrapper);
    }

    @Test
    public void testFailureWithCircularSuppressedIsMovedToMoveFailed() {
        // such as a doFinally that fails with an exception that wraps the failure
        IllegalArgumentException failure = new IllegalArgumentException("Forced");
        failure.addSuppressed(new IllegalStateException("Cleanup failed", failure));
        assertMovedToMoveFailed(failure);
    }

    private void complete(
            FileEndpoint endpoint, FileConsumer consumer, String name, GenericFileKeptDoneFiles.Batch batch, boolean last,
            Exception failure) {
        GenericFile<File> file = FileConsumer.asGenericFile(
                endpoint.getConfiguration().getDirectory(), testFile(name).toFile(), null, false);
        Exchange exchange = endpoint.createExchange(file);
        exchange.setException(failure);
        GenericFileOnCompletion<File> onCompletion = new GenericFileOnCompletion<>(
                endpoint, consumer.operations, consumer.processStrategy, file, file.getAbsoluteFilePath());
        onCompletion.setKeptDoneFiles(batch);
        onCompletion.setLastOfDoneFile(last);
        onCompletion.onCompletion(exchange);
    }

    private void assertMovedToMoveFailed(Exception failure) {
        context.start();
        template.sendBodyAndHeader(fileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");

        FileEndpoint endpoint = context.getEndpoint(fileUri("?moveFailed=error"), FileEndpoint.class);
        FileConsumer consumer = createConsumer(endpoint);
        GenericFile<File> file = FileConsumer.asGenericFile(
                endpoint.getConfiguration().getDirectory(), testFile("hello.txt").toFile(), null, false);
        Exchange exchange = endpoint.createExchange(file);
        exchange.setException(failure);

        new GenericFileOnCompletion<>(
                endpoint, consumer.operations, consumer.processStrategy, file, file.getAbsoluteFilePath())
                .onFailure(exchange);

        assertFileNotExists(testFile("hello.txt"));
        assertFileExists(testFile("error/hello.txt"));
    }

    private FileConsumer createConsumer(FileEndpoint endpoint) {
        try {
            return (FileConsumer) endpoint.createConsumer(e -> {
            });
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private void startRoute(String options, boolean split) throws Exception {
        startRoute(options, split, this::block);
    }

    private void startRoute(String options, boolean split, Processor step) throws Exception {
        String uri = fileUri(options + "&initialDelay=0&delay=10");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                if (split) {
                    from(uri).routeId("foo")
                            .split(body().tokenize(" ")).stopOnException()
                            .process(step).to("mock:result")
                            .end();
                } else {
                    from(uri).routeId("foo")
                            .process(step).to("mock:result");
                }
            }
        });
        context.start();
    }

    private void startRouteThatCalls(String called) throws Exception {
        String uri = fileUri("?moveFailed=error&initialDelay=0&delay=10");
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(uri).routeId("foo")
                        .process(e -> polled.incrementAndGet())
                        .to(called);

                from("direct:called").routeId("called")
                        .process(FileConsumerRouteStopMoveFailedTest.this::block).to("mock:result");
            }
        });
        context.start();
    }

    /** Blocks until the route is stopped, also when the forced stop interrupts the thread. */
    private void block(Exchange exchange) {
        started.countDown();
        boolean interrupted = false;
        while (true) {
            try {
                proceed.await();
                break;
            } catch (InterruptedException e) {
                interrupted = true;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void cutOff() throws Exception {
        cutOff("foo");

        // the file is released, or moved, before the exchange is no longer in flight
        await().atMost(20, TimeUnit.SECONDS).until(() -> context.getInflightRepository().size() == 0);
        assertEquals(0, getMockEndpoint("mock:result").getReceivedCounter(), "the exchange must be cut off");
    }

    private void cutOff(String routeId) throws Exception {
        template.sendBodyAndHeader(atomicFileUri(), "Hello World", Exchange.FILE_NAME, "hello.txt");
        assertTrue(started.await(20, TimeUnit.SECONDS), "the file must be in flight");

        // the exchange is still in flight at the timeout, so the stop is forced
        context.getRouteController().stopRoute(routeId, 100, TimeUnit.MILLISECONDS);
        proceed.countDown();
    }

    private void assertConsumedAfterRestart() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("Hello World");
        context.getRouteController().startRoute("foo");
        mock.assertIsSatisfied();
        await().atMost(20, TimeUnit.SECONDS).until(() -> context.getInflightRepository().size() == 0);
    }
}
