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
package org.apache.camel.component.atmosphere.websocket;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.apache.camel.http.common.ServletResolveConsumerStrategy;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CamelWebSocketServletHttpMethodRestrictTest {

    @ParameterizedTest
    @ValueSource(strings = { "GET", "POST", "post" })
    void methodInTheListIsDispatched(String method) throws Exception {
        WebsocketConsumer consumer = consumerWithHttpMethodRestrict("GET, POST");
        HttpServletRequest request = requestWithMethod(method);
        HttpServletResponse response = mock(HttpServletResponse.class);

        servletFor(consumer).handleDoService(request, response);

        verify(response, never()).sendError(anyInt());
        verify(consumer).service(request, response);
    }

    @ParameterizedTest
    @ValueSource(strings = { "PUT", "DELETE" })
    void methodNotInTheListIsRejected(String method) throws Exception {
        WebsocketConsumer consumer = consumerWithHttpMethodRestrict("GET, POST");
        HttpServletResponse response = mock(HttpServletResponse.class);

        servletFor(consumer).handleDoService(requestWithMethod(method), response);

        verify(response).sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
        verify(consumer, never()).service(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "OST", "ET" })
    void methodNameThatIsPartOfAnAllowedNameIsRejected(String method) throws Exception {
        WebsocketConsumer consumer = consumerWithHttpMethodRestrict("GET, POST");
        HttpServletResponse response = mock(HttpServletResponse.class);

        servletFor(consumer).handleDoService(requestWithMethod(method), response);

        verify(response).sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
        verify(consumer, never()).service(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = { "GET", "DELETE", "PATCH" })
    void allAcceptsEveryMethod(String method) throws Exception {
        WebsocketConsumer consumer = consumerWithHttpMethodRestrict("all");
        HttpServletRequest request = requestWithMethod(method);
        HttpServletResponse response = mock(HttpServletResponse.class);

        servletFor(consumer).handleDoService(request, response);

        verify(response, never()).sendError(anyInt());
        verify(consumer).service(request, response);
    }

    @Test
    void oneMethodStillWorks() throws Exception {
        WebsocketConsumer consumer = consumerWithHttpMethodRestrict("GET");
        HttpServletResponse getResponse = mock(HttpServletResponse.class);
        HttpServletResponse postResponse = mock(HttpServletResponse.class);

        CamelWebSocketServlet servlet = servletFor(consumer);
        servlet.handleDoService(requestWithMethod("GET"), getResponse);
        servlet.handleDoService(requestWithMethod("POST"), postResponse);

        verify(getResponse, never()).sendError(anyInt());
        verify(postResponse).sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
    }

    private static WebsocketConsumer consumerWithHttpMethodRestrict(String httpMethodRestrict) {
        WebsocketEndpoint endpoint = mock(WebsocketEndpoint.class);
        when(endpoint.getHttpMethodRestrict()).thenReturn(httpMethodRestrict);
        WebsocketConsumer consumer = mock(WebsocketConsumer.class);
        when(consumer.getEndpoint()).thenReturn(endpoint);
        return consumer;
    }

    private static HttpServletRequest requestWithMethod(String method) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getMethod()).thenReturn(method);
        return request;
    }

    private static CamelWebSocketServlet servletFor(WebsocketConsumer consumer) {
        ServletResolveConsumerStrategy strategy = mock(ServletResolveConsumerStrategy.class);
        when(strategy.resolve(any(), any())).thenReturn(consumer);
        CamelWebSocketServlet servlet = new CamelWebSocketServlet();
        servlet.setServletResolveConsumerStrategy(strategy);
        return servlet;
    }
}
