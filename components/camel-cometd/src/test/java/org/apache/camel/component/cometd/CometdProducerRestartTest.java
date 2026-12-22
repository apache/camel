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
package org.apache.camel.component.cometd;

import org.apache.camel.component.cometd.CometdProducer.ProducerService;
import org.apache.camel.test.AvailablePortFinder;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.cometd.server.BayeuxServerImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The server of a host and port is stopped with its last producer or consumer: a restarted producer must publish with a
 * service of the new server, not with the one of before the stop.
 */
public class CometdProducerRestartTest extends CamelTestSupport {

    @RegisterExtension
    AvailablePortFinder.Port port = AvailablePortFinder.find();

    @Test
    void testRestartedProducerUsesTheNewServer() throws Exception {
        CometdEndpoint endpoint
                = context.getEndpoint("cometd://127.0.0.1:" + port.getPort() + "/service/test", CometdEndpoint.class);
        CometdProducer producer = (CometdProducer) endpoint.createProducer();

        producer.start();
        ProducerService oldService = producer.getProducerService();
        BayeuxServerImpl oldBayeux = producer.getBayeux();
        assertSame(oldBayeux, oldService.getBayeux());

        producer.stop();
        assertNull(producer.getProducerService());
        assertFalse(oldService.getLocalSession().isConnected());

        producer.start();
        try {
            assertNotNull(producer.getProducerService());
            assertNotSame(oldBayeux, producer.getBayeux());
            assertSame(producer.getBayeux(), producer.getProducerService().getBayeux());
        } finally {
            producer.stop();
        }
    }
}
