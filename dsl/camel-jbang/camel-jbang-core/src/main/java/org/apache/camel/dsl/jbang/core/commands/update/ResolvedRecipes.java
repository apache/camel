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

import java.nio.file.Path;
import java.util.List;

/**
 * The Camel upgrade recipes that update a Camel Main or Spring Boot project, resolved by {@link CamelUpdate#resolve()}
 * before the Maven command is built. The command runs the rewrite-maven-plugin of {@link #rewriteMavenPluginVersion()}
 * with {@link #recipeArtifactCoordinates()} and {@link #activeRecipes()}; the extra recipes and their artifacts of the
 * command line are not part of it.
 *
 * @param version                   the version the project is updated to, as requested on the command line
 * @param recipeArtifactCoordinates the coordinates of the recipes ({@code groupId:artifactId:version}), as passed to
 *                                  {@code -Drewrite.recipeArtifactCoordinates}
 * @param recipeJar                 the downloaded jar of these recipes
 * @param activeRecipes             the names of the recipes to run, as passed to {@code -Drewrite.activeRecipes}
 * @param rewriteMavenPluginVersion the version of {@code org.openrewrite.maven:rewrite-maven-plugin} that runs them
 */
public record ResolvedRecipes(
        String version,
        String recipeArtifactCoordinates,
        Path recipeJar,
        List<String> activeRecipes,
        String rewriteMavenPluginVersion) {

    public ResolvedRecipes {
        activeRecipes = List.copyOf(activeRecipes);
    }
}
