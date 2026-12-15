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
package org.apache.camel.dsl.jbang.core.commands.update;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

/**
 * Writes jars of upgrade recipes for the tests, as the Camel upgrade recipes have them.
 */
final class RecipesJars {

    private RecipesJars() {
    }

    /**
     * Writes a jar of recipes.
     *
     * @param jar                the jar to write
     * @param versionsProperties the entries of the versions.properties at the root of the jar, or null for none
     * @param files              pairs of the name of a file in META-INF/rewrite and the name of the recipe in it
     */
    static Path write(Path jar, Map<String, String> versionsProperties, String... files) throws IOException {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            if (versionsProperties != null) {
                out.putNextEntry(new ZipEntry("versions.properties"));
                StringBuilder sb = new StringBuilder("# the versions the recipes update to\n");
                versionsProperties.forEach((k, v) -> sb.append(k).append('=').append(v).append('\n'));
                out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
            for (int i = 0; i < files.length; i += 2) {
                out.putNextEntry(new ZipEntry("META-INF/rewrite/" + files[i]));
                // with the line separator of the platform, which camel update run splits the yaml with
                String nl = System.lineSeparator();
                out.write(("---" + nl + "type: specs.openrewrite.org/v1beta/recipe" + nl + "name: " + files[i + 1] + nl
                           + "displayName: Migrates Camel" + nl)
                        .getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return jar;
    }
}
