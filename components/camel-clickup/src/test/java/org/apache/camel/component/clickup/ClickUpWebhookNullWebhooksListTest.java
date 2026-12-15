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
package org.apache.camel.component.clickup;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.clickup.util.ClickUpMockRoutes;
import org.apache.camel.component.clickup.util.ClickUpTestSupport;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.test.junit6.TestExecutionConfiguration;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that a null {@code webhooks} list in the ClickUp API response for
 * {@code getWebhooks} is handled without a NullPointerException (CAMEL-27947).
 *
 * <p>{@code ClickUpServiceApiImpl.getWebhooks} guards against a null list by
 * returning {@code Set.of()} instead. When the resulting set contains no webhook
 * matching the endpoint URL, {@code ClickUpWebhookService.registerWebhook} throws
 * a {@link RuntimeException} with a readable message rather than propagating a
 * {@link NullPointerException}.
 */
class ClickUpWebhookNullWebhooksListTest extends ClickUpTestSupport {

    private static final Set<String> EVENTS = new HashSet<>(List.of("taskTimeTrackedUpdated"));
    private static final String WEBHOOK_ALREADY_EXISTS_JSON = "messages/webhook-already-exists.json";

    @Override
    public void configureTest(TestExecutionConfiguration testExecutionConfiguration) {
        super.configureTest(testExecutionConfiguration);
        testExecutionConfiguration.withUseRouteBuilder(false);
    }

    @Test
    void testGetWebhooksReturningNullListDoesNotThrowNpe() throws Exception {
        ClickUpMockRoutes.MockProcessor<String> deleteMockProcessor
                = getMockRoutes().getMock("DELETE", "webhook/");
        deleteMockProcessor.clearRecordedMessages();

        try (DefaultCamelContext mockContext = new DefaultCamelContext()) {
            mockContext.addRoutes(getMockRoutes());
            mockContext.start();

            waitForClickUpMockAPI();
            addWebhookRoute();

            // createWebhook → OAUTH_171 → getWebhooks → null list → no match → RuntimeException (not NPE)
            assertThatThrownBy(() -> context().start())
                    .isInstanceOf(RuntimeException.class)
                    .isNotInstanceOf(NullPointerException.class)
                    .hasMessageContaining("Cannot find the matching webhook");

            assertThatCode(() -> context().stop()).doesNotThrowAnyException();

            // No DELETE should have been issued because registeredWebhook was never set
            assertThat(deleteMockProcessor.getRecordedMessages()).isEmpty();
        }
    }

    private void addWebhookRoute() throws Exception {
        context().addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                String apiMockBaseUrl = "http://localhost:" + port + "/clickup-api-mock";
                fromF("webhook:clickup:%s?authorizationToken=%s&webhookSecret=%s&events=%s&webhookAutoRegister=true&baseUrl=%s",
                        WORKSPACE_ID, AUTHORIZATION_TOKEN, WEBHOOK_SECRET, String.join(",", EVENTS), apiMockBaseUrl)
                        .id("webhook")
                        .to("mock:endpoint");
            }
        });
    }

    @Override
    protected ClickUpMockRoutes createMockRoutes() {
        ClickUpMockRoutes clickUpMockRoutes = new ClickUpMockRoutes(port.getPort());

        clickUpMockRoutes.addEndpoint(
                "health",
                "GET",
                true,
                String.class,
                () -> "");

        try (InputStream content = getClass().getClassLoader().getResourceAsStream(WEBHOOK_ALREADY_EXISTS_JSON)) {
            assert content != null;
            String responseBody;
            try {
                responseBody = new String(content.readAllBytes());
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
            // createWebhook responds with OAUTH_171 (400) → triggers the getWebhooks fallback
            clickUpMockRoutes.addErrorEndpoint(
                    "team/" + WORKSPACE_ID + "/webhook",
                    "POST",
                    true,
                    400,
                    () -> responseBody);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        // getWebhooks returns a body with a null "webhooks" field — exercises the null-guard
        clickUpMockRoutes.addEndpoint(
                "team/" + WORKSPACE_ID + "/webhook",
                "GET",
                true,
                String.class,
                () -> "{\"webhooks\": null}");

        // DELETE mock is present so we can assert it was never called
        clickUpMockRoutes.addEndpoint(
                "webhook/",
                "DELETE",
                false,
                String.class,
                () -> "{}");

        return clickUpMockRoutes;
    }
}
