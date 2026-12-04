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
package org.apache.camel.component.openstack.cinder;

import org.apache.camel.component.openstack.common.OpenstackConstants;
import org.apache.camel.spi.Metadata;

@Deprecated(since = "4.24")
public final class CinderConstants extends OpenstackConstants {

    public static final String VOLUMES = "volumes";
    public static final String SNAPSHOTS = "snapshots";

    //volumes
    @Metadata(label = "volume", description = "The size of the volume in GiB.", javaType = "Integer")
    public static final String SIZE = "CamelOpenstackCinderSize";
    @Metadata(label = "volume", description = "The name or ID of the volume type.", javaType = "String")
    public static final String VOLUME_TYPE = "CamelOpenstackCinderVolumeType";
    @Metadata(label = "volume", description = "The ID of the image to create the volume from.", javaType = "String")
    public static final String IMAGE_REF = "CamelOpenstackCinderImageRef";
    @Metadata(label = "snapshot volume",
              description = "The ID of the snapshot, such as the snapshot to create the volume from.",
              javaType = "String")
    public static final String SNAPSHOT_ID = "CamelOpenstackCinderSnapshotId";
    @Metadata(label = "volume", description = "Whether the volume is bootable.", javaType = "Boolean")
    public static final String IS_BOOTABLE = "CamelOpenstackCinderIsBootable";

    //volumeSnapshots
    @Metadata(label = "snapshot volume", description = "The ID of the volume, such as the volume to take the snapshot of.",
              javaType = "String")
    public static final String VOLUME_ID = "CamelOpenstackCinderVolumeId";
    @Metadata(label = "snapshot", description = "Whether to take the snapshot even when the volume is attached to a server.",
              javaType = "Boolean")
    public static final String FORCE = "CamelOpenstackCinderForce";

    public static final String GET_ALL_TYPES = "getAllTypes";

    private CinderConstants() {
    }

}
