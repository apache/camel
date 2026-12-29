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
import java.util.List;

import org.apache.camel.tooling.model.JsonMapper;
import org.apache.camel.tooling.model.MainModel;
import org.junit.jupiter.api.Test;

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

    private static Class<?> loadClass(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void generatedMainMetadata() throws Exception {
        Path metadata
                = Path.of("../../../core/camel-main/src/generated/resources/META-INF/camel-main-configuration-metadata.json");
        MainModel model = JsonMapper.generateMainModel(Files.readString(metadata));
        String prefix = "camel.vault.springConfig.";
        var spring = model.findGroup(prefix + "label");
        assertNotNull(spring);
        assertEquals("camel.vault.springConfig", spring.getName());
        assertEquals(List.of("label", "password", "profile", "refreshEnabled", "refreshPeriod", "token", "uris", "username"),
                model.getGroupOptions(spring).stream().map(o -> o.getName().substring(prefix.length())).sorted().toList());
        var kubernetes = model.findGroup("camel.vault.kubernetes.secrets");
        assertEquals(List.of("camel.vault.kubernetes.refreshEnabled", "camel.vault.kubernetes.secrets"),
                model.getGroupOptions(kubernetes).stream().map(MainModel.MainOptionModel::getName).sorted().toList());
        assertEquals("camel.vault.kubernetescm", model.findGroup("camel.vault.kubernetescm.configmaps").getName());
        assertEquals(List.of("allLocalIp", "localIp", "localHostName", "none"),
                model.getOptions().stream().filter(o -> "camel.rest.hostNameResolver".equals(o.getName()))
                        .findFirst().orElseThrow().getEnums());
    }
}
