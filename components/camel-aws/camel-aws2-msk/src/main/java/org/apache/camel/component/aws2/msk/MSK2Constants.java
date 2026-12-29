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
package org.apache.camel.component.aws2.msk;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS MSK module SDK v2
 */
public interface MSK2Constants {
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.msk.MSK2Operations")
    String OPERATION = "CamelAwsMSKOperation";
    /**
     * A prefix of the cluster names for listClusters: Amazon MSK lists only the clusters whose names start with it.
     * When not set, listClusters lists all clusters.
     */
    @Metadata(description = "A prefix of the cluster names for listClusters: Amazon MSK lists only the clusters whose names start with it. When not set, listClusters lists all clusters.",
              javaType = "String")
    String CLUSTERS_FILTER = "CamelAwsMSKClusterFilter";
    /**
     * The name of the cluster that createCluster creates, which createCluster requires. Amazon MSK accepts a name of 1
     * to 64 characters.
     */
    @Metadata(description = "The name of the cluster that createCluster creates, which createCluster requires. Amazon MSK accepts a name of 1 to 64 characters.",
              javaType = "String")
    String CLUSTER_NAME = "CamelAwsMSKClusterName";
    /**
     * The Amazon Resource Name (ARN) of the cluster that deleteCluster and describeCluster act on, which they require.
     * createCluster and describeCluster set it to the ARN of the cluster.
     */
    @Metadata(description = "The Amazon Resource Name (ARN) of the cluster that deleteCluster and describeCluster act on, which they require. createCluster and describeCluster set it to the ARN of the cluster.",
              javaType = "String")
    String CLUSTER_ARN = "CamelAwsMSKClusterArn";
    /**
     * The version of Apache Kafka of the cluster that createCluster creates, such as 3.6.0, which must be a version
     * that Amazon MSK supports. createCluster requires it.
     */
    @Metadata(description = "The version of Apache Kafka of the cluster that createCluster creates, such as 3.6.0, which must be a version that Amazon MSK supports. createCluster requires it.",
              javaType = "String")
    String CLUSTER_KAFKA_VERSION = "CamelAwsMSKClusterKafkaVersion";
    /**
     * The number of broker nodes of the cluster that createCluster creates, which createCluster requires. Amazon MSK
     * requires a multiple of the number of client subnets of the CamelAwsMSKBrokerNodesGroupInfo header, as it spreads
     * the brokers evenly over them.
     */
    @Metadata(description = "The number of broker nodes of the cluster that createCluster creates, which createCluster requires. Amazon MSK requires a multiple of the number of client subnets of the CamelAwsMSKBrokerNodesGroupInfo header, as it spreads the brokers evenly over them.",
              javaType = "Integer")
    String BROKER_NODES_NUMBER = "CamelAwsMSKBrokerNodesNumber";
    /**
     * The setup of the broker nodes of the cluster that createCluster creates, as a BrokerNodeGroupInfo of the AWS SDK
     * with the instance type, the client subnets and optionally the security groups and the storage. createCluster
     * requires it.
     */
    @Metadata(description = "The setup of the broker nodes of the cluster that createCluster creates, as a BrokerNodeGroupInfo of the AWS SDK with the instance type, the client subnets and optionally the security groups and the storage. createCluster requires it.",
              javaType = "software.amazon.awssdk.services.kafka.model.BrokerNodeGroupInfo")
    String BROKER_NODES_GROUP_INFO = "CamelAwsMSKBrokerNodesGroupInfo";

    // Pagination constants
    /**
     * The token of a page of listClusters. listClusters reads it to return that page instead of the first one, and sets
     * it to the token of the next page, which has no value on the last page.
     */
    @Metadata(label = "listClusters",
              description = "The token of a page of listClusters. listClusters reads it to return that page instead of the first one, and sets it to the token of the next page, which has no value on the last page.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsMSKNextToken";
    /**
     * The maximum number of clusters in one page of listClusters. When not set, Amazon MSK returns up to 100 clusters
     * per page.
     */
    @Metadata(label = "listClusters",
              description = "The maximum number of clusters in one page of listClusters. When not set, Amazon MSK returns up to 100 clusters per page.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsMSKMaxResults";
    /**
     * Whether listClusters has more clusters after the returned page, that is whether the CamelAwsMSKNextToken header
     * has a value.
     */
    @Metadata(label = "listClusters",
              description = "Whether listClusters has more clusters after the returned page, that is whether the CamelAwsMSKNextToken header has a value.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsMSKIsTruncated";

    // Response metadata
    /**
     * The state of the cluster that createCluster created or describeCluster described, such as CREATING, ACTIVE,
     * UPDATING, DELETING or FAILED.
     */
    @Metadata(label = "createCluster describeCluster",
              description = "The state of the cluster that createCluster created or describeCluster described, such as CREATING, ACTIVE, UPDATING, DELETING or FAILED.",
              javaType = "String")
    String CLUSTER_STATE = "CamelAwsMSKClusterState";
}
