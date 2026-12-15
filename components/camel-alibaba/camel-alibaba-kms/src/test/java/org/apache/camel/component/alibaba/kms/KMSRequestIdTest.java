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
package org.apache.camel.component.alibaba.kms;

import java.util.Map;

import com.aliyun.kms20160120.Client;
import com.aliyun.kms20160120.models.EncryptRequest;
import com.aliyun.tea.TeaException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.kms.constants.KMSHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID header of an earlier call does not stay on the exchange after a failed call.
 */
class KMSRequestIdTest extends CamelTestSupport {

    @BindToRegistry("kmsClient")
    Client kmsClient = mock(Client.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:encrypt")
                        .to("alibaba-kms:encrypt?keyId=test-key-id&region=cn-hangzhou&kmsClient=#kmsClient");
            }
        };
    }

    @Test
    void aFailedEncryptRemovesTheRequestIdOfAnEarlierCall() throws Exception {
        TeaException error = new TeaException(Map.of("code", "Forbidden.KeyNotFound", "message", "The key does not exist"));
        when(kmsClient.encrypt(any(EncryptRequest.class))).thenThrow(error);

        Exchange exchange = template.send("direct:encrypt", e -> {
            e.getMessage().setBody("secret-value");
            e.getMessage().setHeader(KMSHeaders.REQUEST_ID, "req-earlier");
        });

        assertThat(exchange.getException()).isSameAs(error);
        assertThat(exchange.getMessage().getHeader(KMSHeaders.REQUEST_ID)).isNull();
    }
}
