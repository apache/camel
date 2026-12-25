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
package org.apache.camel.component.optaplanner;

import org.apache.camel.Exchange;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Without a SolverManager and without a configFile, the producer fails with a clear message instead of a
 * NullPointerException.
 */
class OptaPlannerMissingConfigFileTest {

    @Test
    void nullConfigFileFailsWithClearMessage() throws Exception {
        assertMissingConfigFileFails(null);
    }

    @Test
    void blankConfigFileFailsWithClearMessage() throws Exception {
        assertMissingConfigFileFails("  ");
    }

    private static void assertMissingConfigFileFails(String configFile) throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            OptaPlannerConfiguration configuration = new OptaPlannerConfiguration();
            configuration.setConfigFile(configFile);
            OptaPlannerEndpoint endpoint = new OptaPlannerEndpoint("optaplanner:test", null, configuration);
            endpoint.setCamelContext(context);
            endpoint.start();

            OptaPlannerProducer producer = new OptaPlannerProducer(endpoint, configuration);
            Exchange exchange = new DefaultExchange(context);
            exchange.getIn().setBody(new Object());

            producer.process(exchange, doneSync -> {
            });

            Exception exception = assertInstanceOf(IllegalArgumentException.class, exchange.getException());
            assertTrue(exception.getMessage().contains("A SolverManager or the configFile option is required"),
                    exception.getMessage());
        }
    }
}
