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
package org.apache.camel.main.download;

import org.apache.camel.tooling.maven.MavenGav;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CatalogDependencyResolverTest {

    @Test
    void scopeOfACamelShorthand() {
        MavenGav gav = CatalogDependencyResolver.resolve("camel:observability-services#runtime", null);

        assertEquals("org.apache.camel", gav.getGroupId());
        assertEquals("camel-observability-services", gav.getArtifactId());
        assertEquals("runtime", gav.getScope());
    }

    @Test
    void scopeOfCamelArtifactId() {
        MavenGav gav = CatalogDependencyResolver.resolve("camel-observability-services#provided", null);

        assertEquals("org.apache.camel", gav.getGroupId());
        assertEquals("camel-observability-services", gav.getArtifactId());
        assertEquals("provided", gav.getScope());
    }

    @Test
    void scopeOfCoordinates() {
        MavenGav gav = CatalogDependencyResolver.resolve("org.example:lib:1.2.3#runtime", null);

        assertEquals("org.example", gav.getGroupId());
        assertEquals("lib", gav.getArtifactId());
        assertEquals("1.2.3", gav.getVersion());
        assertEquals("runtime", gav.getScope());
    }

    @Test
    void noScope() {
        assertNull(CatalogDependencyResolver.resolve("camel:observability-services", null).getScope());
        assertNull(CatalogDependencyResolver.resolve("org.example:lib:1.2.3", null).getScope());
        // a # without a scope is no scope
        assertNull(CatalogDependencyResolver.resolve("org.example:lib:1.2.3#", null).getScope());
    }
}
