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
package org.apache.camel.dsl.jbang.core.commands.kubernetes;

import org.apache.camel.dsl.jbang.run.export.ExportRequest;

/**
 * What to export as a Maven project with a Kubernetes deployment manifest: the options of {@code camel export}, and the
 * options of {@code camel kubernetes export}, as public fields.
 * <p>
 * The runtime is Quarkus when none is set.
 *
 * @since 4.25
 */
public class KubernetesExportRequest extends ExportRequest {

    /**
     * The service account used to run the application.
     */
    public String serviceAccount;

    /**
     * Runtime configurations from a ConfigMap or a Secret ({@code [configmap|secret]:name[/key]}).
     */
    public String[] configs;

    /**
     * Runtime resources from a ConfigMap or a Secret ({@code [configmap|secret]:name[/key][@path]}).
     */
    public String[] resources;

    /**
     * Environment variables of the integration container ({@code MY_VAR=my-value}).
     */
    public String[] envVars;

    /**
     * Volumes to mount into the integration container ({@code pvcname:/container/path}).
     */
    public String[] volumes;

    /**
     * Services that the integration binds to ({@code [[apigroup/]version:]kind:[namespace/]name}).
     */
    public String[] connects;

    /**
     * Annotations of the integration ({@code my.company=hello}).
     */
    public String[] annotations;

    /**
     * Labels of the integration ({@code my.company=hello}).
     */
    public String[] labels;

    /**
     * Trait configurations of the integration ({@code trait.name.config=hello}).
     */
    public String[] traits;

    /**
     * The image name to be built.
     */
    public String image;

    /**
     * The image registry to hold the container image of the application.
     */
    public String imageRegistry;

    /**
     * The image registry group used to push images to.
     */
    public String imageGroup;

    /**
     * The image builder used to build the container image (docker, jib, s2i).
     */
    public String imageBuilder = "jib";

    /**
     * Whether to push the container image to the image registry.
     */
    public boolean imagePush = true;

    /**
     * The target platforms of the image ({@code linux/amd64}).
     */
    public String[] imagePlatforms;

    /**
     * The base image of the container image. The default is the Eclipse Temurin image of the Java version, or the
     * Tomcat image for Spring Boot WAR packaging.
     */
    public String baseImage;

    /**
     * A Docker registry mirror where to pull images from when building the container image.
     */
    public String registryMirror;

    /**
     * The target cluster type ({@link ClusterType}), such as kind, minikube or openshift.
     */
    public String clusterType;

    public KubernetesExportRequest() {
    }

    /**
     * A copy of the given request, with the options of the Kubernetes export at their defaults.
     */
    public KubernetesExportRequest(ExportRequest other) {
        super(other);
    }

    /**
     * A copy of the given request.
     */
    public KubernetesExportRequest(KubernetesExportRequest other) {
        super(other);
        this.serviceAccount = other.serviceAccount;
        this.configs = other.configs;
        this.resources = other.resources;
        this.envVars = other.envVars;
        this.volumes = other.volumes;
        this.connects = other.connects;
        this.annotations = other.annotations;
        this.labels = other.labels;
        this.traits = other.traits;
        this.image = other.image;
        this.imageRegistry = other.imageRegistry;
        this.imageGroup = other.imageGroup;
        this.imageBuilder = other.imageBuilder;
        this.imagePush = other.imagePush;
        this.imagePlatforms = other.imagePlatforms;
        this.baseImage = other.baseImage;
        this.registryMirror = other.registryMirror;
        this.clusterType = other.clusterType;
    }
}
