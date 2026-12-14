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
package org.apache.camel.component.jms.reply;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import jakarta.jms.Message;
import jakarta.jms.Session;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The JMS message selector with which the reply listener of a shared reply queue selects the replies of the requests
 * that are waiting for one. The requests are registered in the correlation map as the reply manager does it, without a
 * broker.
 */
class MessageSelectorCreatorTest {

    private ScheduledExecutorService executor;
    private CorrelationTimeoutMap correlation;
    private MessageSelectorCreator creator;

    @BeforeEach
    void setUp() {
        executor = Executors.newSingleThreadScheduledExecutor();
        correlation = new CorrelationTimeoutMap(executor, 1000, null);
        creator = new MessageSelectorCreator(correlation);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    @Test
    void selectsNothingWhileNoReplyIsExpected() {
        assertThat(creator.get()).isEqualTo("JMSCorrelationID='CamelDummyJmsMessageSelector'");
    }

    @Test
    void selectsEachPendingCorrelationId() {
        expectReply("id-1");
        expectReply("id-2");

        assertThat(creator.get()).isEqualTo("JMSCorrelationID='id-1' OR JMSCorrelationID='id-2'");
    }

    @Test
    void writesSingleQuoteInCorrelationIdAsTwoQuotes() {
        expectReply("O'Brien-42");

        assertThat(creator.get()).isEqualTo("JMSCorrelationID='O''Brien-42'");
    }

    @Test
    void usesConfiguredReplyCorrelationPropertyName() {
        creator.setCorrelationProperty("CustomCorrelationID");
        expectReply("id-1");

        assertThat(creator.get()).isEqualTo("CustomCorrelationID='id-1'");
    }

    private void expectReply(String correlationId) {
        // what the reply manager does when it sends a request
        correlation.putIfAbsent(correlationId, new NoOpReplyHandler(), 60000);
    }

    private static final class NoOpReplyHandler implements ReplyHandler {

        @Override
        public void onReply(String correlationId, Message reply, Session session) {
            // the selector does not depend on the handler
        }

        @Override
        public void onTimeout(String correlationId) {
            // the selector does not depend on the handler
        }
    }
}
