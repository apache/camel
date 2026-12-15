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
package org.apache.camel.component.google.secret.manager;

import org.apache.camel.spi.Metadata;

public interface GoogleSecretManagerConstants {
    /**
     * The operation that the producer performs. It overrides the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It overrides the operation option.",
              javaType = "org.apache.camel.component.google.secret.manager.GoogleSecretManagerOperations")
    String OPERATION = "CamelGoogleSecretManagerOperation";
    /**
     * The ID of the secret, such as my-secret, without the projects/{project}/secrets/ prefix. createSecret,
     * getSecretVersion and deleteSecret need it, unless pojoRequest=true. An ID has at most 255 characters: letters,
     * digits, hyphens and underscores. createSecret fails if a secret with this ID exists already.
     */
    @Metadata(description = "The ID of the secret, such as my-secret, without the projects/{project}/secrets/ prefix."
                            + " createSecret, getSecretVersion and deleteSecret need it, unless pojoRequest=true. An ID has"
                            + " at most 255 characters: letters, digits, hyphens and underscores. createSecret fails if a"
                            + " secret with this ID exists already.",
              javaType = "String")
    String SECRET_ID = "CamelGoogleSecretManagerSecretId";
    /**
     * The version of the secret that getSecretVersion reads: a version number, such as 1, or the latest alias, which is
     * the most recently created version. Not used when pojoRequest=true.
     */
    @Metadata(description = "The version of the secret that getSecretVersion reads: a version number, such as 1, or the"
                            + " latest alias, which is the most recently created version. Not used when pojoRequest=true.",
              javaType = "String", defaultValue = "latest")
    String VERSION_ID = "CamelGoogleSecretManagerVersionId";
    String REPLICATION = "CamelGoogleSecretManagerReplication";
}
