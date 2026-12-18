<#--

    Licensed to the Apache Software Foundation (ASF) under one or more
    contributor license agreements.  See the NOTICE file distributed with
    this work for additional information regarding copyright ownership.
    The ASF licenses this file to You under the Apache License, Version 2.0
    (the "License"); you may not use this file except in compliance with
    the License.  You may obtain a copy of the License at

         http://www.apache.org/licenses/LICENSE-2.0

    Unless required by applicable law or agreed to in writing, software
    distributed under the License is distributed on an "AS IS" BASIS,
    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
    See the License for the specific language governing permissions and
    limitations under the License.

-->
<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
    xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>

[#if ParentGroupId??]
    <parent>
        <groupId>[=ParentGroupId]</groupId>
        <artifactId>[=ParentArtifactId]</artifactId>
        <version>[=ParentVersion]</version>
        <relativePath/>
    </parent>

[/#if]
    <groupId>[=GroupId]</groupId>
    <artifactId>[=ArtifactId]</artifactId>
    <version>[=Version]</version>

    <properties>
        <project.build.outputTimestamp>[=ProjectBuildOutputTimestamp]</project.build.outputTimestamp>
        <compiler-plugin.version>3.15.0</compiler-plugin.version>
        <failsafe.useModulePath>false</failsafe.useModulePath>
        <maven.compiler.release>[=JavaVersion]</maven.compiler.release>
        <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
        <project.reporting.outputEncoding>UTF-8</project.reporting.outputEncoding>
        <quarkus.platform.group-id>[=QuarkusGroupId]</quarkus.platform.group-id>
        <quarkus.platform.version>[=QuarkusVersion]</quarkus.platform.version>
[#if BuildProperties?has_content]
[=BuildProperties]
[/#if]
        <quarkus.package.jar.type>[=QuarkusPackageType]</quarkus.package.jar.type>
        <resources-plugin.version>3.5.0</resources-plugin.version>
        <skipITs>true</skipITs>
        <surefire-plugin.version>3.5.5</surefire-plugin.version>
    </properties>

    <dependencyManagement>
        <dependencies>
            <dependency>
                <groupId>${quarkus.platform.group-id}</groupId>
                <artifactId>quarkus-bom</artifactId>
                <version>${quarkus.platform.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
            <dependency>
                <groupId>${quarkus.platform.group-id}</groupId>
                <artifactId>quarkus-camel-bom</artifactId>
                <version>${quarkus.platform.version}</version>
                <type>pom</type>
                <scope>import</scope>
            </dependency>
        </dependencies>
    </dependencyManagement>

[#if Repositories?has_content]
    <repositories>
[#list Repositories as repo]
        <repository>
            <id>[=repo.id]</id>
            <url>[=repo.url]</url>
[#if repo.isSnapshot]
            <releases>
                <enabled>false</enabled>
            </releases>
            <snapshots>
                <enabled>true</enabled>
            </snapshots>
[/#if]
        </repository>
[/#list]
    </repositories>
    <pluginRepositories>
[#list Repositories as repo]
        <pluginRepository>
            <id>plugin-[=repo.id]</id>
            <url>[=repo.url]</url>
[#if repo.isSnapshot]
            <releases>
                <enabled>false</enabled>
            </releases>
            <snapshots>
                <enabled>true</enabled>
            </snapshots>
[/#if]
        </pluginRepository>
[/#list]
    </pluginRepositories>
[/#if]

    <dependencies>
        <dependency>
            <groupId>org.apache.camel.quarkus</groupId>
            <artifactId>camel-quarkus-core</artifactId>
        </dependency>
[#list Dependencies as dep]
        <dependency>
            <groupId>[=dep.groupId]</groupId>
            <artifactId>[=dep.artifactId]</artifactId>
[#if dep.version??]
            <version>[=dep.version]</version>
[/#if]
[#if dep.isLib]
            <scope>system</scope>
            <systemPath>${project.basedir}/lib/[=dep.artifactId]-[=dep.version].jar</systemPath>
[#elseif dep.scope??]
            <scope>[=dep.scope]</scope>
[/#if]
[#if dep.isKameletsUtils]
            <exclusions>
                <exclusion>
                    <groupId>org.apache.camel</groupId>
                    <artifactId>*</artifactId>
                </exclusion>
            </exclusions>
[/#if]
        </dependency>
[/#list]

        <dependency>
            <groupId>io.quarkus</groupId>
[#if UseQuarkusJunit]
            <artifactId>quarkus-junit</artifactId>
[#else]
            <artifactId>quarkus-junit5</artifactId>
[/#if]
            <scope>test</scope>
        </dependency>
    </dependencies>

    <build>
        <plugins>
            <plugin>
                <groupId>${quarkus.platform.group-id}</groupId>
                <artifactId>quarkus-maven-plugin</artifactId>
                <version>${quarkus.platform.version}</version>
                <extensions>true</extensions>
                <executions>
                    <execution>
                        <goals>
                            <goal>build</goal>
                            <goal>generate-code</goal>
                            <goal>generate-code-tests</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <artifactId>maven-compiler-plugin</artifactId>
                <version>${compiler-plugin.version}</version>
                <configuration>
                    <compilerArgs>
                        <arg>-parameters</arg>
                    </compilerArgs>
                </configuration>
            </plugin>
            <plugin>
                <artifactId>maven-resources-plugin</artifactId>
                <version>${resources-plugin.version}</version>
            </plugin>
            <plugin>
                <artifactId>maven-surefire-plugin</artifactId>
                <version>${surefire-plugin.version}</version>
                <configuration>
                    <systemPropertyVariables>
                        <java.util.logging.manager>org.jboss.logmanager.LogManager</java.util.logging.manager>
                        <maven.home>${maven.home}</maven.home>
                    </systemPropertyVariables>
                </configuration>
            </plugin>
            <plugin>
                <artifactId>maven-failsafe-plugin</artifactId>
                <version>${surefire-plugin.version}</version>
                <executions>
                    <execution>
                        <goals>
                            <goal>integration-test</goal>
                            <goal>verify</goal>
                        </goals>
                        <configuration>
                            <systemPropertyVariables>
                                <native.image.path>${project.build.directory}/${project.build.finalName}-runner</native.image.path>
                                <java.util.logging.manager>org.jboss.logmanager.LogManager</java.util.logging.manager>
                                <maven.home>${maven.home}</maven.home>
                            </systemPropertyVariables>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>

    <profiles>
        <profile>
            <id>native</id>
            <activation>
                <property>
                    <name>native</name>
                </property>
            </activation>
            <properties>
                <skipITs>false</skipITs>
                <quarkus.package.type>native</quarkus.package.type>
            </properties>

            <!-- NOTE: the Jib specific for native profile is meant to work with a native (quarkus.package.jar.type property = native) -->
            <build>
                <plugins>
                    <plugin>
                        <groupId>com.google.cloud.tools</groupId>
                        <artifactId>jib-maven-plugin</artifactId>
                        <version>[=JibMavenPluginVersion]</version>
                        <configuration>
                            <allowInsecureRegistries>true</allowInsecureRegistries>
                            <extraDirectories>
                                <paths>
                                    <path>
                                        <from>${project.build.directory}</from>
                                        <into>/deployments</into>
                                        <includes>
                                            <include>${project.build.finalName}-runner</include>
                                        </includes>
                                    </path>
                                </paths>
                                <permissions>
                                    <permission>
                                        <file>/deployments/${project.build.finalName}-runner</file>
                                        <mode>755</mode>
                                    </permission>
                                </permissions>
                            </extraDirectories>
                            <container>
                               <entrypoint>
                                    <arg>/deployments/${project.build.finalName}-runner</arg>
                                </entrypoint>
                            </container>
                        </configuration>
                    </plugin>
                </plugins>
            </build>

        </profile>
        <profile>
            <id>camel.debug</id>
            <activation>
                <property>
                    <name>camel.debug</name>
                    <value>true</value>
                </property>
            </activation>
            <dependencies>
                <dependency>
                    <groupId>org.apache.camel.quarkus</groupId>
                    <artifactId>camel-quarkus-debug</artifactId>
                </dependency>
            </dependencies>
            <build>
                <plugins>
                    <plugin>
                        <groupId>org.apache.maven.plugins</groupId>
                        <artifactId>maven-dependency-plugin</artifactId>
                        <version>3.10.0</version>
                        <executions>
                            <execution>
                                <id>copy</id>
                                <phase>generate-sources</phase>
                                <goals>
                                    <goal>copy</goal>
                                </goals>
                                <configuration>
                                    <artifactItems>
                                      <artifactItem>
                                        <groupId>org.jolokia</groupId>
                                        <artifactId>jolokia-agent-jvm</artifactId>
                                        <version>2.5.1</version>
                                        <type>jar</type>
                                        <classifier>javaagent</classifier>
                                      </artifactItem>
                                    </artifactItems>
                                    <stripVersion>true</stripVersion>
                                </configuration>
                            </execution>
                        </executions>
                    </plugin>
                    <plugin>
                        <groupId>${quarkus.platform.group-id}</groupId>
                        <artifactId>quarkus-maven-plugin</artifactId>
                        <version>${quarkus.platform.version}</version>
                        <configuration>
                            <jvmArgs>-Dcamel.main.shutdownTimeout=30 -Dquarkus.camel.source-location-enabled=true -javaagent:target/dependency/jolokia-agent-jvm-javaagent.jar=port=7878,host=localhost</jvmArgs>
                        </configuration>
                    </plugin>
                </plugins>
            </build>
        </profile>

        <profile>
            <!-- NOTE: the Jib is meant to work with a fat-jar (quarkus.package.jar.type property = uber-jar) -->
            <id>jib</id>
            <activation>
                <activeByDefault>false</activeByDefault>
            </activation>
            <properties>
                <quarkus.package.jar.type>uber-jar</quarkus.package.jar.type>
            </properties>
            <build>
                <plugins>
                    <plugin>
                        <groupId>com.google.cloud.tools</groupId>
                        <artifactId>jib-maven-plugin</artifactId>
                        <version>[=JibMavenPluginVersion]</version>
                        <configuration>
                            <allowInsecureRegistries>true</allowInsecureRegistries>
                            <extraDirectories>
                                <paths>
                                    <path>
                                        <from>${project.build.directory}</from>
                                        <into>/deployments</into>
                                        <includes>
                                            <include>${project.build.finalName}-runner.jar</include>
                                        </includes>
                                    </path>
                                </paths>
                                <permissions>
                                    <permission>
                                        <file>/deployments/${project.build.finalName}-runner.jar</file>
                                        <mode>644</mode>
                                    </permission>
                                </permissions>
                            </extraDirectories>
                            <container>
                               <entrypoint>
                                    <arg>java</arg>
                                    <arg>-jar</arg>
                                    <arg>/deployments/${project.build.finalName}-runner.jar</arg>
                                </entrypoint>
                            </container>
                        </configuration>
                    </plugin>
                </plugins>
            </build>
        </profile>
    </profiles>

</project>
