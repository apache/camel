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
package org.apache.camel.component.whatsapp;

import org.apache.camel.CamelContext;
import org.apache.camel.component.webhook.WebhookEndpoint;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class WhatsAppWebhookPathTest {

    private CamelContext context;

    @BeforeEach
    void setUp() {
        context = new DefaultCamelContext();
    }

    @AfterEach
    void tearDown() throws Exception {
        context.close();
    }

    @Test
    void defaultWebhookPathOfWhatsApp() {
        WebhookEndpoint endpoint = context.getEndpoint("webhook:whatsapp:123?authorizationToken=token",
                WebhookEndpoint.class);

        assertThat(endpoint.getConfiguration().getWebhookPath()).isEqualTo("camel-whatsapp/webhook");
        assertThat(endpoint.getConfiguration().computeFullPath(false)).isEqualTo("/camel-whatsapp/webhook");
    }

    @Test
    void webhookPathOfWebhookEndpointIsUsed() {
        WebhookEndpoint endpoint = context.getEndpoint(
                "webhook:whatsapp:123?authorizationToken=token&webhookPath=my/path&webhookBasePath=base",
                WebhookEndpoint.class);

        assertThat(endpoint.getConfiguration().getWebhookPath()).isEqualTo("my/path");
        assertThat(endpoint.getConfiguration().computeFullPath(false)).isEqualTo("/base/my/path");
    }
}
