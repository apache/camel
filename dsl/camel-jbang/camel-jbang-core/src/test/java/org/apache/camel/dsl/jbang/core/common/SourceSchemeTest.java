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
package org.apache.camel.dsl.jbang.core.common;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class SourceSchemeTest {

    @ParameterizedTest
    @ValueSource(strings = {
            "C:\\dir", "c:/dir", "C:\\", "C:", "C:\\dir\\hello.camel.yaml", "dir", ".", "/dir", "dir/hello.camel.yaml", "" })
    void aPathHasNoScheme(String name) {
        assertThat(SourceScheme.getScheme(name)).isNull();
    }

    @ParameterizedTest
    @CsvSource({
            "file:C:\\dir, file", "file:hello.camel.yaml, file", "classpath:hello.camel.yaml, classpath",
            "github:apache:camel:hello.yaml, github", "https://github.com/apache/camel, https" })
    void theSchemeIsBeforeTheFirstColon(String name, String scheme) {
        assertThat(SourceScheme.getScheme(name)).isEqualTo(scheme);
    }
}
