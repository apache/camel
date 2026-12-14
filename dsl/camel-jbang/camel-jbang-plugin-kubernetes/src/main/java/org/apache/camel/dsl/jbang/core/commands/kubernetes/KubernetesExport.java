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

import java.util.Arrays;

import org.aesh.command.CommandDefinition;
import org.aesh.command.option.Option;
import org.aesh.command.option.OptionList;
import org.apache.camel.dsl.jbang.core.commands.Export;
import org.apache.camel.dsl.jbang.core.commands.ExportOptions;

@CommandDefinition(name = "export", description = "Export as Maven project that contains a Kubernetes deployment manifest",
                   generateHelp = true)
public class KubernetesExport extends Export {

    @Option(name = "service-account", description = "The service account used to run the application.")
    protected String serviceAccount;

    @OptionList(name = "config", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Add a runtime configuration from a ConfigMap or a Secret (syntax: [configmap|secret]:name[/key], where name represents the configmap/secret name and key optionally represents the configmap/secret key to be filtered).")
    protected String[] configs;

    @OptionList(name = "resource", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Add a runtime resource from a Configmap or a Secret (syntax: [configmap|secret]:name[/key][@path], where name represents the configmap/secret name, key optionally represents the configmap/secret key to be filtered and path represents the destination path).")
    protected String[] resources;

    @OptionList(name = "env", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Set an environment variable in the integration container, for instance \"--env MY_VAR=my-value\".")
    protected String[] envVars;

    @OptionList(name = "volume", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Mount a volume into the integration container, for instance \"--volume pvcname:/container/path\".")
    protected String[] volumes;

    @OptionList(name = "connect", valueSeparator = OptionList.NO_SEPARATOR,
                description = "A Service that the integration should bind to, specified as [[apigroup/]version:]kind:[namespace/]name.")
    protected String[] connects;

    @OptionList(name = "annotation", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Add an annotation to the integration. Use name values pairs like \"--annotation my.company=hello\".")
    protected String[] annotations;

    @OptionList(name = "label", valueSeparator = OptionList.NO_SEPARATOR,
                description = "Add a label to the integration. Use name values pairs like \"--label my.company=hello\".")
    protected String[] labels;

    @OptionList(name = "trait", valueSeparator = OptionList.NO_SEPARATOR, completer = TraitCompletionCandidates.class,
                description = "Add a trait configuration to the integration. Use name values pairs like \"--trait trait.name.config=hello\"."
                              + " camel kubernetes traits lists the traits and their options.")
    protected String[] traits;

    @Option(name = "image", description = "The image name to be built.")
    protected String image;

    @Option(name = "image-registry", description = "The image registry to hold the app container image.")
    protected String imageRegistry;

    @Option(name = "image-group", description = "The image registry group used to push images to.")
    protected String imageGroup;

    @Option(name = "image-builder",
            description = "The image builder used to build the container image (e.g. docker, jib, s2i).", defaultValue = "jib")
    protected String imageBuilder = "jib";

    @Option(name = "image-push", hasValue = false,
            description = "Whether to push the container image to a given image registry.", defaultValue = "true")
    protected boolean imagePush = true;

    @OptionList(name = "image-platform", valueSeparator = OptionList.NO_SEPARATOR,
                description = "List of target platforms. Each platform is defined using os and architecture (e.g. linux/amd64).")
    protected String[] imagePlatforms;

    @Option(name = "base-image",
            description = "The base image used to build the container image. The default is mirror.gcr.io/library/eclipse-temurin:21-jdk:<java-version>, or mirror.gcr.io/library/tomcat:<tomcat-version>-jdk<java-version>-temurin for Spring Boot WAR packaging.")
    protected String baseImage;

    @Option(name = "registry-mirror",
            description = "Optional Docker registry mirror where to pull images from when building the container image.")
    protected String registryMirror;

    @Option(name = "cluster-type",
            description = "The target cluster type (${COMPLETION-CANDIDATES}). Special configurations may be applied to different cluster types such as Kind or Minikube.",
            completer = ClusterTypeCompletionCandidates.class, converter = ClusterTypeConverter.class)
    protected String clusterType;

    public KubernetesExport() {
    }

    public KubernetesExport(String[] files) {
        this.files.addAll(Arrays.asList(files));
    }

    @Override
    public Integer export() throws Exception {
        return export(new KubernetesExporter(exportContext()), toRequest());
    }

    /**
     * Exports as camel kubernetes export does: the system properties of the CLI are set on the request once it is
     * prepared with the options of application.properties and the profile, as camel export does.
     */
    static int export(KubernetesExporter exporter, KubernetesExportRequest request) throws Exception {
        KubernetesExporter.Prepared prepared = exporter.prepare(request);
        if (prepared.getExitCode() != 0) {
            return prepared.getExitCode();
        }
        ExportOptions.applySystemProperties(request);
        return prepared.export();
    }

    /**
     * The request of the export with the options of this command.
     */
    @Override
    protected KubernetesExportRequest toRequest() {
        KubernetesExportRequest request = new KubernetesExportRequest(super.toRequest());
        request.serviceAccount = serviceAccount;
        request.configs = configs;
        request.resources = resources;
        request.envVars = envVars;
        request.volumes = volumes;
        request.connects = connects;
        request.annotations = annotations;
        request.labels = labels;
        request.traits = traits;
        request.image = image;
        request.imageRegistry = imageRegistry;
        request.imageGroup = imageGroup;
        request.imageBuilder = imageBuilder;
        request.imagePush = imagePush;
        request.imagePlatforms = imagePlatforms;
        request.baseImage = baseImage;
        request.registryMirror = registryMirror;
        request.clusterType = clusterType;
        return request;
    }
}
