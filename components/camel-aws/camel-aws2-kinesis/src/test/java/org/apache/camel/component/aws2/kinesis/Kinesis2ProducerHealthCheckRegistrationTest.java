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
package org.apache.camel.component.aws2.kinesis;

import java.util.Collection;
import java.util.Optional;

import org.apache.camel.CamelContext;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.health.HealthCheck;
import org.apache.camel.health.HealthCheckHelper;
import org.apache.camel.health.HealthCheckRegistry;
import org.apache.camel.health.HealthCheckRepository;
import org.apache.camel.impl.health.DefaultHealthCheckRegistry;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.kinesis.KinesisClient;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryRequest;
import software.amazon.awssdk.services.kinesis.model.DescribeStreamSummaryResponse;
import software.amazon.awssdk.services.kinesis.model.StreamDescriptionSummary;
import software.amazon.awssdk.services.kinesis.model.StreamStatus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The producer adds its health check to the producers repository when it starts, and removes it when it stops.
 */
public class Kinesis2ProducerHealthCheckRegistrationTest extends CamelTestSupport {

    @Override
    protected CamelContext createCamelContext() throws Exception {
        CamelContext context = super.createCamelContext();

        KinesisClient kinesisClient = mock(KinesisClient.class);
        when(kinesisClient.describeStreamSummary(any(DescribeStreamSummaryRequest.class)))
                .thenReturn(DescribeStreamSummaryResponse.builder()
                        .streamDescriptionSummary(StreamDescriptionSummary.builder().streamStatus(StreamStatus.ACTIVE).build())
                        .build());
        context.getRegistry().bind("kinesisClient", kinesisClient);

        // producer health checks are disabled by default
        HealthCheckRegistry registry = new DefaultHealthCheckRegistry();
        registry.setCamelContext(context);
        HealthCheckRepository producers = (HealthCheckRepository) registry.resolveById("producers");
        producers.setEnabled(true);
        registry.register(producers);
        context.getCamelContextExtension().addContextPlugin(HealthCheckRegistry.class, registry);
        return context;
    }

    @Override
    protected RouteBuilder createRouteBuilder() {
        return new RouteBuilder() {
            @Override
            public void configure() {
                from("direct:start").routeId("kinesis")
                        .to("aws2-kinesis://testStream?amazonKinesisClient=#kinesisClient&region=eu-west-1");
            }
        };
    }

    private Optional<HealthCheck.Result> producerCheck() {
        Collection<HealthCheck.Result> results = HealthCheckHelper.invokeReadiness(context);
        return results.stream().filter(r -> r.getCheck().getId().startsWith("producer:aws2-kinesis")).findFirst();
    }

    @Test
    public void registeredWhileTheProducerRuns() throws Exception {
        Optional<HealthCheck.Result> result = producerCheck();
        assertTrue(result.isPresent(), "the aws2-kinesis producer health check is registered");
        assertEquals(HealthCheck.State.UP, result.get().getState());

        context.getRouteController().stopRoute("kinesis");

        assertTrue(producerCheck().isEmpty(),
                "the aws2-kinesis producer health check is removed when the producer stops");
    }
}
