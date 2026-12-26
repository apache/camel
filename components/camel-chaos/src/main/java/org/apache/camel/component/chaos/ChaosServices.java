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
package org.apache.camel.component.chaos;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.LongPredicate;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.apache.camel.util.HomeHelper;
import org.apache.camel.util.json.JsonObject;
import org.apache.camel.util.json.Jsoner;

/**
 * The services that {@code camel infra run} runs in a container on this machine, for the {@code service=} target of
 * {@code stall} and {@code lifecycle} (CAMEL-26806): a rule pauses (docker pause) or stops (docker stop) the container
 * of the service, and brings it back after the duration (docker unpause, docker start), so the routes that use the
 * service lose it for real: the connections hang, or are refused, and the consumers must reconnect. A stopped container
 * keeps its data, so a consumer resumes where it was (camel infra restart would start a new container, without it).
 * <p>
 * {@code camel infra run} writes a file per service in the Camel directory
 * ({@code ~/.camel/infra-<service>-<pid>.json}, read here as the CLI connector finds that directory), with the id of
 * its container; the service runs while its process is alive. The container is found again each time a rule acts, as a
 * service started again has another container. The commands go to the {@code docker} command (a Podman installation
 * that provides it works too).
 */
class ChaosServices {

    /** The container of a camel infra service: the name of the service, the pid of camel infra, the container id. */
    record Container(String service, long pid, String id) {
    }

    /**
     * The state of a container, as {@code docker inspect} names it, or {@link #GONE} when there is no such container.
     */
    static final String RUNNING = "running";
    static final String PAUSED = "paused";
    static final String EXITED = "exited";
    static final String GONE = "gone";

    // a container id or name: what docker accepts, and nothing a command could take for an option
    private static final Pattern CONTAINER = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]*");
    // how long a docker command may take: a stop waits up to 10 seconds for the service to end before it kills it
    private static final long TIMEOUT_SECONDS = 60;

    private final Path camelDir;
    private final LongPredicate alive;

    ChaosServices() {
        this(Path.of(HomeHelper.resolveHomeDir(), ".camel"),
             pid -> ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
    }

    ChaosServices(Path camelDir, LongPredicate alive) {
        this.camelDir = camelDir;
        this.alive = alive;
    }

    /** The container of the camel infra service of this name that runs now, or null. */
    Container find(String service) {
        for (Path file : files(service)) {
            String id = containerId(file);
            if (id != null) {
                return new Container(service, pid(file, service), id);
            }
        }
        return null;
    }

    /**
     * Why a rule cannot act on the service, or null when camel infra runs it in a container: it does not run, or it
     * runs without a container (an embedded service).
     */
    String whyNot(String service) {
        List<Path> files = files(service);
        if (files.isEmpty()) {
            return "camel infra runs no service " + service + " (start it with camel infra run " + service + ")";
        }
        for (Path file : files) {
            if (containerId(file) != null) {
                return null;
            }
        }
        return "the service " + service + " of camel infra runs in no container, so chaos cannot pause or stop it";
    }

    /** The state of the container: running, paused, exited (others as docker names them), or gone. */
    String state(Container container) throws IOException, InterruptedException {
        Result r = docker("inspect", "--format", "{{.State.Status}}", checked(container.id()));
        if (r.exit() != 0) {
            if (r.output().toLowerCase(Locale.ROOT).contains("no such")) {
                return GONE;
            }
            throw new IOException(r.failure("docker inspect"));
        }
        return r.output().strip();
    }

    /** Pauses the container (its processes freeze: the connections to it hang). */
    void pause(Container container) throws IOException, InterruptedException {
        command("pause", container);
    }

    void unpause(Container container) throws IOException, InterruptedException {
        command("unpause", container);
    }

    /** Stops the container (the connections to it are closed and refused), which keeps its data. */
    void stop(Container container) throws IOException, InterruptedException {
        command("stop", container);
    }

    void start(Container container) throws IOException, InterruptedException {
        command("start", container);
    }

    private void command(String command, Container container) throws IOException, InterruptedException {
        Result r = docker(command, checked(container.id()));
        if (r.exit() != 0) {
            throw new IOException(r.failure("docker " + command));
        }
    }

    /** What a docker command answered: its exit code and its output (with the errors). */
    record Result(int exit, String output) {
        String failure(String command) {
            String out = output.strip();
            return command + " failed with exit code " + exit + (out.isEmpty() ? "" : ": " + out);
        }
    }

    /** Runs a docker command; the tests run none. */
    Result docker(String... args) throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(args.length + 1);
        command.add("docker");
        command.addAll(List.of(args));
        Process process;
        try {
            process = new ProcessBuilder(command).redirectErrorStream(true).start();
        } catch (IOException e) {
            throw new IOException("could not run docker (it must be on the PATH): " + e.getMessage(), e);
        }
        try {
            if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException(String.join(" ", command) + " did not end within " + TIMEOUT_SECONDS + " seconds");
            }
            return new Result(process.exitValue(), new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            process.destroyForcibly();
            throw e;
        }
    }

    private static String checked(String container) {
        if (!CONTAINER.matcher(container).matches()) {
            throw new IllegalArgumentException("not a container id or name: " + container);
        }
        return container;
    }

    /** The files of the service whose process is alive, the newest first. */
    private List<Path> files(String service) {
        List<Path> answer = new ArrayList<>();
        String prefix = "infra-" + service + "-";
        try (Stream<Path> list = Files.list(camelDir)) {
            for (Path file : list.toList()) {
                String name = file.getFileName().toString();
                if (name.startsWith(prefix) && name.endsWith(".json")) {
                    long pid = pid(file, service);
                    if (pid > 0 && alive.test(pid)) {
                        answer.add(file);
                    }
                }
            }
        } catch (IOException e) {
            // no Camel directory: camel infra runs nothing
        }
        answer.sort(Comparator.comparingLong((Path f) -> pid(f, service)).reversed());
        return answer;
    }

    /**
     * The pid in the name of the file, or -1 when the rest of the name is not one (another service, such as kafka-ui).
     */
    private static long pid(Path file, String service) {
        String name = file.getFileName().toString();
        String pid = name.substring(("infra-" + service + "-").length(), name.length() - ".json".length());
        if (pid.isEmpty() || pid.length() > 18 || !pid.chars().allMatch(Character::isDigit)) {
            return -1;
        }
        return Long.parseLong(pid);
    }

    /** The container of the service, from its file: the id, else the name, or null when it has none. */
    private static String containerId(Path file) {
        try {
            Object json = Jsoner.deserialize(Files.readString(file));
            if (json instanceof JsonObject jo) {
                for (String key : List.of("containerId", "containerName")) {
                    String value = jo.getString(key);
                    if (value != null && CONTAINER.matcher(value).matches()) {
                        return value;
                    }
                }
            }
        } catch (Exception e) {
            // a file being written, or not one of camel infra
        }
        return null;
    }
}
