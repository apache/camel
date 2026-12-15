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
package org.apache.camel.component.openstack.nova;

import org.apache.camel.component.openstack.common.OpenstackConstants;
import org.apache.camel.spi.Metadata;

@Deprecated(since = "4.24")
public final class NovaConstants extends OpenstackConstants {
    public static final String NOVA_SUBSYSTEM_FLAVORS = "flavors";
    public static final String NOVA_SUBSYSTEM_SERVERS = "servers";
    public static final String NOVA_SUBSYSTEM_KEYPAIRS = "keypairs";

    @Metadata(label = "flavor server", description = "ID of the flavor.", javaType = "String")
    public static final String FLAVOR_ID = "CamelOpenstackNovaFlavorId";

    //flavor
    @Metadata(label = "flavor", description = "The amount of RAM of the flavor in MB.", javaType = "Integer")
    public static final String RAM = "CamelOpenstackNovaRam";
    @Metadata(label = "flavor", description = "The number of virtual CPUs of the flavor.", javaType = "Integer")
    public static final String VCPU = "CamelOpenstackNovaVcpu";
    @Metadata(label = "flavor", description = "The size of the root disk of the flavor in GB.", javaType = "Integer")
    public static final String DISK = "CamelOpenstackNovaDisk";
    @Metadata(label = "flavor", description = "The size of the swap space of the flavor in MB.", javaType = "Integer")
    public static final String SWAP = "CamelOpenstackNovaSwap";
    @Metadata(label = "flavor", description = "The receive/transmit (RX/TX) factor of the flavor.", javaType = "Integer")
    public static final String RXTXFACTOR = "CamelOpenstackNovaRxtxFactor";

    //server
    @Metadata(label = "server", description = "Admin password of the new server.", javaType = "String")
    public static final String ADMIN_PASSWORD = "CamelOpenstackNovaAdminPassword";
    @Metadata(label = "server", description = "The ID of the image to boot the server from.", javaType = "String")
    public static final String IMAGE_ID = "CamelOpenstackNovaImageId";
    @Metadata(label = "server",
              description = "The name of the key pair whose public key is placed on the server when it is created.",
              javaType = "String")
    public static final String KEYPAIR_NAME = "CamelOpenstackNovaKeypairName";
    @Metadata(label = "server", description = "The IDs of the networks to attach the server to.", javaType = "List<String>")
    public static final String NETWORK = "CamelOpenstackNovaNetworkId";

    //server
    public static final String CREATE_SNAPSHOT = "createSnapshot";
    @Metadata(label = "server", description = "The action to perform on the server, such as START, STOP, PAUSE or SUSPEND.",
              javaType = "org.openstack4j.model.compute.Action")
    public static final String ACTION = "CamelOpenstackNovaAction";

    private NovaConstants() {
    }
}
