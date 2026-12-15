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
package org.apache.camel.component.cyberark.vault;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel CyberArk Conjur Vault component
 */
public interface CyberArkVaultConstants {

    /**
     * The operation to perform: getSecret or createSecret. Overrides the operation option.
     */
    @Metadata(label = "producer", description = "The operation to perform: getSecret or createSecret. Overrides the operation"
                                                + " option.",
              javaType = "org.apache.camel.component.cyberark.vault.CyberArkVaultOperations")
    String OPERATION = "CamelCyberArkVaultOperation";
    /**
     * The ID of the Conjur variable (secret) to read or write, which overrides the secretId option. The producer also
     * sets it on the result of getSecret and createSecret.
     */
    @Metadata(label = "producer", description = "The ID of the Conjur variable (secret) to read or write, which overrides the"
                                                + " secretId option. The producer also sets it on the result of getSecret and"
                                                + " createSecret.",
              javaType = "String")
    String SECRET_ID = "CamelCyberArkVaultSecretId";
    /**
     * The version of the secret that getSecret reads. Without this header, getSecret reads the latest version. The
     * producer keeps it on the result when it was given.
     */
    @Metadata(label = "producer", description = "The version of the secret that getSecret reads. Without this header, getSecret"
                                                + " reads the latest version. The producer keeps it on the result when it was"
                                                + " given.",
              javaType = "String")
    String SECRET_VERSION = "CamelCyberArkVaultSecretVersion";
    /**
     * The value that createSecret stores. Without this header the message body is stored.
     */
    @Metadata(label = "producer", description = "The value that createSecret stores. Without this header the message body is"
                                                + " stored.",
              javaType = "String")
    String SECRET_VALUE = "CamelCyberArkVaultSecretValue";
}
