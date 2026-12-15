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
package org.apache.camel.component.openstack.glance;

import org.apache.camel.component.openstack.common.OpenstackConstants;
import org.apache.camel.spi.Metadata;

@Deprecated(since = "4.24")
public final class GlanceConstants extends OpenstackConstants {

    /**
     * The disk format of the image, such as RAW, QCOW2, VMDK or ISO.
     */
    @Metadata(description = "The disk format of the image, such as RAW, QCOW2, VMDK or ISO.",
              javaType = "org.openstack4j.model.image.DiskFormat")
    public static final String DISK_FORMAT = "CamelOpenstackGlanceDiskFormat";
    /**
     * The container format of the image, such as BARE, OVF or DOCKER.
     */
    @Metadata(description = "The container format of the image, such as BARE, OVF or DOCKER.",
              javaType = "org.openstack4j.model.image.ContainerFormat")
    public static final String CONTAINER_FORMAT = "CamelOpenstackGlanceContainerFormat";
    /**
     * The owner of the image (a project ID).
     */
    @Metadata(description = "The owner of the image (a project ID).", javaType = "String")
    public static final String OWNER = "CamelOpenstackGlanceOwner";
    /**
     * Whether the image is publicly available.
     */
    @Metadata(description = "Whether the image is publicly available.", javaType = "Boolean")
    public static final String IS_PUBLIC = "CamelOpenstackGlanceIsPublic";
    /**
     * The minimum amount of RAM in MB needed to boot the image.
     */
    @Metadata(description = "The minimum amount of RAM in MB needed to boot the image.", javaType = "Long")
    public static final String MIN_RAM = "CamelOpenstackGlanceMinRam";
    /**
     * The minimum disk size in GB needed to boot the image.
     */
    @Metadata(description = "The minimum disk size in GB needed to boot the image.", javaType = "Long")
    public static final String MIN_DISK = "CamelOpenstackGlanceMinDisk";
    /**
     * The size of the image data in bytes.
     */
    @Metadata(description = "The size of the image data in bytes.", javaType = "Long")
    public static final String SIZE = "CamelOpenstackGlanceSize";
    /**
     * The MD5 checksum of the image data.
     */
    @Metadata(description = "The MD5 checksum of the image data.", javaType = "String")
    public static final String CHECKSUM = "CamelOpenstackGlanceChecksum";

    public static final String RESERVE = "reserve";
    public static final String UPLOAD = "upload";

    private GlanceConstants() {
    }

}
