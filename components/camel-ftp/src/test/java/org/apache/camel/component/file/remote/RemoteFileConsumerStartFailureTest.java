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
package org.apache.camel.component.file.remote;

import org.apache.camel.BindToRegistry;
import org.apache.camel.Consumer;
import org.apache.camel.Endpoint;
import org.apache.camel.component.file.GenericFileProcessStrategy;
import org.apache.camel.component.file.strategy.GenericFileNoOpProcessStrategy;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A remote file consumer that fails to start reports the cause, not a NullPointerException on its scheduler. The
 * process strategy starts before the consumer connects, so no server is needed.
 */
class RemoteFileConsumerStartFailureTest extends CamelTestSupport {

    @BindToRegistry("failingStrategy")
    private final GenericFileProcessStrategy<?> failingStrategy = new GenericFileNoOpProcessStrategy<>() {
        @Override
        protected void doStart() {
            throw new IllegalStateException("Cannot start the process strategy");
        }
    };

    @ParameterizedTest
    @ValueSource(strings = { "ftp", "ftps", "sftp" })
    void startFailureKeepsCause(String scheme) throws Exception {
        Endpoint endpoint = context.getEndpoint(scheme + "://localhost/inbox?processStrategy=#failingStrategy");
        Consumer consumer = endpoint.createConsumer(exchange -> {
        });

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> ServiceHelper.startService(consumer));
        assertEquals("Cannot start the process strategy", e.getMessage());
        assertFalse(ServiceHelper.isStarted(consumer));
    }
}
