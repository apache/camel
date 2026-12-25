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
package org.apache.camel.component.azure.storage.blob;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import com.azure.storage.blob.BlobServiceClient;
import org.apache.camel.BindToRegistry;
import org.apache.camel.builder.RouteBuilder;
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
import static org.mockito.Mockito.mock;

/**
 * A producer with blobName set and the default operation listBlobContainers logs a WARN at start.
 */
class BlobProducerBlobNameDefaultOperationTest extends CamelTestSupport {

    @BindToRegistry("serviceClient")
    private final BlobServiceClient serviceClient = mock(BlobServiceClient.class);

    private WarnCapture capture;

    @Override
    protected void setupResources() throws Exception {
        // attach the appender only once log4j has started, or a log4j start of another test drops it
        Logger logger = (Logger) LogManager.getLogger(BlobProducer.class);
        await().atMost(30, TimeUnit.SECONDS).until(logger.getContext()::isStarted);
        capture = new WarnCapture(logger);
    }

    @AfterEach
    void removeCapture() {
        if (capture != null) {
            capture.close();
        }
    }

    @Test
    void warnsWhenBlobNameIsSetWithTheDefaultOperation() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("defaultOperation")
                        .to("azure-storage-blob://camelazure/container?blobName=file.txt&serviceClient=#serviceClient");
            }
        });

        assertTrue(context.getRouteController().getRouteStatus("defaultOperation").isStarted());
        List<LogEvent> warnings = capture.events;
        assertEquals(1, warnings.size(), warnings.toString());
        String message = warnings.get(0).getMessage().getFormattedMessage();
        assertTrue(message.contains("blobName option set, but its operation is listBlobContainers"), message);
        assertTrue(message.contains("getBlob or uploadBlockBlob"), message);
    }

    @Test
    void noWarnWithAnOperationOnABlob() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("getBlob")
                        .to("azure-storage-blob://camelazure/container?blobName=file.txt&operation=getBlob"
                            + "&serviceClient=#serviceClient");
                from("direct:list").routeId("listContainers")
                        .to("azure-storage-blob://camelazure/container?serviceClient=#serviceClient");
            }
        });

        assertTrue(context.getRouteController().getRouteStatus("getBlob").isStarted());
        assertTrue(context.getRouteController().getRouteStatus("listContainers").isStarted());
        assertTrue(capture.events.isEmpty(), capture.events.toString());
    }

    /**
     * Captures the WARN events of the logger of the producer while it is open.
     */
    private static final class WarnCapture extends AbstractAppender implements AutoCloseable {
        private final List<LogEvent> events = new CopyOnWriteArrayList<>();
        private final Logger logger;

        WarnCapture(Logger logger) {
            super("WarnCapture-BlobProducer", null, null, true, Property.EMPTY_ARRAY);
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
