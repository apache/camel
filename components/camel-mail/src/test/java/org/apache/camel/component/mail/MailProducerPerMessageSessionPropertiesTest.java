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
package org.apache.camel.component.mail;

import java.util.Properties;

import org.apache.camel.Exchange;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

/**
 * Verifies that the JavaMail session properties a producer derives per message from {@code mail.smtp.*} /
 * {@code mail.smtps.*} headers (the {@code useJavaMailSessionPropertiesFromHeaders} option) stay scoped to the message
 * that carries them: they must not modify the endpoint's shared {@code javaMailProperties} nor the default sender that
 * other messages on the same endpoint reuse.
 */
public class MailProducerPerMessageSessionPropertiesTest extends CamelTestSupport {

    private MailProducer producerWithSharedProperties(Properties shared) throws Exception {
        MailEndpoint endpoint = context.getEndpoint(
                "smtp://user@myhost:25?password=secret&useJavaMailSessionPropertiesFromHeaders=true",
                MailEndpoint.class);
        endpoint.getConfiguration().setJavaMailProperties(shared);
        return (MailProducer) endpoint.createProducer();
    }

    @Test
    public void testPerMessagePropertyDoesNotModifySharedConfiguration() throws Exception {
        Properties shared = new Properties();
        shared.setProperty("mail.smtp.from", "configured@example.com");

        MailProducer producer = producerWithSharedProperties(shared);

        Exchange exchange = producer.getEndpoint().createExchange();
        exchange.getMessage().setHeader("mail.smtp.from", "per-message@example.com");

        JavaMailSender customSender = producer.getSender(exchange);

        // the per-message sender carries the header value for this message
        assertEquals("per-message@example.com", customSender.getJavaMailProperties().getProperty("mail.smtp.from"));
        // the endpoint's shared properties remain as configured
        assertEquals("configured@example.com", shared.getProperty("mail.smtp.from"));
        // and the per-message sender uses its own Properties instance, not the shared one
        assertNotSame(shared, customSender.getJavaMailProperties());
    }

    @Test
    public void testPerMessagePropertyNotObservedByLaterDefaultSender() throws Exception {
        Properties shared = new Properties();
        shared.setProperty("mail.smtp.from", "configured@example.com");

        MailProducer producer = producerWithSharedProperties(shared);

        // message A supplies a per-message header -> a dedicated sender is used for it
        Exchange a = producer.getEndpoint().createExchange();
        a.getMessage().setHeader("mail.smtp.from", "per-message@example.com");
        producer.getSender(a);

        // message B supplies no such header -> the default sender, which must still see the configured value
        Exchange b = producer.getEndpoint().createExchange();
        JavaMailSender defaultSender = producer.getSender(b);
        assertEquals("configured@example.com", defaultSender.getJavaMailProperties().getProperty("mail.smtp.from"));
    }
}
