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

import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * streamDownload cannot be used with stepwise for ftp: the consumer fails at start, before it connects.
 */
public class FtpConsumerStreamDownloadStepwiseTest extends CamelTestSupport {

    @Test
    public void testStreamDownloadWithStepwiseFailsAtStart() throws Exception {
        // the consumer fails before it connects, so the host (a reserved .invalid name) is never contacted
        Endpoint endpoint = context.getEndpoint("ftp://camel.invalid/inbox?streamDownload=true&autoCreate=false");
        Consumer consumer = endpoint.createConsumer(exchange -> {
        });
        try {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class, consumer::start);
            assertTrue(e.getMessage().contains("set stepwise=false to use streamDownload"), e.getMessage());
        } finally {
            consumer.stop();
        }
    }
}
