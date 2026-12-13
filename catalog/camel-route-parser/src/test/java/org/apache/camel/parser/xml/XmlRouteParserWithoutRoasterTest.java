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
package org.apache.camel.parser.xml;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The XML parsers stay when the Java DSL parser (built on Roaster) is removed, so they must not need Roaster: Roaster
 * is a provided dependency, and users such as camel-report-maven-plugin do not have it.
 */
public class XmlRouteParserWithoutRoasterTest {

    private static final String FILE = "src/test/resources/org/apache/camel/parser/xml/myfiltercamel.xml";

    @Test
    void testXmlRouteParserWithoutRoaster() throws Exception {
        try (URLClassLoader loader = new NoRoasterClassLoader()) {
            // the class loader really hides Roaster
            assertThrows(ClassNotFoundException.class,
                    () -> loader.loadClass("org.jboss.forge.roaster.Roaster"));

            Class<?> parser = loader.loadClass("org.apache.camel.parser.XmlRouteParser");
            assertEquals(loader, parser.getClassLoader());

            // the simple expressions of the route, where filter is a predicate
            List<Object> expressions = new ArrayList<>();
            Method method = parser.getMethod("parseXmlRouteSimpleExpressions", InputStream.class, String.class,
                    String.class, List.class);
            try (InputStream is = new FileInputStream(FILE)) {
                method.invoke(null, is, "src/test/resources", FILE, expressions);
            }
            assertEquals(1, expressions.size());
            Object detail = expressions.get(0);
            assertEquals("${body} == 'Camel'", detail.getClass().getMethod("getSimple").invoke(detail));
            assertTrue((Boolean) detail.getClass().getMethod("isPredicate").invoke(detail));

            // the endpoints and the tree of the route
            List<Object> endpoints = new ArrayList<>();
            method = parser.getMethod("parseXmlRouteEndpoints", InputStream.class, String.class, String.class,
                    List.class);
            try (InputStream is = new FileInputStream(FILE)) {
                method.invoke(null, is, "src/test/resources", FILE, endpoints);
            }
            assertEquals(2, endpoints.size());

            method = parser.getMethod("parseXmlRouteTree", InputStream.class, String.class, String.class);
            try (InputStream is = new FileInputStream(FILE)) {
                List<?> tree = (List<?>) method.invoke(null, is, "src/test/resources", FILE);
                assertEquals(1, tree.size());
            }
        }
    }

    /**
     * Loads the classes of camel-route-parser itself (so they are not taken from the class loader of the test), and
     * refuses the classes of Roaster.
     */
    private static final class NoRoasterClassLoader extends URLClassLoader {

        NoRoasterClassLoader() throws Exception {
            super(classPath(), ClassLoader.getPlatformClassLoader());
        }

        private static URL[] classPath() throws Exception {
            List<URL> urls = new ArrayList<>();
            for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
                if (!entry.contains("roaster")) {
                    urls.add(new File(entry).toURI().toURL());
                }
            }
            return urls.toArray(new URL[0]);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.startsWith("org.jboss.forge.roaster.")) {
                throw new ClassNotFoundException(name);
            }
            return super.loadClass(name, resolve);
        }
    }

}
