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
package org.apache.camel.component.netty.http;

import java.util.concurrent.TimeUnit;

import org.apache.camel.CamelExecutionException;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.ExchangePattern;
import org.apache.camel.LoggingLevel;
import org.apache.camel.RoutesBuilder;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.direct.DirectEndpoint;
import org.apache.camel.component.mock.MockEndpoint;
import org.apache.camel.http.base.HttpOperationFailedException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

// a regression of CAMEL-17949 redelivers forever: fail on a timeout instead of hanging
@Timeout(value = 30, unit = TimeUnit.SECONDS)
public class NettyHttpLoopErrorTest extends BaseNettyTestSupport {

    @EndpointInject("direct:input")
    DirectEndpoint directEndpoint;

    @Override
    protected RoutesBuilder createRouteBuilder() {
        return new RouteBuilder() {

            @Override
            public void configure() {
                onException(NettyHttpOperationFailedException.class)
                        .maximumRedeliveries(2)
                        .retryAttemptedLogLevel(LoggingLevel.WARN)
                        .redeliveryDelay(0)
                        .handled(false);

                onException(HttpOperationFailedException.class)
                        .maximumRedeliveries(2)
                        .retryAttemptedLogLevel(LoggingLevel.WARN)
                        .redeliveryDelay(0)
                        .handled(false);

                from("direct:input")
                        .routeId("test-route")
                        .toD("${body}");

                // the server answers 404, so the producer fails and the exchange is redelivered
                from("netty-http:http://localhost:{{port}}/return_404")
                        .to("mock:server")
                        .setHeader(Exchange.HTTP_RESPONSE_CODE, constant(404))
                        .transform().constant("Not Found");
            }
        };
    }

    @Test
    void testRetryWithExchangeInOnly() throws Exception {
        assertRedeliveredTwiceThenFails(ExchangePattern.InOnly);
    }

    @Test
    void testRetryWithExchangeInOut() throws Exception {
        assertRedeliveredTwiceThenFails(ExchangePattern.InOut);
    }

    // CAMEL-17949: a failed response must not reset the redelivery counter, otherwise the exchange is redelivered
    // forever. The netty-http fix keeps the Camel headers on the response, but since CAMEL-23469 the error handler
    // also keeps its own counter, so this test fails only when both stop counting
    private void assertRedeliveredTwiceThenFails(ExchangePattern pattern) throws Exception {
        MockEndpoint server = getMockEndpoint("mock:server");
        // the first attempt and 2 redeliveries
        server.expectedMessageCount(3);

        String url = "netty-http:http://localhost:" + getPort() + "/return_404";
        CamelExecutionException e = assertThrows(CamelExecutionException.class,
                () -> template.sendBody(directEndpoint, pattern, url));
        NettyHttpOperationFailedException cause = assertInstanceOf(NettyHttpOperationFailedException.class, e.getCause());
        assertEquals(404, cause.getStatusCode());

        MockEndpoint.assertIsSatisfied(context);
    }

}
