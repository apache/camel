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

/**
 * Stands in for the MCP server in {@link McpCommandTest}: it exits with {@link #EXPECTED} when it was started with the
 * options that camel mcp --http --port 9123 --log-level DEBUG gives the server, else with 1.
 */
public final class FakeMcpServer {

    static final int EXPECTED = 42;

    private FakeMcpServer() {
    }

    public static void main(String[] args) {
        boolean ok = "DEBUG".equals(System.getProperty("quarkus.log.level"))
                && "true".equals(System.getProperty("quarkus.http.host-enabled"))
                && "9123".equals(System.getProperty("quarkus.http.port"));
        System.exit(ok ? EXPECTED : 1);
    }
}
