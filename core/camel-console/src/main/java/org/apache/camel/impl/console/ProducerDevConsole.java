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
package org.apache.camel.impl.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.management.MBeanServer;
import javax.management.ObjectName;

import org.apache.camel.CamelContext;
import org.apache.camel.api.management.mbean.ManagedProducerMBean;
import org.apache.camel.spi.ManagementAgent;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.DevConsole;
import org.apache.camel.support.console.AbstractDevConsole;
import org.apache.camel.util.json.JsonRecordSupport;

@DevConsole(name = "producer", displayName = "Producers",
            description = "Lists the producers registered in JMX, with their endpoint URI, state, class, route and step")
public class ProducerDevConsole extends AbstractDevConsole {

    public record ProducerEntry(
            @Metadata(description = "The endpoint URI") String uri,
            @Metadata(description = "The state of the producer, such as Started or Stopped") String state,
            @Metadata(description = "The simple class name of the producer") String clazz,
            @Metadata(description = "Whether the endpoint is remote") boolean remote,
            @Metadata(description = "Whether the producer is a singleton") boolean singleton,
            @Metadata(description = "The route ID (only present when known)") String routeId,
            @Metadata(description = "The step ID (only present when known)") String stepId) {
    }

    public record Response(@Metadata(description = "The producers") List<ProducerEntry> producers) {
    }

    public ProducerDevConsole() {
        super("camel", "producer", "Producers",
              "Lists the producers registered in JMX, with their endpoint URI, state, class, route and step");
    }

    @Override
    protected String doCallText(Map<String, Object> options) {
        StringBuilder sb = new StringBuilder();

        // there is no management agent when JMX is disabled or camel-management is absent
        ManagementAgent agent = getCamelContext().getManagementStrategy().getManagementAgent();
        MBeanServer mbeanServer = agent != null ? agent.getMBeanServer() : null;
        if (mbeanServer != null) {
            try {
                String jmxDomain
                        = getCamelContext().getManagementStrategy().getManagementAgent().getMBeanObjectDomainName();
                String prefix
                        = getCamelContext().getManagementStrategy().getManagementAgent().getIncludeHostName() ? "*/" : "";
                ObjectName query = ObjectName.getInstance(
                        jmxDomain + ":context=" + prefix + getCamelContext().getManagementName() + ",type=producers,*");
                Set<ObjectName> set = mbeanServer.queryNames(query, null);
                if (set != null && !set.isEmpty()) {
                    for (ObjectName on : set) {
                        ManagedProducerMBean mp = getManagedProducer(getCamelContext(), on);
                        if (!sb.isEmpty()) {
                            sb.append("\n");
                        }
                        sb.append(String.format("%n    Uri: %s", mp.getEndpointUri()));
                        sb.append(String.format("%n    State: %s", mp.getState()));
                        sb.append(String.format("%n    Class: %s", mp.getServiceType()));
                        sb.append(String.format("%n    Remote: %b", mp.isRemoteEndpoint()));
                        sb.append(String.format("%n    Singleton: %b", mp.isSingleton()));
                        if (mp.getRouteId() != null) {
                            sb.append(String.format("%n    Route Id: %s", mp.getRouteId()));
                        }
                        if (mp.getStepId() != null) {
                            sb.append(String.format("%n    Step Id: %s", mp.getStepId()));
                        }
                    }
                }
            } catch (Exception e) {
                // ignore
            }
        }
        return sb.toString();
    }

    @Override
    protected Map<String, Object> doCallJson(Map<String, Object> options) {
        final List<ProducerEntry> list = new ArrayList<>();

        // there is no management agent when JMX is disabled or camel-management is absent
        ManagementAgent agent = getCamelContext().getManagementStrategy().getManagementAgent();
        MBeanServer mbeanServer = agent != null ? agent.getMBeanServer() : null;
        if (mbeanServer != null) {
            try {
                String jmxDomain
                        = getCamelContext().getManagementStrategy().getManagementAgent().getMBeanObjectDomainName();
                String prefix
                        = getCamelContext().getManagementStrategy().getManagementAgent().getIncludeHostName() ? "*/" : "";
                ObjectName query = ObjectName.getInstance(
                        jmxDomain + ":context=" + prefix + getCamelContext().getManagementName() + ",type=producers,*");
                Set<ObjectName> set = mbeanServer.queryNames(query, null);
                if (set != null && !set.isEmpty()) {
                    for (ObjectName on : set) {
                        ManagedProducerMBean mp = getManagedProducer(getCamelContext(), on);
                        list.add(new ProducerEntry(
                                mp.getEndpointUri(), mp.getState(), mp.getServiceType(), mp.isRemoteEndpoint(),
                                mp.isSingleton(), mp.getRouteId(), mp.getStepId()));
                    }
                }
            } catch (Exception e) {
                // ignore
            }
        }

        Response response = new Response(list);
        return JsonRecordSupport.toJsonObject(response);
    }

    private static ManagedProducerMBean getManagedProducer(CamelContext camelContext, ObjectName on) {
        return camelContext.getManagementStrategy().getManagementAgent().newProxyClient(on, ManagedProducerMBean.class);
    }

}
