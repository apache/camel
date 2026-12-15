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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Mixin;
import org.apache.camel.dsl.jbang.core.commands.CamelCommand;
import org.apache.camel.dsl.jbang.core.common.CliException;
import org.apache.camel.dsl.jbang.core.common.CliExitCode;
import org.apache.camel.dsl.jbang.run.common.RuntimeType;
import org.apache.camel.dsl.jbang.run.common.VersionHelper;
import org.apache.camel.main.download.DownloadException;
import org.apache.camel.main.download.MavenDependencyDownloader;

/**
 * Command to update a Camel project to a version, by default the Camel version of the Camel CLI. This command supports
 * updating projects for different runtimes such as Camel Main, Spring Boot, and Quarkus. It uses Maven and OpenRewrite
 * to apply the necessary updates: the recipes of a release of the Camel upgrade recipes, or the LTS recipe of a later
 * release for a patch release of an LTS line. A project is not downgraded.
 */
@CommandDefinition(name = "run", description = "Update Camel project", generateHelp = true, sortOptions = true,
                   footer = {
                           "Examples:",
                           "  camel update run",
                           "  camel update run 4.18.6 --runtime=spring-boot --dry-run" })
public class UpdateRun extends CamelCommand {

    @Mixin
    CamelUpdateMixin updateMixin;

    // the directory of the Maven project to update
    Path projectDir = Path.of(".");

    /**
     * Executes the update command for a Camel project. This method determines the appropriate Maven command based on
     * the runtime type (Camel Main, Spring Boot, or Quarkus) and executes it to update the project to the specified
     * version, or to the Camel version of the Camel CLI (Camel Main and Spring Boot). The update fails when the project
     * uses a newer Camel version.
     *
     * @return           the exit code of the update process (0 for success, -1 for failure)
     * @throws Exception if an error occurs during the update process
     */
    @Override
    public Integer doCall() throws Exception {
        boolean defaultVersion = updateMixin.version == null || updateMixin.version.isBlank();
        if (defaultVersion) {
            updateMixin.version = defaultVersion();
        }

        Path pom = projectDir.resolve("pom.xml");
        if (!Files.isRegularFile(pom)) {
            printer().printErr("No Maven project found in the current directory: run camel update run in the directory "
                               + "with the pom.xml of the project to update");
            return CliExitCode.FILE_NOT_FOUND;
        }

        // the recipes set the Camel version, also to an older one; LATEST and RELEASE are checked once resolved
        boolean selector = CamelUpdate.isVersionSelector(updateMixin.version);
        if (updateMixin.runtime != RuntimeType.quarkus && !selector
                && downgrades(pom, updateMixin.version, defaultVersion ? ", the version of this Camel CLI" : "")) {
            return CliExitCode.FAILURE;
        }
        if (defaultVersion) {
            printer().println("Updating to Camel " + updateMixin.version + ", the version of this Camel CLI");
        }

        List<String> command = new ArrayList<>();
        try (MavenDependencyDownloader downloader = createDownloader()) {
            downloader.setRepositories(updateMixin.mavenResolver.repos());
            if (updateMixin.runtime != RuntimeType.quarkus) {
                // --download and --fresh are for the update of Camel Main and Spring Boot: the Quarkus update looks up
                // the Camel Quarkus versions as before
                downloader.setDownload(updateMixin.mavenResolver.download());
                downloader.setFresh(updateMixin.mavenResolver.fresh());
            }
            downloader.start();

            Update update = null;
            try {
                if (updateMixin.runtime == RuntimeType.quarkus) {
                    update = new CamelQuarkusUpdate(updateMixin, downloader);

                    command = update.command();
                } else {
                    CamelUpdate camelUpdate = new CamelUpdate(updateMixin, downloader);
                    update = camelUpdate;

                    ResolvedRecipes resolved = camelUpdate.resolve();
                    if (selector) {
                        // the version of the recipes that LATEST or RELEASE resolved to
                        String coordinates = resolved.recipeArtifactCoordinates();
                        String recipesVersion = coordinates.substring(coordinates.lastIndexOf(':') + 1);
                        if (downgrades(pom, recipesVersion, " (" + updateMixin.version + ")")) {
                            return CliExitCode.FAILURE;
                        }
                    }
                    command = camelUpdate.command(resolved);
                }
            } catch (CamelUpdateException ex) {
                printer().printErr(ex.getMessage());

                return CliExitCode.FAILURE;
            } catch (DownloadException e) {
                // not the message of the exception, which lists the repository URLs: they can have credentials
                List<String> unreachable = RecipesReleases.unreachableRepositories(e);
                printer().printErr("Cannot download what the update to Camel " + updateMixin.version + " needs"
                                   + (unreachable.isEmpty()
                                           ? ""
                                           : " (these Maven repositories cannot be reached: "
                                             + String.join(", ", unreachable) + ")"));

                return CliExitCode.FAILURE;
            }
        }

        return executeCommand(command);
    }

    /**
     * The version to update to when none is given: the Camel version of the Camel CLI, which must be a release.
     */
    private String defaultVersion() {
        if (updateMixin.runtime == RuntimeType.quarkus) {
            throw CliException.usage("The version to update to is required with --runtime=quarkus, such as camel update"
                                     + " run 4.18.0 --runtime=quarkus (camel update list shows the versions)");
        }
        String version = cliCamelVersion();
        if (version == null || version.isBlank()) {
            throw CliException.usage("Cannot determine the Camel version of this Camel CLI: give the version to update"
                                     + " to, such as camel update run 4.18.0 (camel update list shows the versions)");
        }
        if (version.contains("SNAPSHOT")) {
            throw CliException.usage("This Camel CLI is " + version + ", not a release: give the version to update to,"
                                     + " such as camel update run 4.18.0 (camel update list shows the versions)");
        }
        return version.trim();
    }

    /**
     * Whether the project uses a newer Camel version than the version to update to, which the recipes would downgrade
     * it to: then the update fails.
     *
     * @param pom     the pom.xml of the project
     * @param version the version to update to
     * @param what    what the version is, such as {@code , the version of this Camel CLI}, or empty
     */
    private boolean downgrades(Path pom, String version, String what) {
        Optional<ProjectCamelVersion.Found> current = ProjectCamelVersion.detect(pom);
        if (current.isPresent() && current.get().isNewerThan(version)) {
            ProjectCamelVersion.Found found = current.get();
            printer().printErr("The project uses Camel " + found.describe() + " (" + found.where() + "), which "
                               + (found.range() != null ? "allows versions newer" : "is newer") + " than " + version + what
                               + ": camel update run does not downgrade a project. "
                               + (found.unbounded()
                                       ? "Give the project a Camel version, or a version range with an upper bound, first."
                                       : "Give a version that is not older than " + found.version()
                                         + " (camel update list shows them)."));
            return true;
        }
        return false;
    }

    /**
     * The Camel version of the Camel CLI, or null when it cannot be determined.
     */
    protected String cliCamelVersion() {
        return VersionHelper.extractCamelVersion();
    }

    /**
     * The downloader of the upgrade recipes and versions.
     */
    protected MavenDependencyDownloader createDownloader() {
        return new MavenDependencyDownloader();
    }

    /**
     * Executes a shell command and prints its output.
     *
     * @param  command              the command to execute
     * @return                      the exit code of the command execution
     * @throws IOException          if an I/O error occurs
     * @throws InterruptedException if the command execution is interrupted
     */
    protected int executeCommand(List<String> command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command).directory(projectDir.toFile());
        Process p = pb.redirectErrorStream(true)
                .start();

        // print the output while the command runs, so the timeout applies to the command
        Thread reader = new Thread(() -> {
            try (BufferedReader stdInput = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = stdInput.readLine()) != null) {
                    printer().println(line);
                }
            } catch (IOException e) {
                // the command was destroyed
            }
        }, "camel-update-output");
        reader.setDaemon(true);
        reader.start();

        if (!p.waitFor(updateMixin.upgradeTimeout, TimeUnit.SECONDS)) {
            p.destroyForcibly();
            throw CliException.timeout("Update did not finish within " + updateMixin.upgradeTimeout + " seconds");
        }
        reader.join(TimeUnit.SECONDS.toMillis(5));
        return p.exitValue();
    }
}
