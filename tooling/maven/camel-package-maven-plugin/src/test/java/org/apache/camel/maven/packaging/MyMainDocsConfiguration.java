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
package org.apache.camel.maven.packaging;

import org.apache.camel.spi.Metadata;

/**
 * Camel Main options described in @Metadata, in the Javadoc of the setter, or both (CAMEL-28308).
 */
public class MyMainDocsConfiguration {

    @Metadata(description = "The name of the "
                            + "application.")
    private String name;
    private int port;
    @Metadata(description = "The host to connect to.")
    private String host;
    @Metadata(description = "Whether to connect.")
    private boolean enabled = true;

    public String getName() {
        return name;
    }

    /**
     * Sets the name.
     */
    public void setName(String name) {
        this.name = name;
    }

    public int getPort() {
        return port;
    }

    /**
     * The port to connect to.
     */
    public void setPort(int port) {
        this.port = port;
    }

    public String getHost() {
        return host;
    }

    public void setHost(String host) {
        this.host = host;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Sets the name.
     */
    public MyMainDocsConfiguration withName(String name) {
        this.name = name;
        return this;
    }

    /**
     * The port to connect to.
     */
    public MyMainDocsConfiguration withPort(int port) {
        this.port = port;
        return this;
    }
}
