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
package org.apache.camel.component.alibaba.ots;

import com.alicloud.openservices.tablestore.SyncClient;
import com.alicloud.openservices.tablestore.TableStoreException;
import com.alicloud.openservices.tablestore.model.PutRowRequest;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.ots.constants.AlibabaOtsHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID header of an earlier call does not stay on the exchange after a failed call.
 */
class AlibabaOtsRequestIdTest extends CamelTestSupport {

    @BindToRegistry("otsClient")
    SyncClient otsClient = mock(SyncClient.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:putRow")
                        .to("alibaba-ots:putRow?instanceName=test-instance&otsClient=#otsClient");
            }
        };
    }

    @Test
    void aFailedPutRowRemovesTheRequestIdOfAnEarlierCall() {
        TableStoreException error = new TableStoreException("Requested table does not exist.", "OTSObjectNotExist");
        when(otsClient.putRow(any(PutRowRequest.class))).thenThrow(error);

        Exchange exchange = template.send("direct:putRow", e -> {
            e.getMessage().setBody(new PutRowRequest());
            e.getMessage().setHeader(AlibabaOtsHeaders.REQUEST_ID, "req-earlier");
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getMessage().getHeader(AlibabaOtsHeaders.REQUEST_ID)).isNull();
    }
}
