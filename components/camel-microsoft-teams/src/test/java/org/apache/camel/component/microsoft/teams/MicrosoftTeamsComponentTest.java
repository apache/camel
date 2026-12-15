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

import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.test.junit6.CamelTestSupport;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class MicrosoftTeamsComponentTest extends CamelTestSupport {

    @Test
    public void parsesTeamAndChannel() {
        MicrosoftTeamsEndpoint endpoint
                = context.getEndpoint("microsoft-teams:team1/chan1?accessToken=x", MicrosoftTeamsEndpoint.class);
        assertThat(endpoint.getConfiguration().getTeamId()).isEqualTo("team1");
        assertThat(endpoint.getConfiguration().getChannelId()).isEqualTo("chan1");
    }

    @Test
    public void missingChannelFails() {
        assertThatThrownBy(() -> context.getEndpoint("microsoft-teams:team1?accessToken=x"))
                .isInstanceOf(ResolveEndpointFailedException.class);
    }

    @Test
    public void optionsBind() {
        MicrosoftTeamsEndpoint endpoint = context.getEndpoint(
                "microsoft-teams:t/c?tenantId=ten&clientId=cli&graphBaseUrl=http://localhost:1/v1.0&delay=5000",
                MicrosoftTeamsEndpoint.class);
        MicrosoftTeamsConfiguration cfg = endpoint.getConfiguration();
        assertThat(cfg.getTenantId()).isEqualTo("ten");
        assertThat(cfg.getClientId()).isEqualTo("cli");
        assertThat(cfg.getGraphBaseUrl()).isEqualTo("http://localhost:1/v1.0");
        assertThat(endpoint.getDelay()).isEqualTo(5000);
    }

    @Test
    public void endpointsStartFromTheConfigurationOfTheComponent() {
        MicrosoftTeamsComponent component = context.getComponent("microsoft-teams", MicrosoftTeamsComponent.class);
        component.getConfiguration().setTenantId("shared-tenant");
        component.getConfiguration().setClientId("shared-client");

        MicrosoftTeamsConfiguration first = context
                .getEndpoint("microsoft-teams:t/one?clientId=own-client", MicrosoftTeamsEndpoint.class).getConfiguration();
        MicrosoftTeamsConfiguration second
                = context.getEndpoint("microsoft-teams:u/two", MicrosoftTeamsEndpoint.class).getConfiguration();

        assertThat(first.getTenantId()).isEqualTo("shared-tenant");
        assertThat(first.getClientId()).isEqualTo("own-client");
        assertThat(first.getChannelId()).isEqualTo("one");
        assertThat(second.getClientId()).isEqualTo("shared-client");
        assertThat(second.getTeamId()).isEqualTo("u");
        assertThat(second.getChannelId()).isEqualTo("two");
        assertThat(component.getConfiguration().getClientId()).isEqualTo("shared-client");
    }

    @Test
    public void includeRepliesIsNotAnOption() {
        assertThatThrownBy(() -> context.getEndpoint("microsoft-teams:t/c?accessToken=x&includeReplies=true"))
                .isInstanceOf(ResolveEndpointFailedException.class);
    }
}
