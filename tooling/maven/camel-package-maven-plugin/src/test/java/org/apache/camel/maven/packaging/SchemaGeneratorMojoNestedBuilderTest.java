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
package org.apache.camel.maven.packaging;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CAMEL-28308: the fluent builders of the data formats and languages are nested classes, such as
 * {@code JsonDataFormat.Builder} and {@code ExpressionDefinition.AbstractBuilder}, and their Javadoc is generated from
 * the annotations of the options as well.
 */
class SchemaGeneratorMojoNestedBuilderTest {

    @Test
    void findsTheBuildersOfTheClassAndOfItsSuperClasses() {
        assertThat(SchemaGeneratorMojo.nestedBuilders(FooDataFormat.class))
                .containsExactlyInAnyOrder(FooDataFormat.Builder.class, BaseDefinition.AbstractBuilder.class);
    }

    @Test
    void noBuilders() {
        assertThat(SchemaGeneratorMojo.nestedBuilders(Object.class)).isEmpty();
    }

    @SuppressWarnings("unused")
    private static class BaseDefinition {

        protected abstract static class AbstractBuilder<T extends AbstractBuilder<T>> {
        }

        private static final class Helper {
        }
    }

    @SuppressWarnings("unused")
    private static final class FooDataFormat extends BaseDefinition {

        public static final class Builder extends AbstractBuilder<Builder> {
        }

        // not static, so no builder of the options
        private final class Inner {
        }
    }
}
