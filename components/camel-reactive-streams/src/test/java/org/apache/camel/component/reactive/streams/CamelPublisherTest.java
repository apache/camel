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

package org.apache.camel.component.reactive.streams;

import java.lang.reflect.Field;

import org.apache.camel.component.reactive.streams.engine.CamelPublisher;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class CamelPublisherTest {

    @Test
    void testCustomComponentNameUsesConfiguredBackpressureStrategy() throws Exception {
        DefaultCamelContext context = new DefaultCamelContext();

        ReactiveStreamsComponent component = new ReactiveStreamsComponent();
        component.setBackpressureStrategy(ReactiveStreamsBackpressureStrategy.LATEST);

        // Register the component under a custom name.
        context.addComponent("my-streams", component);

        try {
            context.start();

            // Obtain the service from the custom component.
            var service = component.getReactiveStreamsService();

            // Create a publisher without attaching a route producer.
            var publisher = service.fromStream("test-stream");

            // UnwrappingPublisher wraps the actual CamelPublisher.
            Field delegateField = publisher.getClass().getDeclaredField("delegate");
            delegateField.setAccessible(true);

            Object delegate = delegateField.get(publisher);

            assertInstanceOf(CamelPublisher.class, delegate);

            // Read the strategy from the underlying CamelPublisher.
            Field strategyField = CamelPublisher.class.getDeclaredField("backpressureStrategy");
            strategyField.setAccessible(true);

            assertEquals(
                    ReactiveStreamsBackpressureStrategy.LATEST,
                    strategyField.get(delegate));
        } finally {
            context.stop();
        }
    }
}
