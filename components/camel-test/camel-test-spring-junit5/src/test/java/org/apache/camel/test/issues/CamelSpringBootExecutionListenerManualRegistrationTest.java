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
package org.apache.camel.test.issues;

import org.apache.camel.CamelContext;
import org.apache.camel.ServiceStatus;
import org.apache.camel.test.spring.junit5.CamelSpringBootExecutionListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestExecutionListeners;
import org.springframework.test.context.junit.jupiter.SpringExtension;
import org.springframework.test.context.support.DependencyInjectionTestExecutionListener;
import org.springframework.test.context.support.DirtiesContextTestExecutionListener;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * When {@link CamelSpringBootExecutionListener} is registered manually without {@code @CamelSpringBootTest} (so
 * {@link CamelSpringBootExecutionListener.ReloadedContextListener} is absent), {@code beforeTestMethod} must not defer
 * starting the context (CAMEL-28929).
 */
@Isolated("The no-start flags are global state")
@ExtendWith(SpringExtension.class)
@TestExecutionListeners({
        CamelSpringBootExecutionListener.class,
        DependencyInjectionTestExecutionListener.class,
        DirtiesContextTestExecutionListener.class
})
@ContextConfiguration(classes = CamelSpringBootExecutionListenerManualRegistrationTest.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
public class CamelSpringBootExecutionListenerManualRegistrationTest {

    @Autowired
    private CamelContext camelContext;

    @Test
    void testContextStartsWithoutReloadedListener() {
        assertEquals(ServiceStatus.Started, camelContext.getStatus());
    }

    @Configuration
    static class Config extends CamelSpringBootTestConfiguration {
    }
}
