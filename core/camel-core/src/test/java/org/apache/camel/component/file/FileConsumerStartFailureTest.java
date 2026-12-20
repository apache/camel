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
package org.apache.camel.component.file;

import org.apache.camel.ContextTestSupport;
import org.apache.camel.ServiceStatus;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.component.file.strategy.FileIdempotentChangedRepositoryReadLockStrategy;
import org.apache.camel.spi.Registry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A file consumer that fails to start reports the cause, not a NullPointerException on its scheduler.
 */
class FileConsumerStartFailureTest extends ContextTestSupport {

    @Override
    protected Registry createCamelRegistry() throws Exception {
        Registry registry = super.createCamelRegistry();
        // an idempotent read lock without its idempotent repository fails when it starts
        registry.bind("myLock", new FileIdempotentChangedRepositoryReadLockStrategy());
        return registry;
    }

    @Override
    public boolean isUseRouteBuilder() {
        return false;
    }

    @Test
    void startFailureKeepsCause() throws Exception {
        context.addRoutes(new RouteBuilder() {
            @Override
            public void configure() {
                from(fileUri("?initialDelay=0&delay=10&exclusiveReadLockStrategy=#myLock")).routeId("files")
                        .autoStartup(false)
                        .to("mock:result");
            }
        });
        context.start();

        assertThatThrownBy(() -> context.getRouteController().startRoute("files"))
                .hasStackTraceContaining("idempotentRepository must be specified")
                .satisfies(e -> {
                    for (Throwable t = e; t != null; t = t.getCause()) {
                        assertThat(t).isNotInstanceOf(NullPointerException.class);
                    }
                });
        assertThat(context.getRouteController().getRouteStatus("files")).isNotEqualTo(ServiceStatus.Started);
    }

    @ParameterizedTest
    @ValueSource(strings = { "idempotent", "idempotent-changed", "idempotent-rename" })
    void idempotentReadLockWithoutRepositoryFailsEarly(String readLock) {
        context.start();

        assertThatThrownBy(() -> context.getEndpoint(fileUri("?noop=true&readLock=" + readLock)))
                .hasStackTraceContaining("IdempotentRepository must be configured when using readLock=" + readLock)
                .hasStackTraceContaining("set the idempotentRepository option");
    }
}
