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
package org.apache.camel.component.microsoft.teams;

import java.util.Map;

import org.apache.camel.Endpoint;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.DefaultComponent;
import org.apache.camel.util.ObjectHelper;

@Component("microsoft-teams")
public class MicrosoftTeamsComponent extends DefaultComponent {

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {
        String[] parts = remaining == null ? new String[0] : remaining.split("/", 2);
        if (parts.length != 2 || ObjectHelper.isEmpty(parts[0]) || ObjectHelper.isEmpty(parts[1])) {
            throw new IllegalArgumentException(
                    "The URI must be microsoft-teams:teamId/channelId, with both the team ID and the channel ID");
        }
        MicrosoftTeamsConfiguration configuration = new MicrosoftTeamsConfiguration();
        configuration.setTeamId(parts[0]);
        configuration.setChannelId(parts[1]);
        MicrosoftTeamsEndpoint endpoint = new MicrosoftTeamsEndpoint(uri, this, configuration);
        setProperties(endpoint, parameters);
        return endpoint;
    }
}
