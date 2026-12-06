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
package org.apache.camel.component.alibaba.fc;

import java.util.Map;

import com.aliyun.fc_open20210406.Client;
import com.aliyun.fc_open20210406.models.GetFunctionRequest;
import com.aliyun.fc_open20210406.models.GetFunctionResponse;
import com.aliyun.fc_open20210406.models.GetFunctionResponseBody;
import com.aliyun.fc_open20210406.models.InvokeFunctionRequest;
import com.aliyun.tea.TeaException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.fc.constants.FCHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID, status code and function error headers of an earlier call do not stay on the exchange. A getFunction
 * call sets the request ID of its response. The SDK gives the header names in lower case.
 */
class FCResponseHeadersTest extends CamelTestSupport {

    @BindToRegistry("fcClient")
    Client fcClient = mock(Client.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:invoke")
                        .to("alibaba-fc:invokeFunction?serviceName=demo-service&functionName=demo-func&fcClient=#fcClient");
                from("direct:get")
                        .to("alibaba-fc:getFunction?serviceName=demo-service&functionName=demo-func&fcClient=#fcClient");
            }
        };
    }

    @Test
    void aFailedCallRemovesTheRequestIdAndStatusCodeOfAnEarlierCall() throws Exception {
        TeaException error = new TeaException(Map.of("code", "ServiceNotFound", "message", "The service does not exist"));
        when(fcClient.invokeFunction(anyString(), anyString(), any(InvokeFunctionRequest.class))).thenThrow(error);

        Exchange exchange = template.send("direct:invoke", e -> {
            e.getMessage().setBody("{\"name\":\"camel\"}");
            e.getMessage().setHeader(FCHeaders.REQUEST_ID, "request-earlier");
            e.getMessage().setHeader(FCHeaders.STATUS_CODE, 200);
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKeys(FCHeaders.REQUEST_ID, FCHeaders.STATUS_CODE);
    }

    @Test
    void getFunctionSetsTheRequestIdOfItsResponse() throws Exception {
        when(fcClient.getFunction(anyString(), anyString(), any(GetFunctionRequest.class)))
                .thenReturn(new GetFunctionResponse()
                        .setStatusCode(200)
                        .setHeaders(Map.of("x-fc-request-id", "request-2"))
                        .setBody(new GetFunctionResponseBody().setFunctionName("demo-func")));

        // such as the request ID of an earlier invokeFunction
        Exchange exchange = template.send("direct:get", e -> e.getMessage().setHeader(FCHeaders.REQUEST_ID, "request-1"));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeader(FCHeaders.REQUEST_ID)).isEqualTo("request-2");
        assertThat(exchange.getMessage().getHeader(FCHeaders.STATUS_CODE)).isEqualTo(200);
    }

    @Test
    void getFunctionRemovesTheFunctionErrorOfAnEarlierInvokeFunction() throws Exception {
        when(fcClient.getFunction(anyString(), anyString(), any(GetFunctionRequest.class)))
                .thenReturn(new GetFunctionResponse()
                        .setStatusCode(200)
                        .setBody(new GetFunctionResponseBody().setFunctionName("demo-func")));

        // such as the function error of an earlier invokeFunction
        Exchange exchange = template.send("direct:get",
                e -> e.getMessage().setHeader(FCHeaders.FUNCTION_ERROR, "UnhandledInvocationError"));

        assertThat(exchange.getException()).isNull();
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(FCHeaders.FUNCTION_ERROR);
    }

    @Test
    void aFailedInvokeFunctionRemovesTheFunctionErrorOfAnEarlierInvokeFunction() throws Exception {
        TeaException error = new TeaException(Map.of("code", "ServiceNotFound", "message", "The service does not exist"));
        when(fcClient.invokeFunction(anyString(), anyString(), any(InvokeFunctionRequest.class))).thenThrow(error);

        Exchange exchange = template.send("direct:invoke", e -> {
            e.getMessage().setBody("{\"name\":\"camel\"}");
            e.getMessage().setHeader(FCHeaders.FUNCTION_ERROR, "UnhandledInvocationError");
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getMessage().getHeaders()).doesNotContainKey(FCHeaders.FUNCTION_ERROR);
    }
}
