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
import java.util.Map;

import com.aliyun.sls20201230.Client;
import com.aliyun.sls20201230.models.LogContent;
import com.aliyun.sls20201230.models.LogGroup;
import com.aliyun.sls20201230.models.LogItem;
import com.aliyun.sls20201230.models.PutLogsRequest;
import com.aliyun.tea.TeaException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.sls.constants.AlibabaSlsHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID and status code headers of an earlier call do not stay on the exchange after a failed call.
 */
class AlibabaSlsResponseHeadersTest extends CamelTestSupport {

    @BindToRegistry("slsClient")
    Client slsClient = mock(Client.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:putLogs")
                        .to("alibaba-sls:putLogs?project=test-project&logStoreName=test-logstore&slsClient=#slsClient");
            }
        };
    }

    @Test
    void aFailedPutLogsRemovesTheRequestIdAndStatusCodeOfAnEarlierCall() throws Exception {
        TeaException error = new TeaException(Map.of("code", "LogStoreNotExist", "message", "The Logstore does not exist"));
        when(slsClient.putLogs(eq("test-project"), eq("test-logstore"), any(PutLogsRequest.class))).thenThrow(error);

        Exchange exchange = template.send("direct:putLogs", e -> {
            e.getMessage().setBody(new LogGroup().setLogItems(List.of(new LogItem()
                    .setTime(1700000000)
                    .setContents(List.of(new LogContent().setKey("message").setValue("hello sls"))))));
            e.getMessage().setHeader(AlibabaSlsHeaders.REQUEST_ID, "req-earlier");
            e.getMessage().setHeader(AlibabaSlsHeaders.STATUS_CODE, 200);
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getMessage().getHeaders())
                .doesNotContainKeys(AlibabaSlsHeaders.REQUEST_ID, AlibabaSlsHeaders.STATUS_CODE);
    }
}
