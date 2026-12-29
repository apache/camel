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
package org.apache.camel.component.aws2.eks;

import org.apache.camel.spi.Metadata;

/**
 * Constants used in Camel AWS EKS module SDK v2
 */
public interface EKS2Constants {
    /**
     * The operation that the producer performs. It replaces the operation option.
     */
    @Metadata(description = "The operation that the producer performs. It replaces the operation option.",
              javaType = "org.apache.camel.component.aws2.eks.EKS2Operations")
    String OPERATION = "CamelAwsEKSOperation";
    /**
     * The maximum number of clusters that listClusters returns in one page, from 1 to 100. If not set, Amazon EKS
     * returns up to 100.
     */
    @Metadata(description = "The maximum number of clusters that listClusters returns in one page, from 1 to 100. If not"
                            + " set, Amazon EKS returns up to 100.",
              javaType = "Integer")
    String MAX_RESULTS = "CamelAwsEKSMaxResults";
    /**
     * The name of the cluster. describeCluster and deleteCluster require it, and createCluster takes it as the name of
     * the new cluster, which must be unique in the region and the AWS account.
     */
    @Metadata(description = "The name of the cluster. describeCluster and deleteCluster require it, and createCluster takes it"
                            + " as the name of the new cluster, which must be unique in the region and the AWS account.",
              javaType = "String")
    String CLUSTER_NAME = "CamelAwsEKSClusterName";
    /**
     * The ARN of the IAM role that gives the Kubernetes control plane of the new cluster permission to call AWS API
     * operations on your behalf (the cluster service role). Only createCluster uses it.
     */
    @Metadata(description = "The ARN of the IAM role that gives the Kubernetes control plane of the new cluster permission to"
                            + " call AWS API operations on your behalf (the cluster service role). Only createCluster uses"
                            + " it.",
              javaType = "String")
    String ROLE_ARN = "CamelAwsEKSRoleARN";
    /**
     * The VPC configuration of the control plane of the new cluster, such as its subnets (at least two) and security
     * groups. Only createCluster uses it. A value of another type than VpcConfigRequest fails.
     */
    @Metadata(description = "The VPC configuration of the control plane of the new cluster, such as its subnets (at least"
                            + " two) and security groups. Only createCluster uses it. A value of another type than"
                            + " VpcConfigRequest fails.",
              javaType = "software.amazon.awssdk.services.eks.model.VpcConfigRequest")
    String VPC_CONFIG = "CamelAwsEKSVPCConfig";

    // Pagination constants
    /**
     * The token of the next page of listClusters. The producer reads it to request that page, and sets it from the
     * response, or to null on the last page.
     */
    @Metadata(label = "listClusters",
              description = "The token of the next page of listClusters. The producer reads it to request that page, and"
                            + " sets it from the response, or to null on the last page.",
              javaType = "String")
    String NEXT_TOKEN = "CamelAwsEKSNextToken";
    /**
     * Whether more clusters follow the ones that listClusters returned, that is whether the response has a next token.
     * The producer sets it.
     */
    @Metadata(label = "listClusters",
              description = "Whether more clusters follow the ones that listClusters returned, that is whether the response"
                            + " has a next token. The producer sets it.",
              javaType = "Boolean")
    String IS_TRUNCATED = "CamelAwsEKSIsTruncated";

    // Response metadata
    /**
     * The ARN of the cluster that the operation created, described or deleted. The producer sets it.
     */
    @Metadata(label = "createCluster describeCluster deleteCluster",
              description = "The ARN of the cluster that the operation created, described or deleted. The producer sets it.",
              javaType = "String")
    String CLUSTER_ARN = "CamelAwsEKSClusterArn";
}
