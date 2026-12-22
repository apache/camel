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
package org.apache.camel.maven.packaging.endpoint;

import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.UriParam;
import org.apache.camel.spi.UriParams;

/**
 * Components with a setter that replaces the option of the same name of their configuration class. The generator reads
 * the class before its superclass, so the two components read the setter and the configuration in both orders.
 */
public final class SomeComponentsWithConfigurationSetter {

    private SomeComponentsWithConfigurationSetter() {
    }

    @UriParams
    public static class SomeConfiguration {

        @UriParam(description = "The ID of the secret.")
        private String secretId;
        @UriParam(description = "The region.")
        private String region;

        public void setSecretId(String secretId) {
            this.secretId = secretId;
        }

        public void setRegion(String region) {
            this.region = region;
        }
    }

    public static class SomeComponentWithConfiguration {

        @Metadata(description = "The configuration.")
        private SomeConfiguration configuration;

        public void setConfiguration(SomeConfiguration configuration) {
            this.configuration = configuration;
        }
    }

    /**
     * The setter is read before the configuration of the superclass.
     */
    public static class SomeComponentWithSetterFirst extends SomeComponentWithConfiguration {

        @Deprecated
        @Metadata(description = "The ID of the secret of the component.", deprecationNote = "It has no effect.")
        public void setSecretId(String secretId) {
            // noop
        }
    }

    public static class SomeComponentWithSetter {

        @Deprecated
        @Metadata(description = "The ID of the secret of the component.", deprecationNote = "It has no effect.")
        public void setSecretId(String secretId) {
            // noop
        }
    }

    /**
     * The configuration is read before the setter of the superclass.
     */
    public static class SomeComponentWithConfigurationFirst extends SomeComponentWithSetter {

        @Metadata(description = "The configuration.")
        private SomeConfiguration configuration;

        public void setConfiguration(SomeConfiguration configuration) {
            this.configuration = configuration;
        }
    }
}
