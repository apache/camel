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
package org.apache.camel.component.alibaba.sms;

import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.dysmsapi20170525.models.SendSmsResponseBody;
import com.aliyun.tea.TeaException;
import org.apache.camel.BindToRegistry;
import org.apache.camel.Exchange;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.alibaba.sms.constants.SMSHeaders;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The request ID header of an earlier call does not stay on the exchange after a failed call.
 */
class SendSmsRequestIdTest extends CamelTestSupport {

    @BindToRegistry("smsClient")
    Client smsClient = mock(Client.class);

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:sendSms")
                        .to("alibaba-sms:sendSms?phoneNumbers=13800000000&signName=Camel&templateCode=SMS_000000"
                            + "&region=cn-hangzhou&smsClient=#smsClient");
            }
        };
    }

    @Test
    void aSendSmsWithACodeOtherThanOkRemovesTheRequestIdOfAnEarlierCall() throws Exception {
        when(smsClient.sendSms(any(SendSmsRequest.class))).thenReturn(new SendSmsResponse()
                .setStatusCode(200)
                .setBody(new SendSmsResponseBody()
                        .setCode("isv.BUSINESS_LIMIT_CONTROL")
                        .setMessage("The number of messages exceeds the limit")
                        .setRequestId("req-2")));

        Exchange exchange = template.send("direct:sendSms", e -> e.getMessage().setHeader(SMSHeaders.REQUEST_ID, "req-1"));

        assertThat(exchange.getException()).isInstanceOf(TeaException.class);
        assertThat(exchange.getMessage().getHeader(SMSHeaders.REQUEST_ID)).isNull();
    }
}
