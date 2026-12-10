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

import java.lang.management.ManagementFactory;
import java.lang.management.RuntimeMXBean;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.TimeUtils;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "jvm", displayName = "JVM",
            description = "The JVM name, version, vendor, uptime and process ID, with its input arguments and classpath")
@Configurer(extended = true)
public class JvmDevConsole extends AbstractDevConsole {

    public record Response(
            @Metadata(description = "The JVM name") String vmName,
            @Metadata(description = "The JVM version") String vmVersion,
            @Metadata(description = "The JVM vendor") String vmVendor,
            @Metadata(description = "The JVM uptime as text, such as 2h15m") String vmUptime,
            @Metadata(description = "The process ID") Long pid,
            @Metadata(description = "The JVM input arguments, such as -Xmx512m, separated by spaces (only present when any are set)") String inputArguments,
            @Metadata(description = "The boot classpath entries (only present when supported and showClasspath is enabled)") List<String> bootClasspath,
            @Metadata(description = "The classpath entries (only present when showClasspath is enabled)") List<String> classpath) {
    }

    @Metadata(defaultValue = "true", description = "Show classpath information")
    private boolean showClasspath = true;

    public JvmDevConsole() {
        super("jvm", "jvm", "JVM",
              "The JVM name, version, vendor, uptime and process ID, with its input arguments and classpath");
    }

    public boolean isShowClasspath() {
        return showClasspath;
    }

    public void setShowClasspath(boolean showClasspath) {
        this.showClasspath = showClasspath;
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        RuntimeMXBean mb = ManagementFactory.getRuntimeMXBean();
        if (mb != null) {
            sb.append(String.format("Java Name: %s%n", mb.getVmName()));
            sb.append(String.format("Java Version: %s%n", mb.getVmVersion()));
            sb.append(String.format("Java Vendor: %s%n", mb.getVmVendor()));
            sb.append(String.format("Uptime: %s%n", TimeUtils.printDuration(mb.getUptime())));
            sb.append(String.format("PID: %s%n", mb.getPid()));
            if (!mb.getInputArguments().isEmpty()) {
                sb.append("Input Arguments:");
                String arg = String.join("\n    ", mb.getInputArguments());
                sb.append("\n    ").append(arg).append("\n");
            }
            if (showClasspath) {
                if (mb.isBootClassPathSupported()) {
                    sb.append("Boot Classpath:");
                    String cp = String.join("\n    ", mb.getBootClassPath().split("[:|;]"));
                    sb.append("\n    ").append(cp).append("\n");
                }
                sb.append("Classpath:");
                String cp = String.join("\n    ", mb.getClassPath().split("[:|;]"));
                sb.append("\n    ").append(cp).append("\n");
            }
        }

        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        RuntimeMXBean mb = ManagementFactory.getRuntimeMXBean();
        Response response;
        if (mb != null) {
            String inputArguments = !mb.getInputArguments().isEmpty() ? String.join(" ", mb.getInputArguments()) : null;
            List<String> bootClasspath = showClasspath && mb.isBootClassPathSupported()
                    ? Arrays.asList(mb.getBootClassPath().split("[:|;]")) : null;
            List<String> classpath = showClasspath ? Arrays.asList(mb.getClassPath().split("[:|;]")) : null;
            response = new Response(
                    mb.getVmName(), mb.getVmVersion(), mb.getVmVendor(), TimeUtils.printDuration(mb.getUptime()),
                    mb.getPid(), inputArguments, bootClasspath, classpath);
        } else {
            response = new Response(null, null, null, null, null, null, null, null);
        }
        return JsonRecordSupport.toJsonObject(response);
    }
}
