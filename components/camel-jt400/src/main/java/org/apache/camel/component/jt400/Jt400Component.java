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
package org.apache.camel.component.jt400;

import java.util.Map;

import com.ibm.as400.access.AS400ConnectionPool;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.EndpointHelper;
import org.apache.camel.support.HealthCheckComponent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link org.apache.camel.Component} to provide integration with IBM i objects (IBM i is the replacement for AS/400 and
 * iSeries servers).
 *
 * Current implementation supports working with data queues (*DTAQ), message queues (*MSGQ), and Program calls (*PGM)
 */
@Component("jt400")
public class Jt400Component extends HealthCheckComponent {

    /**
     * Name of the connection pool URI option.
     */
    static final String CONNECTION_POOL = "connectionPool";

    /**
     * Logging tool used by this class.
     */
    private static final Logger LOG = LoggerFactory.getLogger(Jt400Component.class);

    // lazily initialized, so no idle pool is kept when the user always provides one
    @Metadata(label = "advanced",
              description = "The AS400ConnectionPool for the connections to the IBM i system. An endpoint can use another"
                            + " pool with the connectionPool URI parameter, a reference to a bean in the registry such as"
                            + " #myPool. When not set, the component creates a default pool on first use, and closes it"
                            + " when it shuts down. A pool that is set here is not closed by the component.")
    private AS400ConnectionPool connectionPool;
    // whether the component created the connection pool (and must close it)
    private boolean createdConnectionPool;

    public Jt400Component() {
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> properties) throws Exception {
        AS400ConnectionPool connectionPool;
        if (properties.containsKey(CONNECTION_POOL)) {
            LOG.trace("AS400ConnectionPool instance specified in the URI - will look it up.");

            // We have chosen to handle the connectionPool option ourselves, so
            // we must remove it from the given parameter list (see
            // http://camel.apache.org/writing-components.html)
            String poolId = properties.remove(CONNECTION_POOL).toString();
            connectionPool
                    = EndpointHelper.resolveReferenceParameter(getCamelContext(), poolId, AS400ConnectionPool.class, true);
        } else {
            LOG.trace("No AS400ConnectionPool instance specified in the URI - one will be provided.");
            connectionPool = getConnectionPool();
        }

        String type = remaining.substring(remaining.lastIndexOf('.') + 1).toUpperCase();
        Jt400Endpoint endpoint = new Jt400Endpoint(uri, this, connectionPool);
        setProperties(endpoint, properties);
        // the user profile and the password can come from the user info and from the options, so check them now
        endpoint.getConfiguration().validateCredentials();
        endpoint.setType(Jt400Type.valueOf(type));
        return endpoint;
    }

    public AS400ConnectionPool getConnectionPool() {
        lock.lock();
        try {
            if (connectionPool == null) {
                LOG.info("Instantiating the default connection pool ...");
                connectionPool = new AS400ConnectionPool();
                createdConnectionPool = true;
            }
            return connectionPool;
        } finally {
            lock.unlock();
        }
    }

    /**
     * The AS400ConnectionPool for the connections to the IBM i system. An endpoint can use another pool with the
     * connectionPool URI parameter, a reference to a bean in the registry such as #myPool. When not set, the component
     * creates a default pool on first use, and closes it when it shuts down. A pool that is set here is not closed by
     * the component.
     */
    public void setConnectionPool(AS400ConnectionPool connectionPool) {
        this.connectionPool = connectionPool;
        this.createdConnectionPool = false;
    }

    @Override
    protected void doShutdown() throws Exception {
        super.doShutdown();
        if (connectionPool != null && createdConnectionPool) {
            LOG.info("Shutting down the default connection pool {} ...", connectionPool);
            connectionPool.close();
            connectionPool = null;
            createdConnectionPool = false;
        }
    }

}
