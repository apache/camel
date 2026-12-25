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
package org.apache.camel.component.drill;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.drill.util.StringUtils;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.EndpointServiceLocation;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultPollingEndpoint;
import org.springframework.jdbc.core.ColumnMapRowMapper;
import org.springframework.jdbc.core.RowMapperResultSetExtractor;

/**
 * Perform queries against an Apache Drill cluster.
 */
@UriEndpoint(firstVersion = "2.19.0", scheme = "drill", title = "Drill", syntax = "drill:host", producerOnly = true,
             category = { Category.DATABASE, Category.BIGDATA }, headersClass = DrillConstants.class)
@BodyTypes(producerIn = @BodyType(value = Carrier.ANY,
                                  description = "The body is not read: the query comes from the CamelDrillQuery header,"
                                                + " and a query in the body without that header fails"),
           producerOut = @BodyType(value = Carrier.LIST,
                                   javaType = "java.util.List<java.util.Map<String, Object>>",
                                   description = "The rows of the query: a List of Maps of the column names (case"
                                                 + " insensitive) and their values, an empty List for no rows. A statement"
                                                 + " such as CREATE TABLE AS, DROP or ALTER SESSION gives the one row Drill"
                                                 + " answers with, such as ok and summary"))
public class DrillEndpoint extends DefaultPollingEndpoint implements EndpointServiceLocation {

    private static final String LOCAL = "local";
    private static final String DEFAULT_ZK_ROOT = "drill";
    private static final String DEFAULT_CLUSTER_ID = "drillbits1";

    @UriPath(description = "The host name or IP address of the ZooKeeper server of the Drill cluster in ZK mode, or of"
                           + " the Drillbit in DRILLBIT mode. In ZK mode, local (JDBC URL jdbc:drill:zk=local) makes the"
                           + " Drill JDBC driver start an embedded Drillbit, which needs the Drill server libraries on"
                           + " the classpath; port, directory and clusterId are then not used.")
    @Metadata(required = true)
    private String host;
    @UriParam(description = "The port of the ZooKeeper server in ZK mode, or of the Drillbit in DRILLBIT mode. The default"
                            + " 2181 is the ZooKeeper client port: in DRILLBIT mode set the user port of the Drillbit"
                            + " instead, 31010 by default in Drill.")
    @Metadata(required = false, defaultValue = "2181")
    private Integer port = 2181;
    @UriParam(description = "The root directory of Drill in ZooKeeper (drill.exec.zk.root in Drill, drill by default),"
                            + " which goes in the JDBC URL as zk=host:port/directory/clusterId. When only clusterId is"
                            + " set, directory is drill. When neither is set, the Drill JDBC driver uses its own"
                            + " configuration. Only used in ZK mode.",
              defaultValue = "")
    private String directory = "";
    @UriParam(description = "The cluster id of the Drillbits in ZooKeeper (drill.exec.cluster-id in Drill, drillbits1 by"
                            + " default), which goes in the JDBC URL after directory. When only directory is set,"
                            + " clusterId is drillbits1. When neither is set, the Drill JDBC driver uses its own"
                            + " configuration. Only used in ZK mode.",
              defaultValue = "")
    private String clusterId = "";
    @UriParam(description = "How the Drill JDBC driver reaches the cluster. ZK looks up the Drillbits registered in"
                            + " ZooKeeper at host and port (JDBC URL jdbc:drill:zk=host:port/directory/clusterId)."
                            + " DRILLBIT connects directly to the Drillbit at host and port"
                            + " (jdbc:drill:drillbit=host:port), and ignores directory and clusterId.",
              defaultValue = "ZK", enums = "ZK,DRILLBIT")
    private DrillConnectionMode mode = DrillConnectionMode.ZK;

    /**
     * creates a drill endpoint
     *
     * @param uri       the endpoint uri
     * @param component the component
     */
    public DrillEndpoint(String uri, DrillComponent component) {
        super(uri, component);
    }

    @Override
    public String getServiceUrl() {
        return host + ":" + port;
    }

    @Override
    public String getServiceProtocol() {
        return "jdbc";
    }

    @Override
    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("DrillConsumer is not supported!");
    }

    @Override
    public Producer createProducer() throws Exception {
        return new DrillProducer(this);
    }

    public String toJDBCUri() {
        if (mode == DrillConnectionMode.ZK && LOCAL.equals(host)) {
            // the Drill JDBC driver starts an embedded Drillbit only for exactly zk=local
            return "jdbc:drill:zk=" + LOCAL;
        }
        String url = "jdbc:drill:" + mode.name().toLowerCase(Locale.ROOT) + "=" + host + ":" + port;
        if (mode == DrillConnectionMode.ZK) {
            boolean hasDirectory = StringUtils.isNotBlank(directory);
            boolean hasClusterId = StringUtils.isNotBlank(clusterId);
            if (hasDirectory || hasClusterId) {
                // the Drill JDBC driver reads zk=host:port/root/clusterId only when both are present, and takes a
                // single path segment as a ZooKeeper chroot, so default the missing one to the default of Drill
                url += "/" + (hasDirectory ? directory : DEFAULT_ZK_ROOT)
                       + "/" + (hasClusterId ? clusterId : DEFAULT_CLUSTER_ID);
            }
        }

        return url;
    }

    public List<?> queryForList(ResultSet rs) throws SQLException {
        ColumnMapRowMapper rowMapper = new ColumnMapRowMapper();
        RowMapperResultSetExtractor<Map<String, Object>> mapper = new RowMapperResultSetExtractor<>(rowMapper);
        return mapper.extractData(rs);
    }

    public String getHost() {
        return host;
    }

    /**
     * The host name or IP address of the ZooKeeper server of the Drill cluster in ZK mode, or of the Drillbit in
     * DRILLBIT mode. In ZK mode, local (JDBC URL jdbc:drill:zk=local) makes the Drill JDBC driver start an embedded
     * Drillbit, which needs the Drill server libraries on the classpath; port, directory and clusterId are then not
     * used.
     */
    public void setHost(String host) {
        this.host = host;
    }

    public Integer getPort() {
        return port;
    }

    /**
     * The port of the ZooKeeper server in ZK mode, or of the Drillbit in DRILLBIT mode. The default 2181 is the
     * ZooKeeper client port: in DRILLBIT mode set the user port of the Drillbit instead, 31010 by default in Drill.
     */
    public void setPort(Integer port) {
        this.port = port;
    }

    public String getDirectory() {
        return directory;
    }

    /**
     * The root directory of Drill in ZooKeeper (drill.exec.zk.root in Drill, drill by default), which goes in the JDBC
     * URL as zk=host:port/directory/clusterId. When only clusterId is set, directory is drill. When neither is set, the
     * Drill JDBC driver uses its own configuration. Only used in ZK mode.
     */
    public void setDirectory(String directory) {
        this.directory = directory;
    }

    public String getClusterId() {
        return clusterId;
    }

    /**
     * The cluster id of the Drillbits in ZooKeeper (drill.exec.cluster-id in Drill, drillbits1 by default), which goes
     * in the JDBC URL after directory. When only directory is set, clusterId is drillbits1. When neither is set, the
     * Drill JDBC driver uses its own configuration. Only used in ZK mode.
     */
    public void setClusterId(String clusterId) {
        this.clusterId = clusterId;
    }

    public DrillConnectionMode getMode() {
        return mode;
    }

    /**
     * How the Drill JDBC driver reaches the cluster. ZK looks up the Drillbits registered in ZooKeeper at host and port
     * (JDBC URL jdbc:drill:zk=host:port/directory/clusterId). DRILLBIT connects directly to the Drillbit at host and
     * port (jdbc:drill:drillbit=host:port), and ignores directory and clusterId.
     */
    public void setMode(DrillConnectionMode mode) {
        this.mode = mode;
    }

}
