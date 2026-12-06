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
package org.apache.camel.component.dhis2.api;

import java.util.Map;
import java.util.Objects;

import org.apache.camel.RuntimeCamelException;
import org.hisp.dhis.integration.sdk.api.Dhis2Client;
import org.hisp.dhis.integration.sdk.api.operation.PostOperation;

/**
 * Generate the DHIS2 analytics tables
 */
public class Dhis2ResourceTables {
    private final Dhis2Client dhis2Client;

    public Dhis2ResourceTables(Dhis2Client dhis2Client) {
        this.dhis2Client = dhis2Client;
    }

    /**
     * Start the generation of the DHIS2 analytics tables and, unless async is set, wait until it completes
     *
     * @param skipAggregate whether DHIS2 skips the generation of the aggregate data and completeness data. When not
     *                      set, DHIS2 does not skip it.
     * @param skipEvents    whether DHIS2 skips the generation of the event data. When not set, DHIS2 does not skip it.
     * @param lastYears     the number of last years of data to generate the tables for. When not set, DHIS2 generates
     *                      them for all years.
     * @param interval      the time in milliseconds to wait between two checks of the status of the analytics task,
     *                      when async is not true. Defaults to 30000.
     * @param async         whether to return as soon as DHIS2 has started the analytics task. By default (false) the
     *                      call waits until the task is completed and fails if DHIS2 reports an error for it. The wait
     *                      has no time limit.
     */
    public void analytics(Boolean skipAggregate, Boolean skipEvents, Integer lastYears, Integer interval, Boolean async) {
        PostOperation postOperation = dhis2Client.post("resourceTables/analytics");
        if (skipEvents != null) {
            postOperation.withParameter("skipEvents", String.valueOf(skipEvents));
        }
        if (skipAggregate != null) {
            postOperation.withParameter("skipAggregate", String.valueOf(skipAggregate));
        }
        if (lastYears != null) {
            postOperation.withParameter("lastYears", String.valueOf(lastYears));
        }

        Map<String, Object> webMessage = postOperation.transfer().returnAs(Map.class);
        Map<String, Object> response = (Map<String, Object>) webMessage.get("response");
        if (response == null) {
            throw new RuntimeCamelException("Analytics task response is null");
        }
        String taskId = (String) response.get("id");
        if (taskId == null) {
            throw new RuntimeCamelException("Analytics task ID is null");
        }

        if (async == null || !async) {
            Map<String, Object> notification = null;
            while (notification == null || !Boolean.TRUE.equals(notification.get("completed"))) {
                try {
                    Thread.sleep(Objects.requireNonNullElse(interval, 30000));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeCamelException(e);
                }
                Iterable<Map> notifications = dhis2Client.get("system/tasks/ANALYTICS_TABLE/{taskId}",
                        taskId).withoutPaging().transfer().returnAs(Map.class);
                if (notifications.iterator().hasNext()) {
                    notification = notifications.iterator().next();
                    Object level = notification.get("level");
                    if (level != null && level.equals("ERROR")) {
                        throw new RuntimeCamelException("Analytics failed => " + notification);
                    }
                }
            }
        }
    }
}
