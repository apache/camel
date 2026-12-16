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
 * Verifies that stopping a context whose webhook registration failed does not issue a DELETE request and does not throw
 * an exception (CAMEL-27947).
 *
 * <p>
 * When {@code createWebhook} returns a non-OAUTH_171 error the endpoint's {@code registeredWebhook} field is never set.
 * A subsequent stop — which BaseService calls internally after a failed start — must therefore be a no-op.
 */
class ClickUpWebhookStopAfterFailedRegistrationTest extends ClickUpTestSupport {

    private static final Set<String> EVENTS = new HashSet<>(List.of("taskTimeTrackedUpdated"));

    @Override
    public void configureTest(TestExecutionConfiguration testExecutionConfiguration) {
        super.configureTest(testExecutionConfiguration);
        testExecutionConfiguration.withUseRouteBuilder(false);
    }

    @Test
    void testStopAfterFailedRegistrationDoesNotCallDelete() throws Exception {
        ClickUpMockRoutes.MockProcessor<String> deleteMockProcessor
                = getMockRoutes().getMock("DELETE", "webhook/");
        deleteMockProcessor.clearRecordedMessages();

        try (DefaultCamelContext mockContext = new DefaultCamelContext()) {
            mockContext.addRoutes(getMockRoutes());
            mockContext.start();

            waitForClickUpMockAPI();
            addWebhookRoute();

            // createWebhook returns a non-OAUTH_171 error → registerWebhook throws → start() throws
            assertThatThrownBy(() -> context().start())
                    .isInstanceOf(Exception.class);

            // A BaseService.start() that fails calls stop() on itself; simulate that here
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

        // createWebhook returns an unrecognised error (not OAUTH_171) → registration fails
        clickUpMockRoutes.addErrorEndpoint(
                "team/" + WORKSPACE_ID + "/webhook",
                "POST",
                true,
                400,
                () -> "{\"err\": \"Internal Server Error\", \"ECODE\": \"SERVER_ERROR\"}");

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
