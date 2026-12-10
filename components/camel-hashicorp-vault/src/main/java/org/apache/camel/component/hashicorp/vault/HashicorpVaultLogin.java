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
package org.apache.camel.component.hashicorp.vault;

import org.springframework.vault.authentication.ClientAuthentication;
import org.springframework.vault.client.VaultClient;

/**
 * A login that needs an optional library. Its class is created by name, only for its login, so that the client does not
 * refer to the library, which may be missing (such as in a native image built without it).
 */
interface HashicorpVaultLogin {

    /**
     * The login of the settings, which logs in with the given client.
     */
    ClientAuthentication authentication(HashicorpVaultClientSettings settings, VaultClient loginClient);
}
