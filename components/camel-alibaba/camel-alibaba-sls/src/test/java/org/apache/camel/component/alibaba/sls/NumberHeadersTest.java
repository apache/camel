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
package org.apache.camel.component.alibaba.sls;

import java.util.List;

import com.aliyun.sls20201230.Client;
import com.aliyun.sls20201230.models.GetLogsRequest;
import com.aliyun.sls20201230.models.GetLogsResponse;
import com.aliyun.sls20201230.models.ListLogStoresRequest;
import com.aliyun.sls20201230.models.ListLogStoresResponse;
import com.aliyun.sls20201230.models.LogContent;
import com.aliyun.sls20201230.models.LogGroup;
import com.aliyun.sls20201230.models.LogItem;
import com.aliyun.sls20201230.models.PutLogsRequest;
import com.aliyun.sls20201230.models.PutLogsResponse;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.sls.constants.AlibabaSlsHeaders;
import org.apache.camel.component.alibaba.sls.constants.AlibabaSlsProperties;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * The producer reads each number header, and the exchange property of the same name, only for its operation. An empty
 * text counts as not set. A value that does not convert fails with a message that names the header or the exchange
 * property.
 */
class NumberHeadersTest extends CamelTestSupport {

    @BindToRegistry("slsClient")
    Client slsClient = mock(Client.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:putLogs")
                        .to("alibaba-sls:putLogs?project=test-project&logStoreName=test-logstore&slsClient=#slsClient");
                from("direct:getLogs")
                        .to("alibaba-sls:getLogs?project=test-project&logStoreName=test-logstore&from=100&to=200"
                            + "&slsClient=#slsClient");
                from("direct:listLogStores")
                        .to("alibaba-sls:listLogStores?project=test-project&slsClient=#slsClient");
            }
        };
    }

    @Test
    void putLogsDoesNotReadTheNumberHeaders() throws Exception {
        when(slsClient.putLogs(eq("test-project"), eq("test-logstore"), any(PutLogsRequest.class)))
                .thenReturn(new PutLogsResponse());

        Exchange exchange = template.send("direct:putLogs", e -> {
            e.getMessage().setBody(new LogGroup().setLogItems(List.of(new LogItem()
                    .setTime(1700000000)
                    .setContents(List.of(new LogContent().setKey("message").setValue("hello sls"))))));
            setNumberHeaders(e, "abc", AlibabaSlsHeaders.FROM, AlibabaSlsHeaders.TO, AlibabaSlsHeaders.LINE,
                    AlibabaSlsHeaders.OFFSET, AlibabaSlsHeaders.LIST_OFFSET, AlibabaSlsHeaders.SIZE);
        });

        assertThat(exchange.getException()).isNull();
        verify(slsClient).putLogs(eq("test-project"), eq("test-logstore"), any(PutLogsRequest.class));
    }

    @Test
    void getLogsDoesNotReadTheNumberHeadersOfListLogStores() throws Exception {
        when(slsClient.getLogs(eq("test-project"), eq("test-logstore"), any(GetLogsRequest.class)))
                .thenReturn(new GetLogsResponse());

        Exchange exchange = template.send("direct:getLogs",
                e -> setNumberHeaders(e, "abc", AlibabaSlsHeaders.LIST_OFFSET, AlibabaSlsHeaders.SIZE));

        assertThat(exchange.getException()).isNull();
        verify(slsClient).getLogs(eq("test-project"), eq("test-logstore"), any(GetLogsRequest.class));
    }

    @Test
    void listLogStoresDoesNotReadTheNumberHeadersOfGetLogs() throws Exception {
        when(slsClient.listLogStores(eq("test-project"), any(ListLogStoresRequest.class)))
                .thenReturn(new ListLogStoresResponse());

        Exchange exchange = template.send("direct:listLogStores",
                e -> setNumberHeaders(e, "abc", AlibabaSlsHeaders.FROM, AlibabaSlsHeaders.TO, AlibabaSlsHeaders.LINE,
                        AlibabaSlsHeaders.OFFSET));

        assertThat(exchange.getException()).isNull();
        verify(slsClient).listLogStores(eq("test-project"), any(ListLogStoresRequest.class));
    }

    @Test
    void getLogsTakesEmptyNumberHeadersAsNotSet() throws Exception {
        when(slsClient.getLogs(eq("test-project"), eq("test-logstore"), any(GetLogsRequest.class)))
                .thenReturn(new GetLogsResponse());

        Exchange exchange = template.send("direct:getLogs", e -> {
            setNumberHeaders(e, "", AlibabaSlsHeaders.FROM, AlibabaSlsHeaders.TO, AlibabaSlsHeaders.LINE,
                    AlibabaSlsHeaders.OFFSET);
            e.setProperty(AlibabaSlsProperties.LINE, 50L);
        });

        assertThat(exchange.getException()).isNull();
        ArgumentCaptor<GetLogsRequest> request = ArgumentCaptor.forClass(GetLogsRequest.class);
        verify(slsClient).getLogs(eq("test-project"), eq("test-logstore"), request.capture());
        // the from and to options of the endpoint, and the exchange property for the empty line header
        assertThat(request.getValue().getFrom()).isEqualTo(100);
        assertThat(request.getValue().getTo()).isEqualTo(200);
        assertThat(request.getValue().getLine()).isEqualTo(50L);
        assertThat(request.getValue().getOffset()).isNull();
    }

    @Test
    void aLineHeaderThatIsNoNumberNamesTheHeader() {
        Exchange exchange = template.send("direct:getLogs", e -> e.getMessage().setHeader(AlibabaSlsHeaders.LINE, "abc"));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaSlsLine header must be a number of type Long, but it is abc");
        verifyNoInteractions(slsClient);
    }

    @Test
    void aSizeExchangePropertyThatIsNoNumberNamesTheExchangeProperty() {
        Exchange exchange = template.send("direct:listLogStores", e -> e.setProperty(AlibabaSlsProperties.SIZE, "abc"));

        assertThat(exchange.getException())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The CamelAlibabaSlsSize exchange property must be a number of type Integer, but it is abc");
        verifyNoInteractions(slsClient);
    }

    private static void setNumberHeaders(Exchange exchange, String value, String... names) {
        for (String name : names) {
            exchange.getMessage().setHeader(name, value);
        }
    }
}
