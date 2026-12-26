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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongPredicate;

/**
 * The camel infra services of a test: their files in a Camel directory of the test, and a docker of its own that keeps
 * the states of the containers and the commands it was given, so no docker runs.
 */
final class FakeServices extends ChaosServices {

    final Map<String, String> states = new ConcurrentHashMap<>();
    final List<String> commands = new CopyOnWriteArrayList<>();
    // a docker command that fails, such as pause
    volatile String failing;

    private final Path camelDir;

    FakeServices(Path camelDir, LongPredicate alive) {
        super(camelDir, alive);
        this.camelDir = camelDir;
    }

    /** A Camel directory where camel infra runs kafka (pid 4242) in container abc123def456, which runs. */
    static FakeServices kafka(Path camelDir) throws IOException {
        FakeServices services = new FakeServices(camelDir, pid -> Set.of(4242L, 4343L).contains(pid));
        services.write("infra-kafka-4242.json", "{\"brokers\": \"localhost:9092\", \"containerId\": \"abc123def456\"}");
        services.states.put("abc123def456", RUNNING);
        return services;
    }

    void write(String name, String json) throws IOException {
        Files.writeString(camelDir.resolve(name), json);
    }

    @Override
    Result docker(String... args) {
        commands.add(String.join(" ", args));
        String command = args[0];
        String container = args[args.length - 1];
        if (command.equals(failing)) {
            return new Result(1, "Error response from daemon: cannot " + command + " now\n");
        }
        String state = states.get(container);
        if (state == null) {
            return new Result(1, "Error: No such object: " + container + "\n");
        }
        String next = switch (command) {
            case "inspect" -> state;
            case "pause" -> RUNNING.equals(state) ? PAUSED : null;
            case "unpause" -> PAUSED.equals(state) ? RUNNING : null;
            case "stop" -> EXITED;
            case "start" -> RUNNING;
            default -> null;
        };
        if (next == null) {
            return new Result(1, "Error response from daemon: container " + container + " is " + state + "\n");
        }
        states.put(container, next);
        return new Result(0, "inspect".equals(command) ? state + "\n" : container + "\n");
    }
}
