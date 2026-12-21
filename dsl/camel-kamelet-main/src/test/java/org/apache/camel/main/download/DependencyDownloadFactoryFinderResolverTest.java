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

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.impl.engine.DefaultClassResolver;
import org.apache.camel.spi.FactoryFinder;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class DependencyDownloadFactoryFinderResolverTest {

    private static final String PATH = "META-INF/services/org/apache/camel/language/";

    @Test
    void aKeyNotFoundIsLookedUpAgainWhenAJarIsAdded() throws Exception {
        // the language JAR is not on the classpath until it is downloaded
        AtomicBoolean onClasspath = new AtomicBoolean();
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            DefaultClassResolver classResolver = new DefaultClassResolver(context) {
                @Override
                public InputStream loadResourceAsStream(String uri) {
                    if (onClasspath.get() && (PATH + "fake").equals(uri)) {
                        return new ByteArrayInputStream("class=java.lang.String".getBytes(StandardCharsets.UTF_8));
                    }
                    return super.loadResourceAsStream(uri);
                }
            };
            DependencyDownloadFactoryFinderResolver resolver
                    = new DependencyDownloadFactoryFinderResolver(context, new KnownDependenciesResolver(context, null, null));
            FactoryFinder finder = resolver.resolveFactoryFinder(classResolver, PATH);
            // a lookup before the download, such as for the JSON schema of the language, misses
            assertEquals(Optional.empty(), finder.findClass("fake"));

            onClasspath.set(true);
            // the miss is kept until a JAR is added
            assertEquals(Optional.empty(), finder.findClass("fake"));
            resolver.onDownloadedFile(new File("camel-fake.jar"));
            assertSame(String.class, finder.findClass("fake").orElse(null));
        }
    }
}
