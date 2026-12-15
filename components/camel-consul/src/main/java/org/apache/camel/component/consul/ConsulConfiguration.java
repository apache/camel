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
package org.apache.camel.component.consul;

import org.apache.camel.RuntimeCamelException;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;
import org.kiwiproject.consul.Consul;

@UriParams
public class ConsulConfiguration extends ConsulClientConfiguration {

    @UriParam(label = "advanced",
              description = "The Consul client (org.kiwiproject.consul.Consul) to use instead of creating one. When set, the"
                            + " options that create the client (url, sslContextParameters, aclToken, userName, password,"
                            + " the timeouts and pingInstance) are not used.")
    @Metadata(autowired = true)
    private Consul consulClient;
    @UriParam(description = "The key (kv) or event name (event) that the consumer watches or that the producer acts "
                            + "on; the other APIs do not use it. In a producer, a CamelConsulKey header overrides it, "
                            + "unless the header still holds the key that a consul consumer received (the "
                            + "CamelConsulReceivedKey exchange property).")
    private String key;
    @UriParam(label = "producer",
              enums = "CHECKS,SERVICES,MEMBERS,AGENT,REGISTER,DEREGISTER,PUT,GET_VALUE,GET_VALUES,GET_KEYS,GET_SESSIONS,"
                      + "DELETE_KEY,DELETE_KEYS,LOCK,UNLOCK,LIST_DATACENTERS,LIST_NODES,LIST_SERVICES,GET_SERVICE,GET_NODE,"
                      + "NODE_CHECKS,SERVICE_CHECKS,SERVICE_INSTANCES,CREATE,DESTROY,INFO,LIST,RENEW,GET,EXECUTE,FIRE,"
                      + "DATACENTERS,NODES,LEADER,PEERS",
              description = "The default action. Can be overridden by CamelConsulAction. The actions depend on the "
                            + "API of the endpoint: agent has CHECKS, SERVICES, MEMBERS, AGENT, REGISTER and "
                            + "DEREGISTER; kv has PUT, GET_VALUE, GET_VALUES, GET_KEYS, GET_SESSIONS, DELETE_KEY, "
                            + "DELETE_KEYS, LOCK and UNLOCK; catalog has REGISTER, DEREGISTER, LIST_DATACENTERS, "
                            + "LIST_NODES, LIST_SERVICES, GET_SERVICE and GET_NODE; health has CHECKS, NODE_CHECKS, "
                            + "SERVICE_CHECKS and SERVICE_INSTANCES; session has CREATE, DESTROY, INFO, LIST and "
                            + "RENEW; preparedQuery has CREATE, GET and EXECUTE; event has FIRE and LIST; coordinates "
                            + "has DATACENTERS and NODES; status has LEADER and PEERS.")
    private String action;
    @UriParam(description = "Whether the values of the kv API are decoded to text: the kv consumer then sets the decoded"
                            + " value as the body instead of the base64 encoded value, and the GET_VALUE and GET_VALUES"
                            + " actions return a String (a List of them) instead of Value objects. In a producer, the"
                            + " CamelConsulValueAsString header overrides it.")
    private boolean valueAsString;

    public ConsulConfiguration() {
    }

    public String getAction() {
        return action;
    }

    /**
     * The default action. Can be overridden by CamelConsulAction. The actions depend on the API of the endpoint: agent
     * has CHECKS, SERVICES, MEMBERS, AGENT, REGISTER and DEREGISTER; kv has PUT, GET_VALUE, GET_VALUES, GET_KEYS,
     * GET_SESSIONS, DELETE_KEY, DELETE_KEYS, LOCK and UNLOCK; catalog has REGISTER, DEREGISTER, LIST_DATACENTERS,
     * LIST_NODES, LIST_SERVICES, GET_SERVICE and GET_NODE; health has CHECKS, NODE_CHECKS, SERVICE_CHECKS and
     * SERVICE_INSTANCES; session has CREATE, DESTROY, INFO, LIST and RENEW; preparedQuery has CREATE, GET and EXECUTE;
     * event has FIRE and LIST; coordinates has DATACENTERS and NODES; status has LEADER and PEERS.
     */
    public void setAction(String action) {
        this.action = action;
    }

    public boolean isValueAsString() {
        return valueAsString;
    }

    /**
     * Whether the values of the kv API are decoded to text: the kv consumer then sets the decoded value as the body
     * instead of the base64 encoded value, and the GET_VALUE and GET_VALUES actions return a String (a List of them)
     * instead of Value objects. In a producer, the CamelConsulValueAsString header overrides it.
     */
    public void setValueAsString(boolean valueAsString) {
        this.valueAsString = valueAsString;
    }

    public String getKey() {
        return key;
    }

    /**
     * The key (kv) or event name (event) that the consumer watches or that the producer acts on; the other APIs do not
     * use it. In a producer, a CamelConsulKey header overrides it, unless the header still holds the key that a consul
     * consumer received (the CamelConsulReceivedKey exchange property).
     */
    public void setKey(String key) {
        this.key = key;
    }

    public Consul getConsulClient() {
        return consulClient;
    }

    /**
     * The Consul client (org.kiwiproject.consul.Consul) to use instead of creating one. When set, the options that
     * create the client (url, sslContextParameters, aclToken, userName, password, the timeouts and pingInstance) are
     * not used.
     */
    public void setConsulClient(Consul consulClient) {
        this.consulClient = consulClient;
    }

    // ****************************************
    // Copy
    // ****************************************

    @Override
    public ConsulConfiguration copy() {
        try {
            return (ConsulConfiguration) super.clone();
        } catch (CloneNotSupportedException e) {
            throw new RuntimeCamelException(e);
        }
    }
}
