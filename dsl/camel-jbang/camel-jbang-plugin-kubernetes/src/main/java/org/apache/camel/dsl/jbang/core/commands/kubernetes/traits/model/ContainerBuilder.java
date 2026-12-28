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
package org.apache.camel.dsl.jbang.core.commands.kubernetes.traits.model;

import java.util.List;

public final class ContainerBuilder {
    private Boolean enabled;
    private String image;
    private Container.ImagePullPolicy imagePullPolicy;
    private List<String> imagePullSecrets;
    private String limitCPU;
    private String limitMemory;
    private String name;
    private Long port;
    private String portName;
    private String requestCPU;
    private String requestMemory;
    private Long servicePort;
    private String servicePortName;

    private ContainerBuilder() {
    }

    public static ContainerBuilder container() {
        return new ContainerBuilder();
    }

    public ContainerBuilder withEnabled(Boolean enabled) {
        this.enabled = enabled;
        return this;
    }

    public ContainerBuilder withImage(String image) {
        this.image = image;
        return this;
    }

    public ContainerBuilder withImagePullPolicy(Container.ImagePullPolicy imagePullPolicy) {
        this.imagePullPolicy = imagePullPolicy;
        return this;
    }

    public ContainerBuilder withImagePullSecrets(List<String> imagePullSecrets) {
        this.imagePullSecrets = imagePullSecrets;
        return this;
    }

    public ContainerBuilder withLimitCPU(String limitCPU) {
        this.limitCPU = limitCPU;
        return this;
    }

    public ContainerBuilder withLimitMemory(String limitMemory) {
        this.limitMemory = limitMemory;
        return this;
    }

    public ContainerBuilder withName(String name) {
        this.name = name;
        return this;
    }

    public ContainerBuilder withPort(Long port) {
        this.port = port;
        return this;
    }

    public ContainerBuilder withPortName(String portName) {
        this.portName = portName;
        return this;
    }

    public ContainerBuilder withRequestCPU(String requestCPU) {
        this.requestCPU = requestCPU;
        return this;
    }

    public ContainerBuilder withRequestMemory(String requestMemory) {
        this.requestMemory = requestMemory;
        return this;
    }

    public ContainerBuilder withServicePort(Long servicePort) {
        this.servicePort = servicePort;
        return this;
    }

    public ContainerBuilder withServicePortName(String servicePortName) {
        this.servicePortName = servicePortName;
        return this;
    }

    public Container build() {
        Container container = new Container();
        container.setEnabled(enabled);
        container.setImage(image);
        container.setImagePullPolicy(imagePullPolicy);
        container.setImagePullSecrets(imagePullSecrets);
        container.setLimitCPU(limitCPU);
        container.setLimitMemory(limitMemory);
        container.setName(name);
        container.setPort(port);
        container.setPortName(portName);
        container.setRequestCPU(requestCPU);
        container.setRequestMemory(requestMemory);
        container.setServicePort(servicePort);
        container.setServicePortName(servicePortName);
        return container;
    }
}
