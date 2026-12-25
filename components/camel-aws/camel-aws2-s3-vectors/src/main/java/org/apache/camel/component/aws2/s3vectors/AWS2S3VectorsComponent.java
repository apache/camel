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

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.util.ObjectHelper;

@Component("aws2-s3-vectors")
public class AWS2S3VectorsComponent extends HealthCheckComponent {
    private static final String BUCKET_ARN_RESOURCE = "bucket/";

    @Metadata(description = "The component configuration")
    private AWS2S3VectorsConfiguration configuration = new AWS2S3VectorsConfiguration();

    public AWS2S3VectorsComponent() {
        this(null);
    }

    public AWS2S3VectorsComponent(CamelContext context) {
        super(context);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("Vector bucket name must be specified.");
        }
        if (remaining.startsWith("arn:")) {
            remaining = bucketNameFromArn(remaining);
        }
        final AWS2S3VectorsConfiguration configuration
                = ObjectHelper.isNotEmpty(this.configuration) ? this.configuration.copy() : new AWS2S3VectorsConfiguration();
        configuration.setVectorBucketName(remaining);
        AWS2S3VectorsEndpoint endpoint = new AWS2S3VectorsEndpoint(uri, this, configuration);
        endpoint.setVectorBucketName(remaining);
        setProperties(endpoint, parameters);
        if (Boolean.FALSE.equals(configuration.isUseDefaultCredentialsProvider())
                && Boolean.FALSE.equals(configuration.isUseProfileCredentialsProvider())
                && Boolean.FALSE.equals(configuration.isUseSessionCredentials())
                && configuration.getS3VectorsClient() == null
                && (configuration.getAccessKey() == null || configuration.getSecretKey() == null)) {
            throw new IllegalArgumentException(
                    "useDefaultCredentialsProvider is set to false, useProfileCredentialsProvider is set to false, useSessionCredentials is set to false, S3VectorsClient or accessKey and secretKey must be specified");
        }

        return endpoint;
    }

    /**
     * The name of the vector bucket of a vector bucket ARN, which has the form
     * arn:aws:s3vectors:&lt;region&gt;:&lt;account&gt;:bucket/&lt;name&gt;.
     */
    static String bucketNameFromArn(String arn) {
        String name = arn.substring(arn.lastIndexOf(':') + 1);
        if (name.startsWith(BUCKET_ARN_RESOURCE)) {
            name = name.substring(BUCKET_ARN_RESOURCE.length());
        }
        if (name.isEmpty() || name.indexOf('/') >= 0) {
            throw new IllegalArgumentException(
                    "The ARN " + arn + " is not the ARN of a vector bucket: expected arn:aws:s3vectors:<region>:<account>:"
                                               + BUCKET_ARN_RESOURCE
                                               + "<name>. Set the index with the vectorIndexName option.");
        }
        return name;
    }

    public AWS2S3VectorsConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The component configuration
     */
    public void setConfiguration(AWS2S3VectorsConfiguration configuration) {
        this.configuration = configuration;
    }
}
