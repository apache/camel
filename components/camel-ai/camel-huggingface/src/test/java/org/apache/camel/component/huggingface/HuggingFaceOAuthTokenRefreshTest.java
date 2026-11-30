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
package org.apache.camel.component.huggingface;

import java.lang.reflect.Field;

import org.apache.camel.Exchange;
import org.apache.camel.component.huggingface.tasks.TaskPredictor;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that {@code HuggingFaceProducer} re-resolves the OAuth token from the configured profile on every call to
 * {@link HuggingFaceProducer#process(Exchange)}, not just once at startup. This is the fix for CAMEL-27752.
 * <p>
 * The OAuth factory used is the {@link StubHuggingFaceOAuthFactory} registered via the
 * {@code META-INF/services/org/apache/camel/oauth-client-authentication-factory} service file.
 */
class HuggingFaceOAuthTokenRefreshTest {

    /** A {@link TaskPredictor} stub that does nothing on predict. */
    static class NoOpPredictor implements TaskPredictor {
        @Override
        public void loadModel() {
        }

        @Override
        public void predict(Exchange exchange) {
        }

        @Override
        public void setEndpoint(HuggingFaceEndpoint endpoint) {
        }

        @Override
        public void close() {
        }
    }

    @Test
    void oauthTokenIsReResolvedOnEveryProcess() throws Exception {
        StubHuggingFaceOAuthFactory.setToken("first-token");

        try (DefaultCamelContext context = new DefaultCamelContext()) {
            context.start();

            HuggingFaceConfiguration config = new HuggingFaceConfiguration();
            config.setOauthProfile("test-profile");

            HuggingFaceEndpoint endpoint = new HuggingFaceEndpoint(null, null, config);
            endpoint.setCamelContext(context);

            HuggingFaceProducer producer = new HuggingFaceProducer(endpoint);

            // Inject the stub predictor without calling doStart() (which would try to load a real DJL model)
            Field predictorField = HuggingFaceProducer.class.getDeclaredField("predictor");
            predictorField.setAccessible(true);
            predictorField.set(producer, new NoOpPredictor());

            // First process(): token should be "first-token"
            producer.process(new DefaultExchange(context));
            assertEquals("first-token", config.getAuthToken(),
                    "config.authToken must be updated to the token resolved at request time");

            // Simulate token rotation (the original token expired)
            StubHuggingFaceOAuthFactory.setToken("second-token");

            // Second process(): the new token must be picked up, not the one from the first call
            producer.process(new DefaultExchange(context));
            assertEquals("second-token", config.getAuthToken(),
                    "config.authToken must be re-resolved on every process(), not cached from the first call");
        } finally {
            StubHuggingFaceOAuthFactory.setToken("hf-stub-token");
        }
    }
}
