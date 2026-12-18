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
package org.apache.camel.dsl.jbang.core.commands.infra;

import java.lang.reflect.InvocationTargetException;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CAMEL-28508: a service whose constructor fails reports its own error, as it did with Class.newInstance(), and not an
 * InvocationTargetException without a message that the CLI would print as the error line.
 */
class InfraRunNewServiceTest {

    public static class GoodService {
    }

    public static class FailingService {
        public FailingService() {
            throw new IllegalStateException("Docker is not running");
        }
    }

    public static class ErrorService {
        public ErrorService() {
            throw new NoClassDefFoundError("org/testcontainers/Missing");
        }
    }

    @Test
    void createsTheService() throws Exception {
        assertThat(InfraRun.newService(GoodService.class)).isInstanceOf(GoodService.class);
    }

    @Test
    void aFailingConstructorSurfacesItsOwnException() {
        assertThatThrownBy(() -> InfraRun.newService(FailingService.class))
                .isExactlyInstanceOf(IllegalStateException.class)
                .hasMessage("Docker is not running");
    }

    @Test
    void anErrorStaysWrapped() {
        // only exceptions are unwrapped, an Error is not rethrown as if the method could throw it
        assertThatThrownBy(() -> InfraRun.newService(ErrorService.class))
                .isExactlyInstanceOf(InvocationTargetException.class)
                .hasCauseExactlyInstanceOf(NoClassDefFoundError.class);
    }
}
