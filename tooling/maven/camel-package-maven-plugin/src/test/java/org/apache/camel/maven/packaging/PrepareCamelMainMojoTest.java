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

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.MainModel;
import org.apache.maven.project.MavenProject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class PrepareCamelMainMojoTest {

    @Test
    public void testMyParser() throws Exception {
        String fileName = "src/test/java/org/apache/camel/maven/packaging/MyConfiguration.java";

        List<MainModel.MainOptionModel> list = PrepareCamelMainMojo.parseConfigurationSource(fileName);
        assertNotNull(list);
        assertEquals(40, list.size());

        assertEquals("name", list.get(0).getName());
        assertEquals("java.lang.String", list.get(0).getJavaType());
        assertNull(list.get(0).getDefaultValue());
        assertEquals("Sets the name of the CamelContext.", list.get(0).getDescription());

        assertEquals("shutdownTimeout", list.get(4).getName());
        assertEquals("int", list.get(4).getJavaType());
        assertEquals(300, list.get(4).getDefaultValue());
        assertEquals("Timeout in seconds to graceful shutdown Camel.", list.get(4).getDescription());

        assertEquals("tracing", list.get(25).getName());
        assertEquals("boolean", list.get(25).getJavaType());
        assertTrue(list.get(25).isDeprecated());

        // the default, security category and insecure value come from @Metadata
        MainModel.MainOptionModel verifySsl = list.get(39);
        assertEquals("verifySsl", verifySsl.getName());
        assertEquals("boolean", verifySsl.getType());
        assertEquals(true, verifySsl.getDefaultValue());
        assertEquals("insecure:ssl", verifySsl.getSecurity());
        assertEquals("false", verifySsl.getInsecureValue());
    }

    @Test
    public void testDescriptionFromMetadata() throws Exception {
        // CAMEL-28308: the description of @Metadata, else the Javadoc of the setter
        Path file = Path.of("src/test/java/org/apache/camel/maven/packaging/MyMainDocsConfiguration.java");
        OptionDocsReport report = new OptionDocsReport();
        OptionJavadocWriter javadoc = new OptionJavadocWriter();

        List<MainModel.MainOptionModel> list = PrepareCamelMainMojo.parseConfigurationSource(
                file.toFile(), PrepareCamelMainMojoTest::loadClass, report, true, javadoc);

        assertEquals(4, list.size());
        // a description of two string literals, read from the compiled class
        assertEquals("The name of the application.", option(list, "name").getDescription());
        assertEquals("The port to connect to.", option(list, "port").getDescription());
        assertEquals("The host to connect to.", option(list, "host").getDescription());
        // @Metadata without a default keeps the default of the initializer
        assertEquals(true, option(list, "enabled").getDefaultValue());
        assertEquals(1, report.javadocOnlyCount());
        assertEquals(1, report.differentCount());

        String out = javadoc.update(Files.readString(file));
        assertTrue(out.contains("""
                    /**
                     * The name of the application.
                     */
                    public void setName(String name) {
                """), out);
        assertTrue(out.contains("""
                    /**
                     * The name of the application.
                     */
                    public MyMainDocsConfiguration withName(String name) {
                """), out);
        // the setter without Javadoc gets one
        assertTrue(out.contains("""
                    /**
                     * The host to connect to.
                     */
                    public void setHost(String host) {
                """), out);
        // the description of port is its Javadoc: left alone
        assertEquals(2, out.split("The port to connect to.", -1).length - 1);
    }

    private static MainModel.MainOptionModel option(List<MainModel.MainOptionModel> list, String name) {
        return list.stream().filter(o -> name.equals(o.getName())).findFirst().orElseThrow();
    }

    private static List<String> enumConstants(String file, String name) throws Exception {
        Matcher matcher = Pattern.compile("enum " + name + " \\{([^;}]+)").matcher(Files.readString(Path.of(file)));
        assertTrue(matcher.find(), name);
        return Arrays.stream(matcher.group(1).split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static Class<?> loadClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    // runs the generator on the sources of camel-main and camel-api, and writes only to the temporary directory
    @Test
    void generatedMainMetadata(@TempDir Path out) throws Exception {
        MavenProject project = new MavenProject();
        project.setFile(Path.of("../../../core/camel-main/pom.xml").toAbsolutePath().normalize().toFile());
        project.getBuild().setOutputDirectory(out.resolve("classes").toString());
        PrepareCamelMainMojo mojo = new PrepareCamelMainMojo(null, null);
        mojo.project = project;
        mojo.outFolder = out.resolve("generated").toFile();
        // these write Javadoc into the sources of camel-main
        mojo.optionDocsStrict = false;
        mojo.optionDocsJavadoc = false;
        mojo.execute();

        MainModel model = JsonMapper.generateMainModel(
                Files.readString(out.resolve("generated/META-INF/camel-main-configuration-metadata.json")));
        // an option without a group is in no table of main.adoc
        assertEquals(List.of(), model.getOptions().stream().map(MainModel.MainOptionModel::getName)
                .filter(name -> model.findGroup(name) == null).toList());
        assertEquals("camel.vault.springConfig", model.findGroup("camel.vault.springConfig.label").getName());
        // the generator has its own list, as the plugin is built before camel-api
        assertEquals(enumConstants("../../../core/camel-api/src/main/java/org/apache/camel/spi/RestConfiguration.java",
                "RestHostNameResolver"),
                option(model.getOptions(), "camel.rest.hostNameResolver").getEnums());
        assertEquals(enumConstants(
                "../../../core/camel-util/src/main/java/org/apache/camel/util/concurrent/ThreadPoolRejectedPolicy.java",
                "ThreadPoolRejectedPolicy"),
                option(model.getOptions(), "camel.threadpool.rejectedPolicy").getEnums());
        assertEquals(true, option(model.getOptions(), "camel.threadpool.allowCoreThreadTimeOut").getDefaultValue());
        assertEquals(List.of("xml", "yaml", "java", "json", "png"),
                option(model.getOptions(), "camel.main.dumpRoutes").getEnums());
    }
}
