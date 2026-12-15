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

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Camel version of a project, which camel update run does not downgrade.
 */
class ProjectCamelVersionTest {

    @TempDir
    Path project;

    @Test
    void theCamelBomWithAProperty() throws Exception {
        Path pom = pom(project, """
                <properties><camel.version>4.18.0</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.18.0");
            assertThat(f.where()).isIn("property camel.version in pom.xml", "org.apache.camel:camel-bom in pom.xml");
        });
    }

    @Test
    void theCamelSpringBootBom() throws Exception {
        Path pom = pom(project, """
                <parent><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-parent</artifactId>
                  <version>3.5.16</version><relativePath/></parent>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel.springboot</groupId><artifactId>camel-spring-boot-bom</artifactId>
                  <version>4.22.0</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.0");
            assertThat(f.where()).isEqualTo("org.apache.camel.springboot:camel-spring-boot-bom in pom.xml");
        });
    }

    @Test
    void theNewestOfTheDependenciesPluginsAndParent() throws Exception {
        Path pom = pom(project,
                """
                        <parent><groupId>org.apache.camel.springboot</groupId><artifactId>spring-boot</artifactId>
                          <version>4.18.0</version><relativePath/></parent>
                        <dependencies>
                          <dependency><groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>4.18.2</version></dependency>
                          <dependency><groupId>org.apache.camel.kamelets</groupId><artifactId>camel-kamelets</artifactId><version>9.0.0</version></dependency>
                        </dependencies>
                        <build><plugins><plugin>
                          <groupId>org.apache.camel</groupId><artifactId>camel-maven-plugin</artifactId><version>4.18.3</version>
                        </plugin></plugins></build>
                        """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.18.3");
            assertThat(f.where()).isEqualTo("org.apache.camel:camel-maven-plugin in pom.xml");
        });
    }

    @Test
    void theBomOfAVendor() throws Exception {
        Path pom = pom(project, """
                <dependencyManagement><dependencies><dependency>
                  <groupId>com.example.camel.springboot.platform</groupId><artifactId>camel-spring-boot-bom</artifactId>
                  <version>4.18.0.example-00001</version><type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version())
                .isEqualTo("4.18.0.example-00001"));
    }

    @Test
    void aModuleOnANewerVersionWithThePropertyOfItsParent() throws Exception {
        Path pom = pom(project, """
                <packaging>pom</packaging>
                <properties><camel.version>4.18.0</camel.version><camel.next>4.22.0</camel.next></properties>
                <modules><module>app</module></modules>
                """);
        Files.createDirectories(project.resolve("app"));
        Files.writeString(project.resolve("app/pom.xml"), """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <parent><groupId>com.example</groupId><artifactId>app</artifactId><version>1.0.0</version></parent>
                  <artifactId>app-module</artifactId>
                  <dependencies><dependency>
                    <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>${camel.next}</version>
                  </dependency></dependencies>
                </project>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.0");
            assertThat(f.where()).isEqualTo("org.apache.camel:camel-main in " + Path.of("app", "pom.xml"));
        });
    }

    @Test
    void theVersionOfTheProject() throws Exception {
        Path pom = write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>app</artifactId><version>4.22.3</version>
                <packaging>pom</packaging>
                <properties><camel.version>${project.version}</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                <modules><module>app</module></modules>
                """);
        // a module inherits the version of the project
        write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>app</artifactId><version>4.22.3</version></parent>
                <artifactId>app-module</artifactId>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>${project.version}</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
        assertThat(ProjectCamelVersion.detect(project.resolve("app/pom.xml")))
                .hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void theProfilesThatAreActiveByDefault() throws Exception {
        Path pom = pom(project, """
                <properties><camel.version>${platform.camel}</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                <profiles>
                  <profile><id>platform</id><activation><activeByDefault>true</activeByDefault></activation>
                    <properties><platform.camel>4.22.3</platform.camel></properties>
                  </profile>
                  <profile><id>next</id><activation><property><name>next</name></property></activation>
                    <dependencies><dependency>
                      <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>4.25.0</version>
                    </dependency></dependencies>
                  </profile>
                </profiles>
                """);

        // not the profile that is not active by default
        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.3");
            assertThat(f.where()).isIn("property camel.version in pom.xml", "org.apache.camel:camel-bom in pom.xml");
        });
    }

    @Test
    void theDeclarationsOfTheParentInTheProject() throws Exception {
        pom(project, """
                <packaging>pom</packaging>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>4.22.3</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                <modules><module>app</module></modules>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>app</artifactId><version>1.0.0</version></parent>
                <artifactId>app-module</artifactId>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId>
                </dependency></dependencies>
                """);

        // from the directory of the module
        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.3");
            assertThat(f.where()).isEqualTo("org.apache.camel:camel-bom in " + Path.of("..", "pom.xml"));
        });
    }

    @Test
    void theDeclarationsOfTheParentWithThePropertiesOfTheModule() throws Exception {
        pom(project, """
                <packaging>pom</packaging>
                <properties><camel.version>4.22.3</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>app</artifactId><version>1.0.0</version></parent>
                <artifactId>app-module</artifactId>
                <properties><camel.version>4.18.0</camel.version></properties>
                """);

        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.18.0");
            assertThat(f.where()).isIn("property camel.version in pom.xml",
                    "org.apache.camel:camel-bom in " + Path.of("..", "pom.xml"));
        });
    }

    @Test
    void aPomAtTheRelativePathThatIsNotTheParent() throws Exception {
        // another version of the parent: Maven takes the parent from a Maven repository
        write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>4.22.3</version>
                <packaging>pom</packaging>
                <properties><camel.version>4.22.3</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version></parent>
                <artifactId>app</artifactId>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>4.18.0</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.18.0"));
    }

    @Test
    void aVersionThatIsNotInTheProject() throws Exception {
        // the property is in a parent from a Maven repository
        Path pom = pom(project, """
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).isEmpty();
    }

    @Test
    void aProjectWithoutCamel() throws Exception {
        assertThat(ProjectCamelVersion.detect(pom(project, ""))).isEmpty();
    }

    @Test
    void aPomThatCannotBeRead() throws Exception {
        Path pom = project.resolve("pom.xml");
        Files.writeString(pom, "<project");

        assertThat(ProjectCamelVersion.detect(pom)).isEmpty();
    }

    // a pom.xml with the content in the project element
    @Test
    void aProfileActiveByDefaultThatAnotherActiveProfileDeactivates() throws Exception {
        // Maven does not use the profile that is active by default when the other profile is active (on JDK 17+)
        Path pom = pom(project, """
                <properties><camel.version>4.22.3</camel.version></properties>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${camel.version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                <profiles>
                  <profile><id>old</id><activation><activeByDefault>true</activeByDefault></activation>
                    <properties><camel.version>4.18.0</camel.version></properties>
                  </profile>
                  <profile><id>jdk</id><activation><jdk>[17,)</jdk></activation></profile>
                </profiles>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void theVersionAliasOfTheProjectVersion() throws Exception {
        Path pom = write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>app</artifactId><version>4.22.3</version>
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>${version}</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void anExactVersion() throws Exception {
        Path pom = pom(project, """
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>[4.22.3]</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.3");
            assertThat(f.range()).isNull();
            assertThat(f.where()).isEqualTo("org.apache.camel:camel-main in pom.xml");
        });
    }

    @Test
    void aPomInAnotherEncoding() throws Exception {
        Path pom = project.resolve("pom.xml");
        Files.write(pom, """
                <?xml version="1.0" encoding="ISO-8859-1"?>
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId><artifactId>app</artifactId><version>1.0.0</version>
                  <description>Caf\u00e9</description>
                  <properties><camel.version>4.22.3</camel.version></properties>
                </project>
                """.getBytes(StandardCharsets.ISO_8859_1));

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void theParentWithAVersionFromItsProperties() throws Exception {
        write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>${revision}</version>
                <packaging>pom</packaging>
                <properties><revision>1.0.0</revision><camel.version>4.22.3</camel.version></properties>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version></parent>
                <artifactId>app</artifactId>
                """);

        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void aPomAtTheRelativePathWithAnotherVersionFromItsProperties() throws Exception {
        write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>${revision}</version>
                <packaging>pom</packaging>
                <properties><revision>2.0.0</revision><camel.version>4.22.3</camel.version></properties>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version></parent>
                <artifactId>app</artifactId>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>4.18.0</version>
                </dependency></dependencies>
                """);

        // not the parent, which Maven takes from a Maven repository
        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.18.0"));
    }

    @Test
    void aModuleWithAProperty() throws Exception {
        Path pom = write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version>
                <packaging>pom</packaging>
                <properties><app.dir>app</app.dir></properties>
                <modules><module>${app.dir}</module></modules>
                """);
        write(project.resolve("app/pom.xml"), """
                <groupId>com.example</groupId><artifactId>app</artifactId><version>1.0.0</version>
                <properties><camel.version>4.22.3</camel.version></properties>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.3");
            assertThat(f.where()).isEqualTo("property camel.version in " + Path.of("app", "pom.xml"));
        });
    }

    @Test
    void theProfilesActiveByDefaultOfTheParentAndOfTheModuleOnTheirOwn() throws Exception {
        // Maven uses the profile of the parent, but not the one of the module, which the JDK profile deactivates
        write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version>
                <packaging>pom</packaging>
                <properties><platform.camel>4.18.0</platform.camel></properties>
                <profiles>
                  <profile><id>platform</id><activation><activeByDefault>true</activeByDefault></activation>
                    <properties><platform.camel>4.22.3</platform.camel></properties>
                  </profile>
                </profiles>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version></parent>
                <artifactId>app</artifactId>
                <properties><camel.version>${platform.camel}</camel.version></properties>
                <profiles>
                  <profile><id>old</id><activation><activeByDefault>true</activeByDefault></activation>
                    <properties><platform.camel>4.18.0</platform.camel></properties>
                  </profile>
                  <profile><id>jdk</id><activation><jdk>[17,)</jdk></activation></profile>
                </profiles>
                """);

        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void theVersionOfTheParent() throws Exception {
        // a parent that is not a Camel one, and not in the project
        Path pom = write(project.resolve("pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>platform</artifactId><version>4.22.3</version></parent>
                <artifactId>app</artifactId>
                <properties><camel.version>${pom.parent.version}</camel.version></properties>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void aRangeIsTheNewestVersionItAllows() throws Exception {
        // Maven takes the newest release of the range
        Path pom = pom(project, """
                <properties><camel.version>[4.18.0,4.22.2]</camel.version></properties>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>${camel.version}</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.2");
            assertThat(f.describe()).isEqualTo("[4.18.0,4.22.2]");
            assertThat(f.isNewerThan("4.18.5")).isTrue();
            assertThat(f.isNewerThan("4.22.2")).isFalse();
        });
    }

    @Test
    void theModulesOfEachCombinationOfTheProfiles() throws Exception {
        // Maven builds the module of the property of the pom, as the JDK profile deactivates the default profile
        Path pom = write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version>
                <packaging>pom</packaging>
                <properties><app.dir>new</app.dir></properties>
                <modules><module>${app.dir}</module></modules>
                <profiles>
                  <profile><id>old</id><activation><activeByDefault>true</activeByDefault></activation>
                    <properties><app.dir>old</app.dir></properties>
                  </profile>
                  <profile><id>jdk</id><activation><jdk>[17,)</jdk></activation></profile>
                </profiles>
                """);
        write(project.resolve("new/pom.xml"), """
                <groupId>com.example</groupId><artifactId>new</artifactId><version>1.0.0</version>
                <properties><camel.version>4.22.3</camel.version></properties>
                """);
        write(project.resolve("old/pom.xml"), """
                <groupId>com.example</groupId><artifactId>old</artifactId><version>1.0.0</version>
                <properties><camel.version>4.18.0</camel.version></properties>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void aRangeWithAnExclusiveUpperBound() throws Exception {
        Path pom = pom(project, """
                <properties><camel.version>(4.18.5,4.19.0)</camel.version></properties>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>${camel.version}</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.19.0");
            assertThat(f.isNewerThan("4.18.6")).isTrue();
            assertThat(f.isNewerThan("4.19.0")).isFalse();
        });
    }

    @Test
    void theParentInAVersionRange() throws Exception {
        write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>1.0</version>
                <packaging>pom</packaging>
                <properties><platform.camel>4.22.3</platform.camel></properties>
                """);
        Path module = write(project.resolve("app/pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>example</artifactId><version>[1.0,2.0)</version></parent>
                <artifactId>app</artifactId>
                <properties><camel.version>${platform.camel}</camel.version></properties>
                """);

        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void theModulesAndTheParentsWithBackslashes() throws Exception {
        // Maven reads \ as / in the paths of the modules and of the parents, also on Linux and macOS
        Path pom = write(project.resolve("pom.xml"), """
                <groupId>com.example</groupId><artifactId>example</artifactId><version>1.0.0</version>
                <packaging>pom</packaging>
                <modules><module>apps\\service</module></modules>
                """);
        write(project.resolve("base/pom.xml"), """
                <groupId>com.example</groupId><artifactId>base</artifactId><version>1.0.0</version>
                <packaging>pom</packaging>
                <properties><camel.version>4.22.3</camel.version></properties>
                """);
        write(project.resolve("apps/service/pom.xml"), """
                <parent>
                  <groupId>com.example</groupId><artifactId>base</artifactId><version>1.0.0</version>
                  <relativePath>..\\..\\base\\pom.xml</relativePath>
                </parent>
                <artifactId>service</artifactId>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.22.3");
            assertThat(f.where()).isEqualTo("property camel.version in " + Path.of("base", "pom.xml"));
        });
    }

    @Test
    void aRangeOfSeveralRestrictionsIsTheUpperBoundOfTheLastOne() throws Exception {
        Path pom = pom(project, """
                <properties><camel.version>(4.22.0,4.22.1],[4.22.3,4.23.0)</camel.version></properties>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>${camel.version}</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.23.0");
            assertThat(f.isNewerThan("4.18.6")).isTrue();
            assertThat(f.isNewerThan("4.23.0")).isFalse();
        });
    }

    @Test
    void aRangeWithoutALowerBound() throws Exception {
        Path pom = pom(project, """
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>(,4.24.0]</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.version()).isEqualTo("4.24.0");
            assertThat(f.isNewerThan("4.22.3")).isTrue();
        });
    }

    @Test
    void aRangeWithoutAnUpperBoundIsNewerThanAnyVersion() throws Exception {
        // Maven takes the newest release
        Path pom = pom(project, """
                <dependencyManagement><dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-bom</artifactId><version>4.22.3</version>
                  <type>pom</type><scope>import</scope>
                </dependency></dependencies></dependencyManagement>
                <dependencies><dependency>
                  <groupId>org.apache.camel</groupId><artifactId>camel-main</artifactId><version>[4.18.0,)</version>
                </dependency></dependencies>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> {
            assertThat(f.unbounded()).isTrue();
            assertThat(f.describe()).isEqualTo("[4.18.0,)");
            assertThat(f.isNewerThan("4.99.0")).isTrue();
        });
    }

    @Test
    void aPropertyNamedLikeTheVersionOfTheParent() throws Exception {
        // a property of the pom over the deprecated ${parent.version}, as Maven interpolates them
        Path pom = write(project.resolve("pom.xml"), """
                <parent><groupId>com.example</groupId><artifactId>platform</artifactId><version>1.0</version></parent>
                <artifactId>app</artifactId>
                <properties>
                  <parent.version>4.22.3</parent.version>
                  <camel.version>${parent.version}</camel.version>
                </properties>
                """);

        assertThat(ProjectCamelVersion.detect(pom)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    @Test
    void theProfilesActiveByDefaultOfManyParents() throws Exception {
        // the profiles of the poms past the ones looked at with and without them are active, as by default: p0 in
        // m3/m2/m1/m0 is the module, and p4 in the project directory its farthest parent
        Path dir = project.resolve("m3/m2/m1/m0");
        Path module = dir.resolve("pom.xml");
        for (int i = 0; i < 5; i++) {
            String parent = i == 4 ? "" : """
                    <parent><groupId>com.example</groupId><artifactId>p%d</artifactId><version>1.0.0</version></parent>
                    """.formatted(i + 1);
            String camel = i == 4 ? "<camel.version>4.22.3</camel.version>" : "<p%d>x</p%d>".formatted(i, i);
            write(dir.resolve("pom.xml"), """
                    %s
                    <groupId>com.example</groupId><artifactId>p%d</artifactId><version>1.0.0</version>
                    <packaging>pom</packaging>
                    <profiles>
                      <profile><id>default</id><activation><activeByDefault>true</activeByDefault></activation>
                        <properties>%s</properties>
                      </profile>
                    </profiles>
                    """.formatted(parent, i, camel));
            dir = dir.getParent();
        }

        assertThat(ProjectCamelVersion.detect(module)).hasValueSatisfying(f -> assertThat(f.version()).isEqualTo("4.22.3"));
    }

    private static Path write(Path pom, String content) throws Exception {
        Files.createDirectories(pom.getParent());
        return Files.writeString(pom, """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                %s
                </project>
                """.formatted(content));
    }

    private static Path pom(Path dir, String content) throws Exception {
        Path pom = dir.resolve("pom.xml");
        Files.writeString(pom, """
                <project>
                  <modelVersion>4.0.0</modelVersion>
                  <groupId>com.example</groupId><artifactId>app</artifactId><version>1.0.0</version>
                %s
                </project>
                """.formatted(content));
        return pom;
    }
}
