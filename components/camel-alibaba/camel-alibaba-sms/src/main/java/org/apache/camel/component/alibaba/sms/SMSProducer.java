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

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.SendSmsRequest;
import com.aliyun.dysmsapi20170525.models.SendSmsResponse;
import com.aliyun.dysmsapi20170525.models.SendSmsResponseBody;
import com.aliyun.tea.TeaException;
import org.apache.camel.Exchange;
import org.apache.camel.component.alibaba.sms.constants.SMSHeaders;
import org.apache.camel.component.alibaba.sms.constants.SMSOperations;
import org.apache.camel.component.alibaba.sms.models.ClientConfigurations;
import org.apache.camel.support.DefaultProducer;
import org.apache.camel.util.ObjectHelper;

public class SMSProducer extends DefaultProducer {

    public SMSProducer(SMSEndpoint endpoint) {
        super(endpoint);
    }

    @Override
    public void process(Exchange exchange) throws Exception {
        // the request ID of an earlier call must not stay, also when this one fails
        exchange.getMessage().removeHeader(SMSHeaders.REQUEST_ID);
        SMSEndpoint endpoint = getEndpoint();
        ClientConfigurations configuration = SMSUtils.createClientConfigurations(endpoint, exchange);

        if (ObjectHelper.isEmpty(configuration.operation())) {
            throw new IllegalArgumentException("Operation name not found");
        }

        Client smsClient = endpoint.initClient();

        switch (configuration.operation()) {
            case SMSOperations.SEND_SMS -> sendSms(exchange, configuration, smsClient);
            default -> throw new UnsupportedOperationException("Unsupported operation: " + configuration.operation());
        }
    }

    private void sendSms(Exchange exchange, ClientConfigurations configuration, Client smsClient) throws Exception {
        if (ObjectHelper.isEmpty(configuration.phoneNumbers())
                || ObjectHelper.isEmpty(configuration.signName())
                || ObjectHelper.isEmpty(configuration.templateCode())) {
            throw new IllegalArgumentException("Phone numbers, sign name and template code are required for sendSms");
        }

        SendSmsRequest request = new SendSmsRequest()
                .setPhoneNumbers(configuration.phoneNumbers())
                .setSignName(configuration.signName())
                .setTemplateCode(configuration.templateCode());

        if (ObjectHelper.isNotEmpty(configuration.templateParam())) {
            request.setTemplateParam(configuration.templateParam());
        }
        if (ObjectHelper.isNotEmpty(configuration.outId())) {
            request.setOutId(configuration.outId());
        }

        SendSmsResponse response = smsClient.sendSms(request);
        // only the Code OK means success, and tea-openapi does not check the Code
        if (response.getBody() == null || !"OK".equals(response.getBody().getCode())) {
            throw sendSmsError(response);
        }
        exchange.getMessage().setBody(SMSUtils.toSendSmsMap(response));
        if (ObjectHelper.isNotEmpty(response.getBody().getRequestId())) {
            exchange.getMessage().setHeader(SMSHeaders.REQUEST_ID, response.getBody().getRequestId());
        }
    }

    /**
     * Builds a TeaException in the form that tea-openapi throws for an HTTP status from 400 to 599. So one onException
     * handles a Code other than OK and such a status alike.
     */
    private static TeaException sendSmsError(SendSmsResponse response) {
        SendSmsResponseBody body = response.getBody();
        Map<String, Object> data = body != null ? new HashMap<>(body.toMap()) : new HashMap<>();
        // as in the JSON of a response, a field that the service did not send has no key
        data.values().removeIf(Objects::isNull);
        if (response.getStatusCode() != null) {
            data.put("statusCode", response.getStatusCode());
        }
        return new TeaException(
                Map.of(
                        "code", data.containsKey("Code") ? data.get("Code").toString() : "UNKNOWN",
                        "message", "code: " + response.getStatusCode() + ", "
                                   + Objects.toString(data.get("Message"), "(no message)") + " request id: "
                                   + Objects.toString(data.get("RequestId"), "(none)"),
                        "data", data));
    }

    @Override
    public SMSEndpoint getEndpoint() {
        return (SMSEndpoint) super.getEndpoint();
    }
}
