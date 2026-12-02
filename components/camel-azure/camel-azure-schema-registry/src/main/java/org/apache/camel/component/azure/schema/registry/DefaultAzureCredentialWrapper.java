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
package org.apache.camel.component.azure.schema.registry;

import com.azure.core.credential.AccessToken;
import com.azure.core.credential.TokenCredential;
import com.azure.core.credential.TokenRequestContext;
import com.azure.identity.DefaultAzureCredentialBuilder;
import reactor.core.publisher.Mono;

/**
 * A {@link TokenCredential} with a no-argument constructor that delegates to the {@code DefaultAzureCredential} of
 * Azure Identity.
 *
 * @deprecated create the credential as a bean with the builder of Azure Identity instead (builderClass
 *             com.azure.identity.DefaultAzureCredentialBuilder in a YAML or XML bean).
 */
@Deprecated(since = "4.25")
public class DefaultAzureCredentialWrapper implements TokenCredential {

    private final TokenCredential credential;

    public DefaultAzureCredentialWrapper() {
        this.credential = new DefaultAzureCredentialBuilder().build();
    }

    @Override
    public Mono<AccessToken> getToken(TokenRequestContext tokenRequestContext) {
        return this.credential.getToken(tokenRequestContext);
    }
}
