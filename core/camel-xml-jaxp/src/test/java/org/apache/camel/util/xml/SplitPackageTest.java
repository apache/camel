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
package org.apache.camel.util.xml;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;

import org.apache.camel.util.xml.pretty.XmlPrettyPrinter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * camel-xml-jaxp depends on camel-xml-jaxp-util, so both JARs are always on the classpath together. They must not have
 * classes in the same Java package (a split package), which Quarkus warns about and OSGi and JPMS do not allow.
 */
public class SplitPackageTest {

    @Test
    public void testNoSplitPackageWithXmlJaxpUtil() throws Exception {
        Set<String> jaxp = packagesOf(StringSource.class);
        Set<String> jaxpUtil = packagesOf(XmlPrettyPrinter.class);
        Assertions.assertFalse(jaxp.isEmpty());
        Assertions.assertFalse(jaxpUtil.isEmpty());

        Set<String> shared = new TreeSet<>(jaxp);
        shared.retainAll(jaxpUtil);
        Assertions.assertTrue(shared.isEmpty(),
                "camel-xml-jaxp and camel-xml-jaxp-util must not share a Java package, but both have classes in: " + shared);
    }

    private static Set<String> packagesOf(Class<?> type) throws IOException, URISyntaxException {
        Path location = Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
        Set<String> answer = new TreeSet<>();
        if (Files.isDirectory(location)) {
            try (Stream<Path> files = Files.walk(location)) {
                files.filter(p -> p.toString().endsWith(".class"))
                        .map(p -> location.relativize(p.getParent()).toString())
                        .forEach(dir -> answer.add(dir.replace(location.getFileSystem().getSeparator(), ".")));
            }
        } else {
            try (JarFile jar = new JarFile(location.toFile())) {
                jar.stream()
                        .map(JarEntry::getName)
                        .filter(n -> n.endsWith(".class") && n.lastIndexOf('/') > 0)
                        .forEach(n -> answer.add(n.substring(0, n.lastIndexOf('/')).replace('/', '.')));
            }
        }
        // META-INF/versions/... and the default package are not packages of the module
        answer.removeIf(p -> p.isEmpty() || p.startsWith("META-INF"));
        return answer;
    }
}
