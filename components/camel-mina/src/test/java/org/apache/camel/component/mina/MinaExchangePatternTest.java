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
package org.apache.camel.component.mina;

import org.apache.camel.Consumer;
import org.apache.camel.ExchangePattern;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MinaExchangePatternTest extends CamelTestSupport {

    @Test
    void syncTrueGivesInOut() {
        assertEquals(ExchangePattern.InOut, endpoint("sync=true").getExchangePattern());
    }

    @Test
    void syncFalseInTheUriGivesInOnly() {
        assertEquals(ExchangePattern.InOnly, endpoint("sync=false").getExchangePattern());
    }

    @Test
    void exchangePatternInTheUriTakesPrecedenceOverSync() {
        assertEquals(ExchangePattern.InOut, endpoint("sync=false&exchangePattern=InOut").getExchangePattern());
        assertEquals(ExchangePattern.InOnly, endpoint("sync=true&exchangePattern=InOnly").getExchangePattern());
    }

    @Test
    void consumerKeepsTheExchangePatternOfTheEndpoint() throws Exception {
        MinaEndpoint endpoint = endpoint("sync=false&textline=true");
        Consumer consumer = endpoint.createConsumer(exchange -> {
        });
        try {
            assertEquals(ExchangePattern.InOnly, endpoint.getExchangePattern());
        } finally {
            consumer.close();
        }
    }

    private MinaEndpoint endpoint(String options) {
        // the endpoints are only created, never started, so the port is not bound
        return context.getEndpoint("mina:tcp://localhost:12345?" + options, MinaEndpoint.class);
    }
}
