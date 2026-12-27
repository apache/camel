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
package org.apache.camel.core.xml;

import java.util.StringJoiner;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlAttribute;
import jakarta.xml.bind.annotation.XmlRootElement;

import org.apache.camel.model.IdentifiedType;
import org.apache.camel.spi.Metadata;

/**
 * JMX configuration.
 */
@Metadata(label = "spring,configuration")
@XmlRootElement(name = "jmxAgent")
@XmlAccessorType(XmlAccessType.FIELD)
public class CamelJMXAgentDefinition extends IdentifiedType {

    @XmlAttribute
    @Metadata(description = "Disable JMX", defaultValue = "false", javaType = "java.lang.Boolean")
    private String disabled;
    @XmlAttribute
    @Metadata(description = "Only register processor if a custom id was defined for it.", defaultValue = "false",
              javaType = "java.lang.Boolean")
    private String onlyRegisterProcessorWithCustomId;
    @XmlAttribute
    @Metadata(description = "MBean server default domain name", defaultValue = "org.apache.camel")
    private String mbeanServerDefaultDomain;
    @XmlAttribute
    @Metadata(description = "MBean object domain name", defaultValue = "org.apache.camel")
    private String mbeanObjectDomainName;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether the platform mbean server should be used", defaultValue = "true",
              javaType = "java.lang.Boolean")
    private String usePlatformMBeanServer;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether to register mbeans always", defaultValue = "false",
              javaType = "java.lang.Boolean")
    private String registerAlways;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether to register mbeans when starting new routes", defaultValue = "true",
              javaType = "java.lang.Boolean")
    private String registerNewRoutes;
    @XmlAttribute
    @Metadata(description = "Level of granularity for performance statistics enabled: Extended, Default, RoutesOnly or Off",
              defaultValue = "Default",
              enums = "Extended,Default,RoutesOnly,Off")
    private String statisticsLevel;
    @XmlAttribute
    @Metadata(description = "Sets the mbeans registration level: ContextOnly, RoutesOnly or Default", defaultValue = "Default",
              enums = "ContextOnly,RoutesOnly,Default")
    private String mbeansLevel;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether Load statistics is enabled", defaultValue = "false",
              javaType = "java.lang.Boolean")
    private String loadStatisticsEnabled;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether endpoint runtime statistics is enabled (the usage of each "
                            + "incoming and outgoing endpoint). This is always enabled when the statistics level is "
                            + "Extended.",
              defaultValue = "false", javaType = "java.lang.Boolean")
    private String endpointRuntimeStatisticsEnabled;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether to include hostname in JMX MBean names.", defaultValue = "false",
              javaType = "java.lang.Boolean")
    private String includeHostName;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether to use hostname or IP Address in the service url.",
              defaultValue = "false", javaType = "java.lang.Boolean",
              deprecationNote = "Not used: Camel does not create a JMX connector of its own, so this option has no effect.")
    @Deprecated(since = "4.25")
    private String useHostIPAddress;
    @XmlAttribute
    @Metadata(description = "A flag that indicates whether to remove detected sensitive information (such as passwords) "
                            + "from MBean names and attributes.",
              defaultValue = "true", javaType = "java.lang.Boolean")
    private String mask;
    @XmlAttribute
    @Metadata(description = "Sets whether updating routes via JMX is allowed (is default disabled).", defaultValue = "false",
              javaType = "java.lang.Boolean")
    private String updateRouteEnabled;

    public String getDisabled() {
        return disabled;
    }

    public void setDisabled(String disabled) {
        this.disabled = disabled;
    }

    public String getOnlyRegisterProcessorWithCustomId() {
        return onlyRegisterProcessorWithCustomId;
    }

    public void setOnlyRegisterProcessorWithCustomId(String onlyRegisterProcessorWithCustomId) {
        this.onlyRegisterProcessorWithCustomId = onlyRegisterProcessorWithCustomId;
    }

    public String getMbeanServerDefaultDomain() {
        return mbeanServerDefaultDomain;
    }

    public void setMbeanServerDefaultDomain(String mbeanServerDefaultDomain) {
        this.mbeanServerDefaultDomain = mbeanServerDefaultDomain;
    }

    public String getMbeanObjectDomainName() {
        return mbeanObjectDomainName;
    }

    public void setMbeanObjectDomainName(String mbeanObjectDomainName) {
        this.mbeanObjectDomainName = mbeanObjectDomainName;
    }

    public String getUsePlatformMBeanServer() {
        return usePlatformMBeanServer;
    }

    public void setUsePlatformMBeanServer(String usePlatformMBeanServer) {
        this.usePlatformMBeanServer = usePlatformMBeanServer;
    }

    public String getStatisticsLevel() {
        return statisticsLevel;
    }

    public void setStatisticsLevel(String statisticsLevel) {
        this.statisticsLevel = statisticsLevel;
    }

    public String getMbeansLevel() {
        return mbeansLevel;
    }

    public void setMbeansLevel(String mbeansLevel) {
        this.mbeansLevel = mbeansLevel;
    }

    public String getRegisterAlways() {
        return registerAlways;
    }

    public void setRegisterAlways(String registerAlways) {
        this.registerAlways = registerAlways;
    }

    public String getRegisterNewRoutes() {
        return registerNewRoutes;
    }

    public void setRegisterNewRoutes(String registerNewRoutes) {
        this.registerNewRoutes = registerNewRoutes;
    }

    public String getLoadStatisticsEnabled() {
        return loadStatisticsEnabled;
    }

    public void setLoadStatisticsEnabled(String loadStatisticsEnabled) {
        this.loadStatisticsEnabled = loadStatisticsEnabled;
    }

    public String getEndpointRuntimeStatisticsEnabled() {
        return endpointRuntimeStatisticsEnabled;
    }

    public void setEndpointRuntimeStatisticsEnabled(String endpointRuntimeStatisticsEnabled) {
        this.endpointRuntimeStatisticsEnabled = endpointRuntimeStatisticsEnabled;
    }

    public String getIncludeHostName() {
        return includeHostName;
    }

    public void setIncludeHostName(String includeHostName) {
        this.includeHostName = includeHostName;
    }

    public String getMask() {
        return mask;
    }

    public void setMask(String mask) {
        this.mask = mask;
    }

    @Deprecated(since = "4.25")
    public String getUseHostIPAddress() {
        return useHostIPAddress;
    }

    /**
     * A flag that indicates whether to use hostname or IP Address in the service url.
     *
     * @deprecated not used: Camel does not create a JMX connector of its own, so this option has no effect.
     */
    @Deprecated(since = "4.25")
    public void setUseHostIPAddress(String useHostIPAddress) {
        this.useHostIPAddress = useHostIPAddress;
    }

    public String getUpdateRouteEnabled() {
        return updateRouteEnabled;
    }

    public void setUpdateRouteEnabled(String updateRouteEnabled) {
        this.updateRouteEnabled = updateRouteEnabled;
    }

    @Override
    public String toString() {
        StringJoiner buffer = new StringJoiner(", ", "CamelJMXAgent[", "]");
        if (disabled != null) {
            buffer.add("disabled=" + disabled);
        }
        if (usePlatformMBeanServer != null) {
            buffer.add("usePlatformMBeanServer=" + usePlatformMBeanServer);
        }
        if (mbeanServerDefaultDomain != null) {
            buffer.add("mbeanServerDefaultDomain=" + mbeanServerDefaultDomain);
        }
        if (mbeanObjectDomainName != null) {
            buffer.add("mbeanObjectDomainName=" + mbeanObjectDomainName);
        }
        if (statisticsLevel != null) {
            buffer.add("statisticsLevel=" + statisticsLevel);
        }
        if (loadStatisticsEnabled != null) {
            buffer.add("loadStatisticsEnabled=" + loadStatisticsEnabled);
        }
        if (endpointRuntimeStatisticsEnabled != null) {
            buffer.add("endpointRuntimeStatisticsEnabled=" + endpointRuntimeStatisticsEnabled);
        }
        if (onlyRegisterProcessorWithCustomId != null) {
            buffer.add("onlyRegisterProcessorWithCustomId=" + onlyRegisterProcessorWithCustomId);
        }
        if (registerAlways != null) {
            buffer.add("registerAlways=" + registerAlways);
        }
        if (registerNewRoutes != null) {
            buffer.add("registerNewRoutes=" + registerNewRoutes);
        }
        if (includeHostName != null) {
            buffer.add("includeHostName=" + includeHostName);
        }
        if (useHostIPAddress != null) {
            buffer.add("useHostIPAddress=" + useHostIPAddress);
        }
        if (mask != null) {
            buffer.add("mask=" + mask);
        }
        if (updateRouteEnabled != null) {
            buffer.add("updateRouteEnabled=" + updateRouteEnabled);
        }
        return buffer.toString();
    }

}
