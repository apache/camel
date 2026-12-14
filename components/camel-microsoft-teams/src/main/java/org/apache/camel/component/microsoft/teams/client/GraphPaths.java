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
package org.apache.camel.component.microsoft.teams.client;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * The Microsoft Graph paths of a channel. Every ID is encoded as one path segment, so that an ID such as
 * 19:abc@thread.tacv2 or one with a slash cannot change the path.
 */
public final class GraphPaths {

    private GraphPaths() {
    }

    public static String channelMessages(String teamId, String channelId) {
        return "/teams/" + segment(teamId) + "/channels/" + segment(channelId) + "/messages";
    }

    public static String channelMessagesDelta(String teamId, String channelId) {
        return channelMessages(teamId, channelId) + "/delta";
    }

    private static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
