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
package org.apache.camel.component.azure.storage.queue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.azure.core.http.HttpHeaderName;
import com.azure.core.http.HttpHeaders;
import com.azure.core.http.HttpResponse;
import com.azure.core.http.rest.PagedIterable;
import com.azure.core.util.BinaryData;
import com.azure.storage.queue.QueueClient;
import com.azure.storage.queue.QueueServiceClient;
import com.azure.storage.queue.models.QueueErrorCode;
import com.azure.storage.queue.models.QueueMessageItem;
import com.azure.storage.queue.models.QueueStorageException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The consumer of a queue that does not exist logs a WARN once, and again only after the queue existed in between.
 */
class QueueConsumerQueueNotFoundTest extends CamelTestSupport {

    @BindToRegistry("serviceClient")
    private final QueueServiceClient serviceClient = mock(QueueServiceClient.class);

    private final QueueClient queueClient = mock(QueueClient.class);
    private final AtomicInteger polls = new AtomicInteger();
    private WarnCapture capture;

    @Override
    protected void setupResources() throws Exception {
        // attach the appender only once log4j has started, or a log4j start of another test drops it
        Logger logger = (Logger) LogManager.getLogger(QueueConsumer.class);
        await().atMost(30, TimeUnit.SECONDS).until(logger.getContext()::isStarted);
        capture = new WarnCapture(logger);

        when(serviceClient.getQueueClient("missing")).thenReturn(queueClient);
        // the queue does not exist for the first 3 polls, then has one message, then is deleted
        when(queueClient.receiveMessages(any(), any(), any(), any())).thenAnswer(invocation -> {
            int poll = polls.incrementAndGet();
            if (poll <= 3 || poll > 4) {
                throw queueNotFound();
            }
            PagedIterable<QueueMessageItem> page = mock();
            QueueMessageItem item = new QueueMessageItem().setMessageId("m-1").setPopReceipt("r-1")
                    .setBody(BinaryData.fromString("hello"));
            when(page.stream()).thenAnswer(i -> List.of(item).stream());
            return page;
        });
    }

    @AfterEach
    void removeCapture() {
        if (capture != null) {
            capture.close();
        }
    }

    @Test
    void warnsOnceWhileTheQueueDoesNotExist() throws Exception {
        MockEndpoint mock = getMockEndpoint("mock:result");
        mock.expectedBodiesReceived("hello");

        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("azure-storage-queue://account/missing?serviceClient=#serviceClient&delay=20&initialDelay=0")
                        .convertBodyTo(String.class)
                        .to("mock:result");
            }
        });

        mock.assertIsSatisfied();
        // many polls after the queue is gone again
        await().atMost(20, TimeUnit.SECONDS).until(() -> polls.get() >= 10);

        // one WARN for the polls 1-3, and one for the polls from 5 on
        List<LogEvent> warnings = capture.events;
        assertEquals(2, warnings.size(), warnings.toString());
        assertTrue(warnings.get(0).getMessage().getFormattedMessage().contains("The queue missing does not exist"),
                warnings.get(0).getMessage().getFormattedMessage());
    }

    private static QueueStorageException queueNotFound() {
        HttpResponse response = mock(HttpResponse.class);
        when(response.getStatusCode()).thenReturn(404);
        when(response.getHeaders()).thenReturn(new HttpHeaders()
                .set(HttpHeaderName.fromString("x-ms-error-code"), QueueErrorCode.QUEUE_NOT_FOUND.toString()));
        return new QueueStorageException("The specified queue does not exist.", response, null);
    }

    /**
     * Captures the WARN events of the logger of the consumer while it is open.
     */
    private static final class WarnCapture extends AbstractAppender implements AutoCloseable {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();
        private final Logger logger;

        WarnCapture(Logger logger) {
            super("WarnCapture-QueueConsumer", null, null, true, Property.EMPTY_ARRAY);
            this.logger = logger;
            start();
            logger.addAppender(this);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == Level.WARN) {
                events.add(event.toImmutable());
            }
        }

        @Override
        public void close() {
            logger.removeAppender(this);
            stop();
        }
    }
}
