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
package org.apache.camel.component.apicurioregistry;

import org.apache.camel.spi.Metadata;

public interface ApicurioRegistryConstants {

    /**
     * The operation that the producer performs. Overrides the operation endpoint option.
     */
    @Metadata(description = "The operation that the producer performs. Overrides the operation endpoint option.",
              javaType = "String")
    String HEADER_OPERATION = "CamelApicurioRegistryOperation";

    /**
     * The ID of the group. The consumer sets it on every exchange. On the producer it overrides the group ID of the
     * endpoint path.
     */
    @Metadata(description = "The ID of the group. The consumer sets it on every exchange. On the producer it overrides the"
                            + " group ID of the endpoint path.",
              javaType = "String")
    String HEADER_GROUP_ID = "CamelApicurioRegistryGroupId";

    /**
     * The ID of the artifact. The consumer sets it on every exchange. On the producer it overrides the artifact ID of
     * the endpoint path.
     */
    @Metadata(description = "The ID of the artifact. The consumer sets it on every exchange. On the producer it overrides"
                            + " the artifact ID of the endpoint path.",
              javaType = "String")
    String HEADER_ARTIFACT_ID = "CamelApicurioRegistryArtifactId";

    /**
     * The artifact type, such as AVRO, PROTOBUF, JSON or OPENAPI. The consumer sets the type of the version. On the
     * producer it overrides the artifactType option, and searchArtifacts filters by it.
     */
    @Metadata(description = "The artifact type, such as AVRO, PROTOBUF, JSON or OPENAPI. The consumer sets the type of the"
                            + " version. On the producer it overrides the artifactType option, and searchArtifacts filters"
                            + " by it.",
              javaType = "String")
    String HEADER_ARTIFACT_TYPE = "CamelApicurioRegistryArtifactType";

    /**
     * The version of the artifact. The consumer sets the version that it delivers. updateArtifact uses it as the
     * version of the new version (the registry assigns one when it is not set), and getArtifactContent as the version
     * expression to read: a version, or a branch such as branch=latest (the default).
     */
    @Metadata(description = "The version of the artifact. The consumer sets the version that it delivers. updateArtifact"
                            + " uses it as the version of the new version (the registry assigns one when it is not set),"
                            + " and getArtifactContent as the version expression to read: a version, or a branch such as"
                            + " branch=latest (the default).",
              javaType = "String")
    String HEADER_VERSION = "CamelApicurioRegistryVersion";

    /**
     * The name of the artifact. createArtifact sets it on the new artifact, and searchArtifacts filters by it.
     */
    @Metadata(description = "The name of the artifact. createArtifact sets it on the new artifact, and searchArtifacts"
                            + " filters by it.",
              javaType = "String")
    String HEADER_ARTIFACT_NAME = "CamelApicurioRegistryArtifactName";

    /**
     * The description. createArtifact sets it on the new artifact and createGroup on the new group; searchArtifacts
     * filters by it.
     */
    @Metadata(description = "The description. createArtifact sets it on the new artifact and createGroup on the new group;"
                            + " searchArtifacts filters by it.",
              javaType = "String")
    String HEADER_ARTIFACT_DESCRIPTION = "CamelApicurioRegistryArtifactDescription";

    /**
     * What createArtifact does when the artifact already exists: FAIL, CREATE_VERSION or FIND_OR_CREATE_VERSION.
     * Overrides the ifExists option.
     */
    @Metadata(description = "What createArtifact does when the artifact already exists: FAIL, CREATE_VERSION or"
                            + " FIND_OR_CREATE_VERSION. Overrides the ifExists option.",
              javaType = "String")
    String HEADER_IF_EXISTS = "CamelApicurioRegistryIfExists";

    /**
     * The content type of the content that createArtifact, updateArtifact, validate and testCompatibility send, such as
     * application/json. If not set, the producer derives it from the content and the artifact type.
     */
    @Metadata(description = "The content type of the content that createArtifact, updateArtifact, validate and"
                            + " testCompatibility send, such as application/json. If not set, the producer derives it from"
                            + " the content and the artifact type.",
              javaType = "String")
    String HEADER_CONTENT_TYPE = "CamelApicurioRegistryContentType";

    /**
     * The global ID of the artifact version, unique in the registry.
     */
    @Metadata(label = "consumer", description = "The global ID of the artifact version, unique in the registry.",
              javaType = "Long")
    String HEADER_GLOBAL_ID = "CamelApicurioRegistryGlobalId";

    /**
     * The ID of the content of the artifact version. Versions with the same content share it.
     */
    @Metadata(label = "consumer",
              description = "The ID of the content of the artifact version. Versions with the same content share it.",
              javaType = "Long")
    String HEADER_CONTENT_ID = "CamelApicurioRegistryContentId";

    /**
     * The state of the artifact version, such as ENABLED, DEPRECATED, DISABLED or DRAFT.
     */
    @Metadata(label = "consumer",
              description = "The state of the artifact version, such as ENABLED, DEPRECATED, DISABLED or DRAFT.",
              javaType = "String")
    String HEADER_VERSION_STATE = "CamelApicurioRegistryVersionState";

    /**
     * Whether the check passed. Set by validate and testCompatibility.
     */
    @Metadata(description = "Whether the check passed. Set by validate and testCompatibility.", javaType = "Boolean")
    String HEADER_VALIDATION_RESULT = "CamelApicurioRegistryValidationResult";

    /**
     * Rule violation details from validate or testCompatibility. Cleared before each check.
     */
    @Metadata(description = "Rule violation details from validate or testCompatibility. Cleared before each check.",
              javaType = "String")
    String HEADER_VALIDATION_ERRORS = "CamelApicurioRegistryValidationErrors";

    /**
     * Labels to filter searchArtifacts by, as key:value pairs. Either a comma-separated String or a collection.
     */
    @Metadata(label = "producer",
              description = "Labels to filter searchArtifacts by, as key:value pairs. Either a comma-separated String"
                            + " or a collection.",
              javaType = "String")
    String HEADER_LABELS = "CamelApicurioRegistryLabels";

    /**
     * The number of results to skip in searchArtifacts. Defaults to 0.
     */
    @Metadata(label = "producer", description = "The number of results to skip in searchArtifacts. Defaults to 0.",
              javaType = "Integer")
    String HEADER_SEARCH_OFFSET = "CamelApicurioRegistrySearchOffset";

    /**
     * The maximum number of results returned by searchArtifacts. The registry defaults to 20.
     */
    @Metadata(label = "producer",
              description = "The maximum number of results returned by searchArtifacts. The registry defaults to 20.",
              javaType = "Integer")
    String HEADER_SEARCH_LIMIT = "CamelApicurioRegistrySearchLimit";

    /**
     * The sort order for searchArtifacts: asc or desc
     */
    @Metadata(label = "producer", description = "The sort order for searchArtifacts: asc or desc", javaType = "String")
    String HEADER_SEARCH_ORDER = "CamelApicurioRegistrySearchOrder";

    /**
     * The field to sort searchArtifacts by: groupId, artifactId, createdOn, modifiedOn, artifactType or name
     */
    @Metadata(label = "producer",
              description = "The field to sort searchArtifacts by: groupId, artifactId, createdOn, modifiedOn,"
                            + " artifactType or name",
              javaType = "String")
    String HEADER_SEARCH_ORDER_BY = "CamelApicurioRegistrySearchOrderBy";

    String OPERATION_CREATE_ARTIFACT = "createArtifact";
    String OPERATION_UPDATE_ARTIFACT = "updateArtifact";
    String OPERATION_DELETE_ARTIFACT = "deleteArtifact";
    String OPERATION_GET_ARTIFACT_CONTENT = "getArtifactContent";
    String OPERATION_GET_ARTIFACT_METADATA = "getArtifactMetadata";
    String OPERATION_SEARCH_ARTIFACTS = "searchArtifacts";
    String OPERATION_LIST_VERSIONS = "listVersions";
    String OPERATION_CREATE_GROUP = "createGroup";
    String OPERATION_TEST_COMPATIBILITY = "testCompatibility";
    String OPERATION_VALIDATE = "validate";
}
