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
package org.apache.camel.component.openstack.neutron;

import org.apache.camel.component.openstack.common.OpenstackConstants;
import org.apache.camel.spi.Metadata;

@Deprecated(since = "4.24")
public final class NeutronConstants extends OpenstackConstants {

    public static final String NEUTRON_NETWORK_SUBSYSTEM = "networks";
    public static final String NEUTRON_SUBNETS_SYSTEM = "subnets";
    public static final String NEUTRON_PORT_SYSTEM = "ports";
    public static final String NEUTRON_ROUTER_SYSTEM = "routers";
    /**
     * The ID of the tenant (project) that owns the network, port or router.
     */
    @Metadata(label = "network port router",
              description = "The ID of the tenant (project) that owns the network, port or router.", javaType = "String")
    public static final String TENANT_ID = "CamelOpenstackNeutronTenantId";
    /**
     * The ID of the network, such as the network of the subnet or port.
     */
    @Metadata(label = "subnet port", description = "The ID of the network, such as the network of the subnet or port.",
              javaType = "String")
    public static final String NETWORK_ID = "CamelOpenstackNeutronNetworkId";

    //network
    /**
     * The administrative state of the network: true for up, false for down.
     */
    @Metadata(label = "network", description = "The administrative state of the network: true for up, false for down.",
              javaType = "Boolean")
    public static final String ADMIN_STATE_UP = "CamelOpenstackNeutronAdminStateUp";
    /**
     * The provider network type, such as FLAT, VLAN, VXLAN or GRE.
     */
    @Metadata(label = "network", description = "The provider network type, such as FLAT, VLAN, VXLAN or GRE.",
              javaType = "org.openstack4j.model.network.NetworkType")
    public static final String NETWORK_TYPE = "CamelOpenstackNeutronNetworkType";
    /**
     * The name of the physical network of the provider network.
     */
    @Metadata(label = "network", description = "The name of the physical network of the provider network.", javaType = "String")
    public static final String PHYSICAL_NETWORK = "CamelOpenstackNeutronPhysicalNetwork";
    /**
     * The segmentation ID of the provider network, such as the VLAN ID.
     */
    @Metadata(label = "network", description = "The segmentation ID of the provider network, such as the VLAN ID.",
              javaType = "String")
    public static final String SEGMENT_ID = "CamelOpenstackNeutronSegmentId";
    /**
     * Whether the network is shared among all projects.
     */
    @Metadata(label = "network", description = "Whether the network is shared among all projects.", javaType = "Boolean")
    public static final String IS_SHARED = "CamelOpenstackNeutronIsShared";
    /**
     * Whether the network is an external network.
     */
    @Metadata(label = "network", description = "Whether the network is an external network.", javaType = "Boolean")
    public static final String IS_ROUTER_EXTERNAL = "CamelOpenstackNeutronIsRouterExternal";

    //subnet
    /**
     * Whether DHCP is enabled on the subnet.
     */
    @Metadata(label = "subnet", description = "Whether DHCP is enabled on the subnet.", javaType = "Boolean")
    public static final String ENABLE_DHCP = "CamelOpenstackNeutronEnableDhcp";
    /**
     * The gateway IP address of the subnet.
     */
    @Metadata(label = "subnet", description = "The gateway IP address of the subnet.", javaType = "String")
    public static final String GATEWAY = "CamelOpenstackNeutronGateway";
    /**
     * The IP version of the subnet: V4 or V6.
     */
    @Metadata(label = "subnet", description = "The IP version of the subnet: V4 or V6.",
              javaType = "org.openstack4j.model.network.IPVersionType")
    public static final String IP_VERSION = "CamelOpenstackNeutronIpVersion";
    /**
     * The IP range of the subnet in CIDR notation, such as 10.0.0.0/24.
     */
    @Metadata(label = "subnet", description = "The IP range of the subnet in CIDR notation, such as 10.0.0.0/24.",
              javaType = "String")
    public static final String CIDR = "CamelOpenstackNeutronCidr";
    /**
     * The allocation pool of the subnet: the start and end IP addresses to allocate from.
     */
    @Metadata(label = "subnet",
              description = "The allocation pool of the subnet: the start and end IP addresses to allocate from.",
              javaType = "org.openstack4j.openstack.networking.domain.NeutronPool")
    public static final String SUBNET_POOL = "CamelOpenstackNeutronSubnetPools";

    //port
    /**
     * The ID of the device that uses the port, such as a server.
     */
    @Metadata(label = "port", description = "The ID of the device that uses the port, such as a server.", javaType = "String")
    public static final String DEVICE_ID = "CamelOpenstackNeutronDeviceId";
    /**
     * The MAC address of the port.
     */
    @Metadata(label = "port", description = "The MAC address of the port.", javaType = "String")
    public static final String MAC_ADDRESS = "CamelOpenstackNeutronMacAddress";

    //router
    /**
     * The ID of the router.
     */
    @Metadata(label = "router", description = "The ID of the router.", javaType = "String")
    public static final String ROUTER_ID = "CamelOpenstackNeutronRouterId";
    /**
     * The ID of the subnet.
     */
    @Metadata(label = "router subnet", description = "The ID of the subnet.", javaType = "String")
    public static final String SUBNET_ID = "CamelOpenstackNeutronSubnetId";
    /**
     * The ID of the port.
     */
    @Metadata(label = "port router", description = "The ID of the port.", javaType = "String")
    public static final String PORT_ID = "CamelOpenstackNeutronPortId";
    /**
     * The type of the interface to attach to the router: SUBNET or PORT.
     */
    @Metadata(label = "router", description = "The type of the interface to attach to the router: SUBNET or PORT.",
              javaType = "org.openstack4j.model.network.AttachInterfaceType")
    public static final String ITERFACE_TYPE = "CamelOpenstackNeutronInterfaceType";

    public static final String ATTACH_INTERFACE = "attachInterface";
    public static final String DETACH_INTERFACE = "detachInterface";

    private NeutronConstants() {
    }

}
