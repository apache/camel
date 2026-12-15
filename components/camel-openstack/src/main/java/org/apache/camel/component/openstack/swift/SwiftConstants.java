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
package org.apache.camel.component.openstack.swift;

import org.apache.camel.component.openstack.common.OpenstackConstants;
import org.apache.camel.spi.Metadata;

@Deprecated(since = "4.24")
public final class SwiftConstants extends OpenstackConstants {

    public static final String SWIFT_SUBSYSTEM_OBJECTS = "objects";
    public static final String SWIFT_SUBSYSTEM_CONTAINERS = "containers";

    /**
     * The container name.
     */
    @Metadata(label = "object container", description = "The container name.", javaType = "String")
    public static final String CONTAINER_NAME = "CamelOpenstackSwiftContainerName";
    /**
     * The object name.
     */
    @Metadata(label = "object", description = "The object name.", javaType = "String")
    public static final String OBJECT_NAME = "CamelOpenstackSwiftObjectName";

    /**
     * The metadata to set on the container when it is created or updated.
     */
    @Metadata(label = "container", description = "The metadata to set on the container when it is created or updated.",
              javaType = "Map<String, String>")
    public static final String CONTAINER_METADATA_PREFIX = "CamelOpenstackSwiftContainerMetadata";
    /**
     * The name of the container to keep the older versions of the objects in, which enables versioning.
     */
    @Metadata(label = "container",
              description = "The name of the container to keep the older versions of the objects in, which enables versioning.",
              javaType = "String")
    public static final String VERSIONS_LOCATION = "CamelOpenstackSwiftVersionsLocation";
    /**
     * The read access control list (ACL) of the container.
     */
    @Metadata(label = "container", description = "The read access control list (ACL) of the container.", javaType = "String")
    public static final String CONTAINER_READ = "CamelOpenstackSwiftContainerRead";
    /**
     * The write access control list (ACL) of the container.
     */
    @Metadata(label = "container", description = "The write access control list (ACL) of the container.", javaType = "String")
    public static final String CONTAINER_WRITE = "CamelOpenstackSwiftContainerWrite";

    /**
     * The maximum number of containers to list.
     */
    @Metadata(label = "container", description = "The maximum number of containers to list.", javaType = "Integer")
    public static final String LIMIT = "CamelOpenstackSwiftLimit";
    /**
     * List only the containers whose names are greater than this value.
     */
    @Metadata(label = "container", description = "List only the containers whose names are greater than this value.",
              javaType = "String")
    public static final String MARKER = "CamelOpenstackSwiftMarker";
    /**
     * List only the containers whose names are less than this value.
     */
    @Metadata(label = "container", description = "List only the containers whose names are less than this value.",
              javaType = "String")
    public static final String END_MARKER = "CamelOpenstackSwiftEndMarker";
    /**
     * The delimiter character: names that share the part up to the delimiter are listed as one entry.
     */
    @Metadata(label = "container",
              description = "The delimiter character: names that share the part up to the delimiter are listed as one entry.",
              javaType = "Character")
    public static final String DELIMITER = "CamelOpenstackSwiftDelimiter";
    /**
     * The pseudo folder path to list the names nested in.
     */
    @Metadata(label = "container object", description = "The pseudo folder path to list the names nested in.",
              javaType = "String")
    public static final String PATH = "CamelOpenstackSwiftPath";

    public static final String GET_METADATA = "getMetadata";
    public static final String CREATE_UPDATE_METADATA = "createUpdateMetadata";
    public static final String DELETE_METADATA = "deleteMetadata";

    private SwiftConstants() {
    }

}
