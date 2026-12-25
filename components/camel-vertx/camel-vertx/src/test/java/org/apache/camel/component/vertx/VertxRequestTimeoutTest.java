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
package org.apache.camel.component.vertx;

import java.time.Duration;

import io.vertx.core.eventbus.DeliveryOptions;
import io.vertx.core.eventbus.MessageConsumer;
import io.vertx.core.eventbus.ReplyException;
import io.vertx.core.eventbus.ReplyFailure;
import org.apache.camel.Exchange;
import org.apache.camel.FailedToCreateRouteException;
import org.apache.camel.builder.RouteBuilder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The requestTimeout option sets how long a request/reply (InOut) exchange waits for the reply of the consumer.
 */
public class VertxRequestTimeoutTest extends VertxBaseTestSupport {

    @Test
    public void testRequestWithoutReplyTimesOut() {
        // a consumer that receives the request but never replies
        MessageConsumer<Object> silent = context.getComponent("vertx", VertxComponent.class).getVertx().eventBus()
                .consumer("foo.silent", message -> {
                });
        try {
            // well below the 30 seconds default of Vert.x
            Exchange out = assertTimeoutPreemptively(Duration.ofSeconds(10),
                    () -> template.request("direct:silent", e -> e.getIn().setBody("Camel")));

            ReplyException cause = assertInstanceOf(ReplyException.class, out.getException());
            assertEquals(ReplyFailure.TIMEOUT, cause.failureType());
            assertTrue(cause.getMessage().contains("200"), cause.getMessage());
        } finally {
            silent.unregister();
        }
    }

    @Test
    public void testRequestReplyWithTimeout() {
        Exchange out = template.request("direct:reply", e -> e.getIn().setBody("Camel"));

        assertNull(out.getException());
        assertEquals("Bye Camel", out.getMessage().getBody());
    }

    @Test
    public void testDefaultRequestTimeout() {
        VertxEndpoint endpoint = context.getEndpoint("vertx:foo.default", VertxEndpoint.class);

        assertEquals(DeliveryOptions.DEFAULT_TIMEOUT, endpoint.getRequestTimeout());
    }

    @Test
    public void testNonPositiveRequestTimeoutFailsAtStartup() {
        Exception e = assertThrows(FailedToCreateRouteException.class, () -> context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:zero").to("vertx:foo.zero?requestTimeout=0");
            }
        }));

        IllegalArgumentException cause = assertInstanceOf(IllegalArgumentException.class, rootCause(e));
        assertTrue(cause.getMessage().contains("requestTimeout"), cause.getMessage());
    }

    private static Throwable rootCause(Throwable t) {
        Throwable answer = t;
        while (answer.getCause() != null && answer.getCause() != answer) {
            answer = answer.getCause();
        }
        return answer;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            public void configure() {
                from("direct:silent").to("vertx:foo.silent?requestTimeout=200");

                from("direct:reply").to("vertx:foo.reply?requestTimeout=5000");
                from("vertx:foo.reply")
                        .transform(simple("Bye ${body}"));
            }
        };
    }
}
