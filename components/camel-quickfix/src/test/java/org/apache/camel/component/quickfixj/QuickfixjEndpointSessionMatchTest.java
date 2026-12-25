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
package org.apache.camel.component.quickfixj;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import quickfix.Message;
import quickfix.SessionID;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class QuickfixjEndpointSessionMatchTest extends CamelTestSupport {

    private final SessionID qualifierOne = new SessionID("FIX.4.4", "MARKET", "TRADER", "q1");
    private final SessionID qualifierTwo = new SessionID("FIX.4.4", "MARKET", "TRADER", "q2");
    private final SessionID noQualifier = new SessionID("FIX.4.4", "MARKET", "TRADER");
    private QuickfixjEndpoint endpoint;
    private QuickfixjConsumer consumer;

    @AfterEach
    public void stopConsumer() {
        if (consumer != null) {
            consumer.stop();
        }
    }

    @Test
    public void consumerWithSessionQualifierReceivesOnlyThatSession() throws Exception {
        List<SessionID> received = startConsumer("FIX.4.4:MARKET->TRADER:q1");

        sendEvents();

        assertThat(received, is(List.of(qualifierOne)));
    }

    @Test
    public void consumerWithoutSessionQualifierReceivesAllQualifiers() throws Exception {
        List<SessionID> received = startConsumer("FIX.4.4:MARKET->TRADER");

        sendEvents();

        assertThat(received, is(List.of(qualifierOne, qualifierTwo, noQualifier)));
    }

    private List<SessionID> startConsumer(String sessionID) throws Exception {
        QuickfixjComponent component = context.getComponent("quickfix", QuickfixjComponent.class);
        QuickfixjEngine engine = Mockito.mock(QuickfixjEngine.class);
        endpoint = new QuickfixjEndpoint(engine, "quickfix:test?sessionID=" + sessionID, component);
        endpoint.setSessionID(sessionID);

        List<SessionID> received = new CopyOnWriteArrayList<>();
        consumer = new QuickfixjConsumer(
                endpoint,
                exchange -> received.add(exchange.getIn().getHeader(QuickfixjEndpoint.SESSION_ID_KEY, SessionID.class)));
        consumer.start();
        return received;
    }

    private void sendEvents() throws Exception {
        endpoint.onEvent(QuickfixjEventCategory.AppMessageReceived, qualifierOne, new Message());
        endpoint.onEvent(QuickfixjEventCategory.AppMessageReceived, qualifierTwo, new Message());
        endpoint.onEvent(QuickfixjEventCategory.AppMessageReceived, noQualifier, new Message());
    }
}
