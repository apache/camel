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
package org.apache.camel.impl.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.PluginHelper;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.support.task.Task;
import org.apache.camel.support.task.TaskManagerRegistry;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "internal-tasks", displayName = "Internal Tasks",
            description = "Lists the internal tasks that Camel runs and repeats within a time or attempt budget, with their status, attempts and timing")
public class TaskRegistryDevConsole extends AbstractDevConsole {

    public record TaskEntry(
            @Metadata(description = "The task name") String name,
            @Metadata(description = "The task status: Active, Inactive, Exhausted, Completed or Failed") String status,
            @Metadata(description = "Whether the task is running an attempt now (false while it waits for the next one)") boolean attempting,
            @Metadata(description = "Number of attempts so far") int attempts,
            @Metadata(description = "The interval in milliseconds between attempts") long delay,
            @Metadata(description = "Time in milliseconds since the first attempt, -1 before it") long elapsed,
            @Metadata(description = "Epoch time in milliseconds of the first attempt, -1 before it") long firstTime,
            @Metadata(description = "Epoch time in milliseconds of the last attempt, -1 before the first attempt") long lastTime,
            @Metadata(description = "Epoch time in milliseconds when the next attempt is planned, -1 before the first attempt") long nextTime,
            @Metadata(description = "The message of the exception the task failed with (only present when the task failed)") String error) {
    }

    public record Response(@Metadata(description = "The internal tasks") List<TaskEntry> tasks) {
    }

    public TaskRegistryDevConsole() {
        super("camel", "internal-tasks", "Internal Tasks",
              "Lists the internal tasks that Camel runs and repeats within a time or attempt budget, with their status, attempts and timing");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        TaskManagerRegistry reg = PluginHelper.getTaskManagerRegistry(getCamelContext().getCamelContextExtension());
        sb.append(String.format("%nTasks: %s", reg.getSize()));
        int id = 0;
        for (Task task : reg.getTasks()) {
            String failure = task.getException() != null ? task.getException().getMessage() : "";
            sb.append(String.format(
                    "\n    #%d (name=%s status=%s attempts=%d delay=%d elapsed=%d first=%d last=%d next=%d failure=%s",
                    id, task.getName(), task.getStatus().name(), task.iteration(), task.getCurrentDelay(),
                    task.getCurrentElapsedTime(), task.getFirstAttemptTime(), task.getLastAttemptTime(),
                    task.getNextAttemptTime(), failure));
            id++;
        }
        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        List<TaskEntry> tasks = new ArrayList<>();

        TaskManagerRegistry reg = PluginHelper.getTaskManagerRegistry(getCamelContext().getCamelContextExtension());
        for (Task task : reg.getTasks()) {
            String failure = task.getException() != null ? task.getException().getMessage() : null;
            tasks.add(new TaskEntry(
                    task.getName(), task.getStatus().name(), task.isAttempting(), task.iteration(),
                    task.getCurrentDelay(), task.getCurrentElapsedTime(), task.getFirstAttemptTime(),
                    task.getLastAttemptTime(), task.getNextAttemptTime(), failure));
        }

        Response response = new Response(tasks);
        return JsonRecordSupport.toJsonObject(response);
    }

}
