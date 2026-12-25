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
package org.apache.camel.component.aws2.s3vectors;

import org.apache.camel.ResolveEndpointFailedException;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AWS2S3VectorsComponentTest {

    @Test
    void bucketArnInThePathNamesTheBucket() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            AWS2S3VectorsEndpoint endpoint = context.getEndpoint(
                    "aws2-s3-vectors://arn:aws:s3vectors:us-east-1:123456789012:bucket/my-bucket"
                                                                 + "?vectorIndexName=my-index&accessKey=test&secretKey=test",
                    AWS2S3VectorsEndpoint.class);

            // the resource part of a vector bucket ARN is bucket/<name>
            assertThat(endpoint.getConfiguration().getVectorBucketName()).isEqualTo("my-bucket");
            assertThat(endpoint.getVectorBucketName()).isEqualTo("my-bucket");
        }
    }

    @Test
    void bucketNameInThePathIsSetOnTheEndpoint() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            AWS2S3VectorsEndpoint endpoint = context.getEndpoint(
                    "aws2-s3-vectors://my-bucket?accessKey=test&secretKey=test", AWS2S3VectorsEndpoint.class);

            assertThat(endpoint.getConfiguration().getVectorBucketName()).isEqualTo("my-bucket");
            assertThat(endpoint.getVectorBucketName()).isEqualTo("my-bucket");
        }
    }

    @Test
    void indexArnInThePathFails() throws Exception {
        try (DefaultCamelContext context = new DefaultCamelContext()) {
            assertThatThrownBy(() -> context.getEndpoint(
                    "aws2-s3-vectors://arn:aws:s3vectors:us-east-1:123456789012:bucket/my-bucket/index/my-index"
                                                         + "?accessKey=test&secretKey=test"))
                    .isInstanceOf(ResolveEndpointFailedException.class)
                    .hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .rootCause().hasMessageContaining("is not the ARN of a vector bucket");
        }
    }
}
