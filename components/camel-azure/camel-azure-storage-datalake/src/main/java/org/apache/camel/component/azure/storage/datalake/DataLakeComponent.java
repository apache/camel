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
package org.apache.camel.component.azure.storage.datalake;

import java.util.Map;

import org.apache.camel.CamelContext;
import org.apache.camel.Endpoint;
import org.apache.camel.component.azure.common.CredentialType;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.Component;
import org.apache.camel.support.HealthCheckComponent;
import org.apache.camel.util.ObjectHelper;

@Component("azure-storage-datalake")
public class DataLakeComponent extends HealthCheckComponent {

    @Metadata(description = "The configuration that each endpoint of this component starts from, before the options of"
                            + " the endpoint are applied.")
    private DataLakeConfiguration configuration = new DataLakeConfiguration();

    public DataLakeComponent() {
    }

    public DataLakeComponent(final CamelContext camelContext) {
        super(camelContext);
    }

    @Override
    protected Endpoint createEndpoint(String uri, String remaining, Map<String, Object> parameters) throws Exception {

        if (remaining == null || remaining.isBlank()) {
            throw new IllegalArgumentException("At least the account name must be specified");
        }

        final DataLakeConfiguration configuration;
        if (this.configuration != null) {
            configuration = this.configuration.copy();
        } else {
            configuration = new DataLakeConfiguration();
        }

        // accountName/fileSystemName, a trailing slash is ignored but extra path segments are not supported
        final String[] details = remaining.split("/", 3);
        if (details.length > 2 && !stripSlashes(details[2]).isEmpty()) {
            throw new IllegalArgumentException(
                    "The URI path must be accountName/fileSystemName; extra path segments [" + stripSlashes(details[2])
                                               + "] are not supported, set the directory and file name with the"
                                               + " directoryName and fileName options");
        }

        configuration.setAccountName(details[0]);

        if (details.length > 1 && !details[1].isEmpty()) {
            configuration.setFileSystemName(details[1]);
        }

        final DataLakeEndpoint endpoint = new DataLakeEndpoint(uri, this, configuration);
        setProperties(endpoint, parameters);

        if (ObjectHelper.isEmpty(configuration.getServiceClient())) {
            // ensure we use default credential type if not configured
            if (configuration.getSharedKeyCredential() == null && configuration.getSasCredential() == null
                    && configuration.getClientSecretCredential() == null) {
                if (configuration.getCredentialType() == null) {
                    configuration.setCredentialType(CredentialType.CLIENT_SECRET);
                }
            } else {
                if (configuration.getCredentialType() == null) {
                    if (configuration.getSharedKeyCredential() != null) {
                        configuration.setCredentialType(CredentialType.SHARED_KEY_CREDENTIAL);
                    } else if (configuration.getSasCredential() != null) {
                        configuration.setCredentialType(CredentialType.AZURE_SAS);
                    } else if (configuration.getClientSecretCredential() != null) {
                        configuration.setCredentialType(CredentialType.CLIENT_SECRET);
                    }
                }
            }
        }

        return endpoint;
    }

    private static String stripSlashes(String segments) {
        int end = segments.length();
        while (end > 0 && segments.charAt(end - 1) == '/') {
            end--;
        }
        return segments.substring(0, end);
    }

    public DataLakeConfiguration getConfiguration() {
        return configuration;
    }

    /**
     * The configuration that each endpoint of this component starts from, before the options of the endpoint are
     * applied.
     */
    public void setConfiguration(DataLakeConfiguration configuration) {
        this.configuration = configuration;
    }

}
