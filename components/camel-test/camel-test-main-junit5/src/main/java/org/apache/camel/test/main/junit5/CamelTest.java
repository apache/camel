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
package org.apache.camel.test.main.junit5;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Tests a Camel Main application with a context dedicated to this test method, even with
 * {@code @TestInstance(PER_CLASS)}. Class-level {@link CamelMainTest} configuration is applied first, followed by the
 * method's configuration. This annotation includes {@link Test} and can be used without {@link CamelMainTest}.
 */
@Target({ ElementType.METHOD, ElementType.ANNOTATION_TYPE })
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Test
@ExtendWith(CamelMainExtension.class)
public @interface CamelTest {

    /**
     * Shorthand for {@link #routeLocations()}. Both arrays are appended to {@code camel.main.routesIncludePattern}.
     */
    String[] value() default {};

    /**
     * Route resources to append to {@code camel.main.routesIncludePattern}. If neither this attribute nor
     * {@link #value()} is set, a {@code TestClass.camel.yaml} resource in the test class's package is used if present.
     * The appropriate route DSL must be on the test classpath.
     */
    String[] routeLocations() default {};

    /**
     * Property overrides in {@code key=value} format, as in {@link CamelMainTest#properties()}. Method properties take
     * precedence over class-level properties.
     */
    String[] properties() default {};

    /**
     * Properties resources to append to {@code camel.component.properties.location}. If empty, an optional
     * {@code TestClass.properties} resource in the test class's package is used.
     */
    String[] propertyLocations() default {};

    /**
     * Endpoint patterns to replace with mock endpoints without creating or sending to the original endpoints. Query
     * parameters are removed from the mock URI. Unlike {@link CamelMainTest#mockEndpointsAndSkip()}, this also works
     * when the original component is unavailable or cannot be initialized. Mock patterns take precedence over
     * {@link #stubEndpoints()}.
     */
    String[] mockEndpoints() default {};

    /**
     * Endpoint patterns to replace with stub endpoints without creating the original endpoints. Query parameters are
     * removed from the stub URI.
     */
    String[] stubEndpoints() default {};
}
