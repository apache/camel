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

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import com.aliyun.dysmsapi20170525.Client;
import com.aliyun.dysmsapi20170525.models.QuerySmsSignListRequest;
import com.aliyun.teaopenapi.models.Config;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SMSUserAgentTest {

    @Test
    void theClientDoesNotSendTheUserAgentInsightsOfTheSdk() throws Exception {
        Config config = SMSUtils.createTeaConfig("ak", "sk", null, "cn-hangzhou", "dysmsapi.aliyuncs.com");
        config.setProtocol("HTTP");

        AtomicReference<String> userAgent = new AtomicReference<>();
        // a local HTTP proxy on a free port that records the User-Agent of the request
        HttpServer proxy = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        proxy.createContext("/", exchange -> {
            userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
            byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        proxy.start();
        try {
            config.setHttpProxy("http://127.0.0.1:" + proxy.getAddress().getPort());
            new Client(config).querySmsSignList(new QuerySmsSignListRequest());
        } finally {
            proxy.stop(0);
        }

        // tea-openapi 0.3.22 adds "acua/<version> (...)" with details of the runtime unless this is disabled
        assertThat(userAgent.get()).startsWith("AlibabaCloud").doesNotContain("acua/");
        assertThat(config.getDisableSdkUserAgentInsights()).isTrue();
    }
}
