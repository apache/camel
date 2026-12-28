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

import org.apache.camel.test.junit5.CamelTestSupport;
import org.apache.camel.test.junit5.util.ExtensionHelper;
import org.apache.camel.test.spring.junit5.CamelSpringBootTest;
import org.apache.camel.test.spring.junit5.CamelSpringTest;
import org.apache.camel.test.spring.junit5.CamelSpringTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.StaticApplicationContext;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * CamelTestSupport creates its own CamelContext, which is not the one of the Spring context that has the routes. So a
 * test class that is also annotated with CamelSpringBootTest must be refused, instead of using an empty CamelContext
 * (CAMEL-28620).
 */
public class CamelSpringBootTestWithCamelTestSupportTest {

    @Test
    public void testCamelTestSupportIsRefused() {
        assertRefused(new SpringBootWithCamelTestSupport());
    }

    @Test
    public void testCamelSpringTestSupportIsRefused() {
        assertRefused(new SpringBootWithCamelSpringTestSupport());
    }

    @Test
    public void testAnnotationOnBaseClassIsRefused() {
        // the annotation is not @Inherited, but its JUnit extension is also active for the subclasses
        assertRefused(new SpringBootOnBaseClass());
    }

    @Test
    public void testCamelSpringTestIsAccepted() {
        // tests of several components combine CamelSpringTest with CamelTestSupport on purpose
        assertDoesNotThrow(() -> ExtensionHelper.hasUnsupported(SpringWithCamelTestSupport.class));
    }

    private static void assertRefused(CamelTestSupport test) {
        RuntimeException e = assertThrows(RuntimeException.class, test::setUp);

        String message = String.valueOf(e.getMessage());
        assertTrue(message.startsWith("Spring Boot detected"), message);
        assertTrue(message.contains("extends CamelTestSupport"), message);
        assertTrue(message.contains("@Autowired"), message);
    }

    @CamelSpringBootTest
    static class SpringBootWithCamelTestSupport extends CamelTestSupport {
    }

    @CamelSpringBootTest
    static class SpringBootWithCamelSpringTestSupport extends CamelSpringTestSupport {

        @Override
        protected AbstractApplicationContext createApplicationContext() {
            return new StaticApplicationContext();
        }
    }

    static class SpringBootOnBaseClass extends SpringBootWithCamelTestSupport {
    }

    @CamelSpringTest
    static class SpringWithCamelTestSupport extends CamelTestSupport {
    }
}
