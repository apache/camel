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
package org.apache.camel.component.microsoft.teams.auth;

import org.apache.camel.component.microsoft.teams.MicrosoftTeamsConfiguration;
import org.apache.camel.util.ObjectHelper;

public final class TokenProviders {

    private TokenProviders() {
    }

    /**
     * @return a provider for the credentials of the configuration, or null when it has no Graph credentials
     */
    public static TokenProvider from(MicrosoftTeamsConfiguration configuration) {
        if (ObjectHelper.isNotEmpty(configuration.getAccessToken())) {
            return new StaticTokenProvider(configuration.getAccessToken());
        }
        if (ObjectHelper.isNotEmpty(configuration.getClientSecret())
                || ObjectHelper.isNotEmpty(configuration.getRefreshToken())) {
            return new MsalTokenProvider(configuration);
        }
        return null;
    }
}
