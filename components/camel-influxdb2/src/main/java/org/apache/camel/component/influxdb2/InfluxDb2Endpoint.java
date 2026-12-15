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
package org.apache.camel.component.influxdb2;

import java.util.List;

import com.influxdb.client.BucketsQuery;
import com.influxdb.client.InfluxDBClient;
import com.influxdb.client.OrganizationsQuery;
import com.influxdb.client.domain.Bucket;
import com.influxdb.client.domain.Organization;
import com.influxdb.client.domain.WritePrecision;
import com.influxdb.exceptions.NotFoundException;
import org.apache.camel.Category;
import org.apache.camel.Consumer;
import org.apache.camel.Processor;
import org.apache.camel.Producer;
import org.apache.camel.component.influxdb2.enums.Operation;
import org.apache.camel.spi.BodyType;
import org.apache.camel.spi.BodyType.Carrier;
import org.apache.camel.spi.BodyTypes;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriEndpoint;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriPath;
import org.apache.camel.support.DefaultEndpoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Write time series data to <a href="https://influxdata.com/time-series-platform/influxdb/">InfluxDB</a> 2.x.
 */
@UriEndpoint(firstVersion = "3.20.0", scheme = "influxdb2", title = "InfluxDB2",
             syntax = "influxdb2:connectionBean", category = { Category.DATABASE },
             producerOnly = true, headersClass = InfluxDb2Constants.class)
@BodyTypes(producerIn = @BodyType(value = { Carrier.POJO, Carrier.MAP },
                                  byOption = @BodyType.When(option = "operation", value = "PING", carriers = Carrier.ANY),
                                  description = "A com.influxdb.client.write.Point, or the Measurement, Record, Points,"
                                                + " Measurements or Records wrappers of the component (package"
                                                + " org.apache.camel.component.influxdb2.data), or a Map of the field names"
                                                + " and their values with the measurement name under the"
                                                + " CamelInfluxDB2MeasurementName key. Text, a List or an annotated class"
                                                + " that is not wrapped fail: wrap a line protocol String in a Record and"
                                                + " an annotated object in a Measurement. A Point without a field that has"
                                                + " a value (also from a Map or in Points) fails the exchange, as the client"
                                                + " would skip it. Ping does not read the body"),
           producerOut = @BodyType(value = Carrier.UNCHANGED,
                                   byOption = @BodyType.When(option = "operation", value = "PING", carriers = Carrier.VALUE,
                                                             javaType = "java.lang.Boolean"),
                                   description = "An insert leaves the body unchanged; ping gives a Boolean, true when the"
                                                 + " server answered"))
public class InfluxDb2Endpoint extends DefaultEndpoint {
    private static final Logger LOG = LoggerFactory.getLogger(InfluxDb2Endpoint.class);

    private InfluxDBClient influxDBClient;

    @UriPath
    @Metadata(required = true,
              description = "The name of the com.influxdb.client.InfluxDBClient bean to look up in the registry. It is not"
                            + " looked up when the component has a client, set with its influxDBClient option or"
                            + " autowired.")
    private String connectionBean;
    @UriParam
    @Metadata(description = "The name of the organization to write to. The CamelInfluxDB2Org header replaces this option"
                            + " for a write, so the option can be left out when autoCreateOrg and autoCreateBucket are false."
                            + " The autoCreateOrg and autoCreateBucket options use this organization when the endpoint"
                            + " starts: with autoCreateOrg, or with autoCreateBucket and a bucket that does not exist yet, the"
                            + " endpoint fails to start without it. Not used by the PING operation.")
    private String org;
    @UriParam
    @Metadata(description = "The name of the bucket to write to. The CamelInfluxDB2Bucket header replaces this option for a"
                            + " write, so the option can be left out when autoCreateBucket is false. The autoCreateBucket"
                            + " option uses this bucket when the endpoint starts, and the endpoint fails to start without"
                            + " it. Not used by the PING operation.")
    private String bucket;
    @UriParam(defaultValue = "default",
              description = "The name of a retention policy, which InfluxDB 1.x has and InfluxDB 2.x does not.")
    @Metadata(deprecationNote = "Never read by the component: the InfluxDB 2.x write API has no retention policy,"
                                + " retention is a property of the bucket")
    @Deprecated
    private String retentionPolicy = "default";

    @UriParam(defaultValue = "INSERT",
              description = "The operation of the producer. INSERT writes the body to the bucket. PING calls the ping"
                            + " endpoint of InfluxDB and sets the body to a Boolean: true when InfluxDB answered with"
                            + " success, false otherwise.")
    private Operation operation = Operation.INSERT;
    @UriParam(defaultValue = "true",
              description = "Whether the endpoint looks up the organization of the org option when it starts, and creates"
                            + " it when it does not exist. An organization that the CamelInfluxDB2Org header names is not"
                            + " created. Not used by the PING operation.")
    private boolean autoCreateOrg = true;

    @UriParam(defaultValue = "true",
              description = "Whether the endpoint looks up the bucket of the bucket option when it starts, and creates it in"
                            + " the organization of the org option when it does not exist. If autoCreateOrg is false and"
                            + " that organization does not exist, the endpoint fails to start. A bucket that the"
                            + " CamelInfluxDB2Bucket header names is not created. Not used by the PING operation.")
    private boolean autoCreateBucket = true;

    @UriParam(defaultValue = "ms",
              description = "The precision of the timestamps in a Measurement, Record, Measurements or Records body. It"
                            + " does not apply to a Point, a Map or a Points body, as the client writes each Point with its"
                            + " own precision (ns unless set with Point.time). The CamelInfluxDB2WritePrecision header"
                            + " replaces this option.")
    private WritePrecision writePrecision = WritePrecision.MS;
    private String orgID;

    public InfluxDb2Endpoint(String uri, InfluxDb2Component component) {
        super(uri, component);
    }

    public InfluxDb2Endpoint() {
    }

    public InfluxDBClient getInfluxDBClient() {
        return influxDBClient;
    }

    public void setInfluxDBClient(InfluxDBClient influxDBClient) {
        this.influxDBClient = influxDBClient;
    }

    public String getConnectionBean() {
        return connectionBean;
    }

    /**
     * The name of the com.influxdb.client.InfluxDBClient bean to look up in the registry. It is not looked up when the
     * component has a client, set with its influxDBClient option or autowired.
     */
    public void setConnectionBean(String connectionBean) {
        this.connectionBean = connectionBean;
    }

    public String getOrg() {
        return org;
    }

    /**
     * The name of the organization to write to. The CamelInfluxDB2Org header replaces this option for a write, so the
     * option can be left out when autoCreateOrg and autoCreateBucket are false. The autoCreateOrg and autoCreateBucket
     * options use this organization when the endpoint starts: with autoCreateOrg, or with autoCreateBucket and a bucket
     * that does not exist yet, the endpoint fails to start without it. Not used by the PING operation.
     */
    public void setOrg(String org) {
        this.org = org;
    }

    public String getBucket() {
        return bucket;
    }

    /**
     * The name of the bucket to write to. The CamelInfluxDB2Bucket header replaces this option for a write, so the
     * option can be left out when autoCreateBucket is false. The autoCreateBucket option uses this bucket when the
     * endpoint starts, and the endpoint fails to start without it. Not used by the PING operation.
     */
    public void setBucket(String bucket) {
        this.bucket = bucket;
    }

    /**
     * @deprecated Never read by the component: the InfluxDB 2.x write API has no retention policy, retention is a
     *             property of the bucket
     */
    @Deprecated
    public String getRetentionPolicy() {
        return retentionPolicy;
    }

    /**
     * The name of a retention policy, which InfluxDB 1.x has and InfluxDB 2.x does not.
     *
     * @deprecated Never read by the component: the InfluxDB 2.x write API has no retention policy, retention is a
     *             property of the bucket
     */
    @Deprecated
    public void setRetentionPolicy(String retentionPolicy) {
        this.retentionPolicy = retentionPolicy;
    }

    public Operation getOperation() {
        return operation;
    }

    /**
     * The operation of the producer. INSERT writes the body to the bucket. PING calls the ping endpoint of InfluxDB and
     * sets the body to a Boolean: true when InfluxDB answered with success, false otherwise.
     */
    public void setOperation(Operation operation) {
        this.operation = operation;
    }

    public boolean isAutoCreateOrg() {
        return autoCreateOrg;
    }

    /**
     * Whether the endpoint looks up the organization of the org option when it starts, and creates it when it does not
     * exist. An organization that the CamelInfluxDB2Org header names is not created. Not used by the PING operation.
     */
    public void setAutoCreateOrg(boolean autoCreateOrg) {
        this.autoCreateOrg = autoCreateOrg;
    }

    public boolean isAutoCreateBucket() {
        return autoCreateBucket;
    }

    /**
     * Whether the endpoint looks up the bucket of the bucket option when it starts, and creates it in the organization
     * of the org option when it does not exist. If autoCreateOrg is false and that organization does not exist, the
     * endpoint fails to start. A bucket that the CamelInfluxDB2Bucket header names is not created. Not used by the PING
     * operation.
     */
    public void setAutoCreateBucket(boolean autoCreateBucket) {
        this.autoCreateBucket = autoCreateBucket;
    }

    public String getOrgID() {
        return orgID;
    }

    public void setOrgID(String orgID) {
        this.orgID = orgID;
    }

    public WritePrecision getWritePrecision() {
        return writePrecision;
    }

    /**
     * The precision of the timestamps in a Measurement, Record, Measurements or Records body. It does not apply to a
     * Point, a Map or a Points body, as the client writes each Point with its own precision (ns unless set with
     * Point.time). The CamelInfluxDB2WritePrecision header replaces this option.
     */
    public void setWritePrecision(WritePrecision writePrecision) {
        this.writePrecision = writePrecision;
    }

    public Producer createProducer() throws Exception {
        return new InfluxDb2Producer(this);
    }

    public Consumer createConsumer(Processor processor) throws Exception {
        throw new UnsupportedOperationException("You cannot receive messages from this endpoint");
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();
        // InfluxDB is called at startup only to create the organization or the bucket when it is missing. A write names
        // the organization and the bucket, so an endpoint that creates neither does not need the server to start.
        if (operation == Operation.PING) {
            // a ping uses neither the organization nor the bucket
            return;
        }
        if (autoCreateOrg) {
            ensureOrgExists();
        }
        if (autoCreateBucket) {
            ensureBucketExists();
        }
    }

    private void ensureOrgExists() {
        Organization organization = findOrganization();
        if (organization == null) {
            LOG.debug("Organization {} doesn't exist. Creating it...", org);
            organization = getInfluxDBClient().getOrganizationsApi().createOrganization(org);
        }
        if (organization != null) {
            setOrgID(organization.getId());
        }
    }

    private Organization findOrganization() {
        OrganizationsQuery organizationsQuery = new OrganizationsQuery();
        organizationsQuery.setOrg(org);
        try {
            List<Organization> organizations = getInfluxDBClient().getOrganizationsApi().findOrganizations(organizationsQuery);
            for (Organization organization : organizations) {
                if (organization.getName().equals(org)) {
                    return organization;
                }
            }
        } catch (NotFoundException ex) {
            // the organization does not exist
        }
        return null;
    }

    private void ensureBucketExists() {
        boolean exists = false;
        BucketsQuery bucketsQuery = new BucketsQuery();
        bucketsQuery.setOrg(org);
        bucketsQuery.setName(bucket);
        try {
            List<Bucket> buckets = getInfluxDBClient().getBucketsApi().findBuckets(bucketsQuery);
            if (buckets.stream().anyMatch(b -> b.getName().equals(bucket))) {
                exists = true;
            }
        } catch (NotFoundException ex) {
            exists = false;
        }
        if (!exists) {
            if (!autoCreateOrg) {
                // the organization was not looked up at startup: the bucket is created in it only when it exists
                Organization organization = findOrganization();
                if (organization == null) {
                    throw new CamelInfluxDb2Exception(
                            "Cannot create the bucket " + bucket + " because the organization " + org
                                                      + " does not exist and autoCreateOrg is false");
                }
                setOrgID(organization.getId());
            }
            LOG.debug("Bucket {} doesn't exist. Creating it...", bucket);
            getInfluxDBClient().getBucketsApi().createBucket(bucket, getOrgID());
        }
    }
}
