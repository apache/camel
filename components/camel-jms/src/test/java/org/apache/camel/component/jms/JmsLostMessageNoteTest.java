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
package org.apache.camel.component.jms;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.test.infra.core.CamelContextExtension;
import org.apache.camel.test.infra.core.DefaultCamelContextExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.jms.listener.AbstractMessageListenerContainer;
import org.springframework.util.ErrorHandler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The log of a failed message says that the message is lost, when the session acknowledged it when it was received.
 */
public class JmsLostMessageNoteTest extends AbstractJMSTest {

    @Order(2)
    @RegisterExtension
    public static CamelContextExtension camelContextExtension = new DefaultCamelContextExtension();
    protected CamelContext context;

    @Test
    public void testAutoAcknowledgeIsLost() {
        String note = noteOf("jms:queue:JmsLostMessageNoteTest");
        assertTrue(note.startsWith("The message was acknowledged when it was received and is not redelivered"), note);
        assertEquals(note, noteOf("jms:queue:JmsLostMessageNoteTest?acknowledgementModeName=AUTO_ACKNOWLEDGE"));
    }

    @Test
    public void testRedeliveredModesHaveNoNote() {
        assertNull(noteOf("jms:queue:JmsLostMessageNoteTest?transacted=true"));
        assertNull(noteOf("jms:queue:JmsLostMessageNoteTest?acknowledgementModeName=CLIENT_ACKNOWLEDGE"));
        assertNull(noteOf("jms:queue:JmsLostMessageNoteTest?acknowledgementModeName=DUPS_OK_ACKNOWLEDGE"));
        // the SimpleMessageListenerContainer acknowledges after the listener returned
        assertNull(noteOf("jms:queue:JmsLostMessageNoteTest?consumerType=Simple"));
    }

    private String noteOf(String uri) {
        JmsEndpoint endpoint = context.getEndpoint(uri, JmsEndpoint.class);
        AbstractMessageListenerContainer container = endpoint.createMessageListenerContainer();
        ErrorHandler handler = container.getErrorHandler();
        return assertInstanceOf(DefaultSpringErrorHandler.class, handler).getLostMessageNote();
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                // no routes
            }
        };
    }

    @Override
    protected String getComponentName() {
        return "jms";
    }

    @Override
    public CamelContextExtension getCamelContextExtension() {
        return camelContextExtension;
    }

    @BeforeEach
    void setUpRequirements() {
        context = camelContextExtension.getContext();
    }
}
