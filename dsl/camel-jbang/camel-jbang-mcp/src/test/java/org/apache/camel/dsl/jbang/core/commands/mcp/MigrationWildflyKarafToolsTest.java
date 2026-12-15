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
package org.apache.camel.dsl.jbang.core.commands.mcp;

import io.quarkiverse.mcp.server.ToolCallException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrationWildflyKarafToolsTest {

    private final MigrationWildflyKarafTools tools;

    MigrationWildflyKarafToolsTest() {
        tools = new MigrationWildflyKarafTools();
        tools.migrationData = new MigrationData();
    }

    @Test
    void theSourceRuntimeDrivesTheStepsAndWarnings() {
        MigrationWildflyKarafTools.WildflyKarafMigrationResult karaf
                = tools.camel_migration_wildfly_karaf("Karaf", null, "4.18.0");

        assertThat(karaf.sourceRuntime()).isEqualTo("karaf");
        assertThat(karaf.targetRuntime()).isEqualTo("quarkus");
        assertThat(karaf.warnings()).anyMatch(w -> w.contains("Blueprint"));
        assertThat(karaf.migrationSteps()).anyMatch(step -> step.contains("Blueprint"));

        MigrationWildflyKarafTools.WildflyKarafMigrationResult wildfly
                = tools.camel_migration_wildfly_karaf("wildfly", "spring-boot", "4.18.0");

        assertThat(wildfly.warnings()).anyMatch(w -> w.contains("WildFly Camel subsystem"));
        assertThat(wildfly.archetypeCommand()).contains("camel-archetype-spring-boot");
    }

    @Test
    void anotherSourceRuntimeIsRejected() {
        assertThatThrownBy(() -> tools.camel_migration_wildfly_karaf("spring-boot", null, "4.18.0"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("wildfly or karaf");
        assertThatThrownBy(() -> tools.camel_migration_wildfly_karaf(null, null, "4.18.0"))
                .isInstanceOf(ToolCallException.class)
                .hasMessageContaining("sourceRuntime");
    }
}
