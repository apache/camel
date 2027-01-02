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
package org.apache.camel.component.kubernetes;

import org.apache.camel.spi.Metadata;

public final class KubernetesConstants {
    // Schemes
    public static final String SCHEME_CONFIG_MAPS = "kubernetes-config-maps";
    public static final String SCHEME_CUSTOM_RESOURCES = "kubernetes-custom-resources";
    public static final String SCHEME_DEPLOYMENTS = "kubernetes-deployments";
    public static final String SCHEME_EVENTS = "kubernetes-events";
    public static final String SCHEME_HPA = "kubernetes-hpa";
    public static final String SCHEME_JOB = "kubernetes-job";
    public static final String SCHEME_CRON_JOB = "kubernetes-cronjob";
    public static final String SCHEME_NAMESPACES = "kubernetes-namespaces";
    public static final String SCHEME_NODES = "kubernetes-nodes";
    public static final String SCHEME_PERSISTENT_VOLUMES = "kubernetes-persistent-volumes";
    public static final String SCHEME_PERSISTENT_VOLUMES_CLAIMS = "kubernetes-persistent-volumes-claims";
    public static final String SCHEME_PODS = "kubernetes-pods";
    public static final String SCHEME_REPLICATION_CONTROLLERS = "kubernetes-replication-controllers";
    public static final String SCHEME_RESOURCES_QUOTA = "kubernetes-resources-quota";
    public static final String SCHEME_SECRETS = "kubernetes-secrets";
    public static final String SCHEME_SERVICE_ACCOUNTS = "kubernetes-service-accounts";
    public static final String SCHEME_SERVICES = "kubernetes-services";
    public static final String SCHEME_BUILD_CONFIG = "openshift-build-configs";
    public static final String SCHEME_BUILDS = "openshift-builds";
    public static final String SCHEME_DEPLOYMENT_CONFIGS = "openshift-deploymentconfigs";
    // the options of KubernetesConfiguration that only kubernetes-custom-resources uses: every other endpoint excludes
    // them with @Metadata(excludeProperties = CUSTOM_RESOURCES_ONLY_OPTIONS), and a new endpoint must do the same.
    // Keep the list in sync with the crd* fields of KubernetesConfiguration.
    public static final String CUSTOM_RESOURCES_ONLY_OPTIONS = "crdName,crdGroup,crdScope,crdVersion,crdPlural";
    // Producer
    /**
     * The operation of the producer, such as listPods or createConfigMap. Used only when the operation option of the
     * endpoint is not set; one of the two is required.
     */
    @Metadata(label = "producer",
              description = "The operation of the producer, such as listPods or createConfigMap. Used only when the "
                            + "operation option of the endpoint is not set; one of the two is required.",
              javaType = "String")
    public static final String KUBERNETES_OPERATION = "CamelKubernetesOperation";
    /**
     * The namespace of the resource, which takes precedence over the namespace option of the endpoint. For
     * kubernetes-namespaces, it is instead the name of the namespace to get, create, update or delete, where it is
     * required. When no namespace is set, the list operations cover all namespaces (openshift-deploymentconfigs: the
     * namespace of the Kubernetes client), getConfigMap, getDeployment and getDeploymentConfig use the namespace of the
     * Kubernetes client, and the other operations fail; kubernetes-custom-resources requires a namespace for every
     * operation.
     */
    @Metadata(label = "producer",
              description = "The namespace of the resource, which takes precedence over the namespace option of the "
                            + "endpoint. For kubernetes-namespaces, it is instead the name of the namespace to get, "
                            + "create, update or delete, where it is required. When no namespace is set, the list "
                            + "operations cover all namespaces (openshift-deploymentconfigs: the namespace of the "
                            + "Kubernetes client), getConfigMap, getDeployment and getDeploymentConfig use the namespace "
                            + "of the Kubernetes client, and the other operations fail; kubernetes-custom-resources "
                            + "requires a namespace for every operation.",
              javaType = "String",
              applicableFor = {
                      SCHEME_CONFIG_MAPS, SCHEME_CUSTOM_RESOURCES, SCHEME_DEPLOYMENTS,
                      SCHEME_HPA, SCHEME_JOB, SCHEME_NAMESPACES, SCHEME_PERSISTENT_VOLUMES_CLAIMS, SCHEME_PODS,
                      SCHEME_REPLICATION_CONTROLLERS, SCHEME_RESOURCES_QUOTA, SCHEME_SECRETS, SCHEME_SERVICE_ACCOUNTS,
                      SCHEME_SERVICES, SCHEME_BUILD_CONFIG, SCHEME_BUILDS, SCHEME_DEPLOYMENT_CONFIGS, SCHEME_EVENTS })
    public static final String KUBERNETES_NAMESPACE_NAME = "CamelKubernetesNamespaceName";
    /**
     * The labels, as a map of label keys to values: listNamespacesByLabels (where they are required) lists only the
     * namespaces that have all of them, and createNamespace and updateNamespace set them as the labels of the
     * namespace.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listNamespacesByLabels (where they are "
                            + "required) lists only the namespaces that have all of them, and createNamespace and "
                            + "updateNamespace set them as the labels of the namespace.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_NAMESPACES)
    public static final String KUBERNETES_NAMESPACE_LABELS = "CamelKubernetesNamespaceLabels";
    /**
     * The annotations, as a map of keys to values, that createNamespace and updateNamespace set on the namespace.
     */
    @Metadata(label = "producer",
              description = "The annotations, as a map of keys to values, that createNamespace and updateNamespace set "
                            + "on the namespace.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_NAMESPACES)
    public static final String KUBERNETES_NAMESPACE_ANNOTATIONS = "CamelKubernetesNamespaceAnnotations";
    /**
     * The labels, as a map of label keys to values: listServicesByLabels (where they are required) lists only the
     * Services that have all of them, and createService and updateService set them as the labels of the Service.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listServicesByLabels (where they are "
                            + "required) lists only the Services that have all of them, and createService and "
                            + "updateService set them as the labels of the Service.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_SERVICES)
    public static final String KUBERNETES_SERVICE_LABELS = "CamelKubernetesServiceLabels";
    /**
     * The name of the Service for getService, createService, updateService and deleteService, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the Service for getService, createService, updateService and deleteService, "
                            + "where it is required.",
              javaType = "String", applicableFor = SCHEME_SERVICES)
    public static final String KUBERNETES_SERVICE_NAME = "CamelKubernetesServiceName";
    /**
     * The ServiceSpec of the Service to create or update; required for createService and updateService.
     */
    @Metadata(label = "producer",
              description = "The ServiceSpec of the Service to create or update; required for createService and "
                            + "updateService.",
              javaType = "io.fabric8.kubernetes.api.model.ServiceSpec", applicableFor = SCHEME_SERVICES)
    public static final String KUBERNETES_SERVICE_SPEC = "CamelKubernetesServiceSpec";
    /**
     * The labels, as a map of label keys to values: listReplicationControllersByLabels (where they are required) lists
     * only the ReplicationControllers that have all of them, and createReplicationController and
     * updateReplicationController set them as the labels of the ReplicationController.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listReplicationControllersByLabels (where "
                            + "they are required) lists only the ReplicationControllers that have all of them, and "
                            + "createReplicationController and updateReplicationController set them as the labels of the "
                            + "ReplicationController.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_REPLICATION_CONTROLLERS)
    public static final String KUBERNETES_REPLICATION_CONTROLLERS_LABELS = "CamelKubernetesReplicationControllersLabels";
    /**
     * The name of the ReplicationController for getReplicationController, createReplicationController,
     * updateReplicationController, deleteReplicationController and scaleReplicationController, where it is required.
     */
    @Metadata(label = "producer", description = "The name of the ReplicationController for getReplicationController, "
                                                + "createReplicationController, updateReplicationController, deleteReplicationController and "
                                                + "scaleReplicationController, where it is required.",
              javaType = "String",
              applicableFor = SCHEME_REPLICATION_CONTROLLERS)
    public static final String KUBERNETES_REPLICATION_CONTROLLER_NAME = "CamelKubernetesReplicationControllerName";
    /**
     * The ReplicationControllerSpec of the ReplicationController to create or update; required for
     * createReplicationController and updateReplicationController.
     */
    @Metadata(label = "producer",
              description = "The ReplicationControllerSpec of the ReplicationController to create or update; required "
                            + "for createReplicationController and updateReplicationController.",
              javaType = "io.fabric8.kubernetes.api.model.ReplicationControllerSpec",
              applicableFor = SCHEME_REPLICATION_CONTROLLERS)
    public static final String KUBERNETES_REPLICATION_CONTROLLER_SPEC = "CamelKubernetesReplicationControllerSpec";
    /**
     * The desired number of replicas (pods) for scaleReplicationController, where it is required.
     */
    @Metadata(label = "producer",
              description = "The desired number of replicas (pods) for scaleReplicationController, where it is "
                            + "required.",
              javaType = "Integer", applicableFor = SCHEME_REPLICATION_CONTROLLERS)
    public static final String KUBERNETES_REPLICATION_CONTROLLER_REPLICAS = "CamelKubernetesReplicationControllerReplicas";
    /**
     * The labels, as a map of label keys to values: listEventsByLabels (where they are required) lists only the Events
     * that have all of them, and createEvent and updateEvent set them as the labels of the Event (also when the message
     * body is an EventBuilder).
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listEventsByLabels (where they are required)"
                            + " lists only the Events that have all of them, and createEvent and updateEvent set them as "
                            + "the labels of the Event (also when the message body is an EventBuilder).",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENTS_LABELS = "CamelKubernetesEventsLabels";
    /**
     * The eventTime of the Event for createEvent and updateEvent, as an ISO 8601 date-time with an offset, such as
     * 2011-12-03T10:15:30+01:00. Camel writes it with microseconds (the MicroTime of Kubernetes). When not set, the
     * current time of the JVM that runs Camel is used. Ignored when the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The eventTime of the Event for createEvent and updateEvent, as an ISO 8601 date-time with "
                            + "an offset, such as 2011-12-03T10:15:30+01:00. Camel writes it with microseconds (the "
                            + "MicroTime of Kubernetes). When not set, the current time of the JVM that runs Camel is "
                            + "used. Ignored when the message body is an EventBuilder.",
              javaType = "String", defaultValue = "server time", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_TIME = "CamelKubernetesEventTime";
    /**
     * The action of the Event for createEvent and updateEvent: what was done, or failed, regarding the object of the
     * Event. Kubernetes requires it for a new Event. Ignored when the message body is an EventBuilder. The consumer
     * sets a header of the same name to the action of the watch event.
     */
    @Metadata(label = "producer",
              description = "The action of the Event for createEvent and updateEvent: what was done, or failed, "
                            + "regarding the object of the Event. Kubernetes requires it for a new Event. Ignored when "
                            + "the message body is an EventBuilder. The consumer sets a header of the same name to the "
                            + "action of the watch event.",
              javaType = "String", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_ACTION_PRODUCER = "CamelKubernetesEventAction";
    /**
     * The type of the Event for createEvent and updateEvent: Normal or Warning. Kubernetes requires it for a new Event.
     * Ignored when the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The type of the Event for createEvent and updateEvent: Normal or Warning. Kubernetes "
                            + "requires it for a new Event. Ignored when the message body is an EventBuilder.",
              javaType = "String", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_TYPE = "CamelKubernetesEventType";
    /**
     * The reason of the Event for createEvent and updateEvent: why the action was taken, at most 128 characters.
     * Kubernetes requires it for a new Event. Ignored when the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The reason of the Event for createEvent and updateEvent: why the action was taken, at most"
                            + " 128 characters. Kubernetes requires it for a new Event. Ignored when the message body is "
                            + "an EventBuilder.",
              javaType = "String", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_REASON = "CamelKubernetesEventReason";
    /**
     * The note of the Event for createEvent and updateEvent: a human-readable description of the status of the
     * operation, at most 1 kB. Ignored when the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The note of the Event for createEvent and updateEvent: a human-readable description of the"
                            + " status of the operation, at most 1 kB. Ignored when the message body is an EventBuilder.",
              javaType = "String", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_NOTE = "CamelKubernetesEventNote";
    /**
     * The reference to the object that the Event is about (regarding) for createEvent and updateEvent. Ignored when the
     * message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The reference to the object that the Event is about (regarding) for createEvent and "
                            + "updateEvent. Ignored when the message body is an EventBuilder.",
              javaType = "io.fabric8.kubernetes.api.model.ObjectReference", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_REGARDING = "CamelKubernetesEventRegarding";
    /**
     * The reference to an optional second object of the Event (related) for createEvent and updateEvent. Ignored when
     * the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The reference to an optional second object of the Event (related) for createEvent and "
                            + "updateEvent. Ignored when the message body is an EventBuilder.",
              javaType = "io.fabric8.kubernetes.api.model.ObjectReference", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_RELATED = "CamelKubernetesEventRelated";
    /**
     * The name of the controller that emits the Event (reportingController) for createEvent and updateEvent, such as
     * kubernetes.io/kubelet. Kubernetes requires it for a new Event. Ignored when the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The name of the controller that emits the Event (reportingController) for createEvent and "
                            + "updateEvent, such as kubernetes.io/kubelet. Kubernetes requires it for a new Event. "
                            + "Ignored when the message body is an EventBuilder.",
              javaType = "String",
              applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_REPORTING_CONTROLLER = "CamelKubernetesEventReportingController";
    /**
     * The ID of the controller instance that emits the Event (reportingInstance) for createEvent and updateEvent, such
     * as kubelet-xyzf. Kubernetes requires it for a new Event. Ignored when the message body is an EventBuilder.
     */
    @Metadata(label = "producer",
              description = "The ID of the controller instance that emits the Event (reportingInstance) for createEvent"
                            + " and updateEvent, such as kubelet-xyzf. Kubernetes requires it for a new Event. Ignored "
                            + "when the message body is an EventBuilder.",
              javaType = "String",
              applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_REPORTING_INSTANCE = "CamelKubernetesEventReportingInstance";
    /**
     * The name of the Event for getEvent, createEvent, updateEvent and deleteEvent, where it is required (also when the
     * message body is an EventBuilder).
     */
    @Metadata(label = "producer",
              description = "The name of the Event for getEvent, createEvent, updateEvent and deleteEvent, where it is "
                            + "required (also when the message body is an EventBuilder).",
              javaType = "String", applicableFor = SCHEME_EVENTS)
    public static final String KUBERNETES_EVENT_NAME = "CamelKubernetesEventName";
    /**
     * The labels, as a map of label keys to values: listPodsByLabels (where they are required) lists only the Pods that
     * have all of them, and createPod and updatePod set them as the labels of the Pod.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listPodsByLabels (where they are required) "
                            + "lists only the Pods that have all of them, and createPod and updatePod set them as the "
                            + "labels of the Pod.",
              javaType = "Map<String, String>", applicableFor = SCHEME_PODS)
    public static final String KUBERNETES_PODS_LABELS = "CamelKubernetesPodsLabels";
    /**
     * The name of the Pod for getPod, createPod, updatePod and deletePod, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the Pod for getPod, createPod, updatePod and deletePod, where it is required.",
              javaType = "String", applicableFor = SCHEME_PODS)
    public static final String KUBERNETES_POD_NAME = "CamelKubernetesPodName";
    /**
     * The PodSpec of the Pod to create or update; required for createPod and updatePod.
     */
    @Metadata(label = "producer",
              description = "The PodSpec of the Pod to create or update; required for createPod and updatePod.",
              javaType = "io.fabric8.kubernetes.api.model.PodSpec",
              applicableFor = SCHEME_PODS)
    public static final String KUBERNETES_POD_SPEC = "CamelKubernetesPodSpec";
    /**
     * The labels, as a map of label keys to values: listPersistentVolumesByLabels (where they are required) lists only
     * the PersistentVolumes that have all of them.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listPersistentVolumesByLabels (where they "
                            + "are required) lists only the PersistentVolumes that have all of them.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_PERSISTENT_VOLUMES)
    public static final String KUBERNETES_PERSISTENT_VOLUMES_LABELS = "CamelKubernetesPersistentVolumesLabels";
    /**
     * The name of the PersistentVolume for getPersistentVolume, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the PersistentVolume for getPersistentVolume, where it is required.",
              javaType = "String",
              applicableFor = SCHEME_PERSISTENT_VOLUMES)
    public static final String KUBERNETES_PERSISTENT_VOLUME_NAME = "CamelKubernetesPersistentVolumeName";
    /**
     * The labels, as a map of label keys to values: listPersistentVolumesClaimsByLabels (where they are required) lists
     * only the PersistentVolumeClaims that have all of them, and createPersistentVolumeClaim and
     * updatePersistentVolumeClaim set them as the labels of the PersistentVolumeClaim.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listPersistentVolumesClaimsByLabels (where "
                            + "they are required) lists only the PersistentVolumeClaims that have all of them, and "
                            + "createPersistentVolumeClaim and updatePersistentVolumeClaim set them as the labels of the "
                            + "PersistentVolumeClaim.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_PERSISTENT_VOLUMES_CLAIMS)
    public static final String KUBERNETES_PERSISTENT_VOLUMES_CLAIMS_LABELS = "CamelKubernetesPersistentVolumesClaimsLabels";
    /**
     * The name of the PersistentVolumeClaim for getPersistentVolumeClaim, createPersistentVolumeClaim,
     * updatePersistentVolumeClaim and deletePersistentVolumeClaim, where it is required.
     */
    @Metadata(label = "producer", description = "The name of the PersistentVolumeClaim for getPersistentVolumeClaim, "
                                                + "createPersistentVolumeClaim, updatePersistentVolumeClaim and deletePersistentVolumeClaim, "
                                                + "where it is required.",
              javaType = "String",
              applicableFor = SCHEME_PERSISTENT_VOLUMES_CLAIMS)
    public static final String KUBERNETES_PERSISTENT_VOLUME_CLAIM_NAME = "CamelKubernetesPersistentVolumeClaimName";
    /**
     * The PersistentVolumeClaimSpec of the PersistentVolumeClaim to create or update; required for
     * createPersistentVolumeClaim and updatePersistentVolumeClaim.
     */
    @Metadata(label = "producer",
              description = "The PersistentVolumeClaimSpec of the PersistentVolumeClaim to create or update; required "
                            + "for createPersistentVolumeClaim and updatePersistentVolumeClaim.",
              javaType = "io.fabric8.kubernetes.api.model.PersistentVolumeClaimSpec",
              applicableFor = SCHEME_PERSISTENT_VOLUMES_CLAIMS)
    public static final String KUBERNETES_PERSISTENT_VOLUME_CLAIM_SPEC = "CamelKubernetesPersistentVolumeClaimSpec";
    /**
     * The labels, as a map of label keys to values: listSecretsByLabels (where they are required) lists only the
     * Secrets that have all of them. createSecret and updateSecret do not use them: they take the labels of the Secret
     * in the CamelKubernetesSecret header.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listSecretsByLabels (where they are "
                            + "required) lists only the Secrets that have all of them. createSecret and updateSecret do "
                            + "not use them: they take the labels of the Secret in the CamelKubernetesSecret header.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_SECRETS)
    public static final String KUBERNETES_SECRETS_LABELS = "CamelKubernetesSecretsLabels";
    /**
     * The name of the Secret for getSecret and deleteSecret, where it is required. createSecret and updateSecret take
     * the name of the Secret in the CamelKubernetesSecret header.
     */
    @Metadata(label = "producer",
              description = "The name of the Secret for getSecret and deleteSecret, where it is required. createSecret "
                            + "and updateSecret take the name of the Secret in the CamelKubernetesSecret header.",
              javaType = "String", applicableFor = SCHEME_SECRETS)
    public static final String KUBERNETES_SECRET_NAME = "CamelKubernetesSecretName";
    /**
     * The Secret to create or update, with its name, labels and data; required for createSecret and updateSecret.
     */
    @Metadata(label = "producer",
              description = "The Secret to create or update, with its name, labels and data; required for createSecret "
                            + "and updateSecret.",
              javaType = "io.fabric8.kubernetes.api.model.Secret",
              applicableFor = SCHEME_SECRETS)
    public static final String KUBERNETES_SECRET = "CamelKubernetesSecret";
    /**
     * The annotations, as a map of keys to values, for createSecret and updateSecret: when set, they replace the
     * annotations of the Secret in the CamelKubernetesSecret header (on a copy, the Secret of the header is not
     * changed).
     */
    @Metadata(label = "producer",
              description = "The annotations, as a map of keys to values, for createSecret and updateSecret: when set, "
                            + "they replace the annotations of the Secret in the CamelKubernetesSecret header (on a copy,"
                            + " the Secret of the header is not changed).",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_SECRETS)
    public static final String KUBERNETES_SECRETS_ANNOTATIONS = "CamelKubernetesSecretsAnnotations";
    /**
     * The labels, as a map of label keys to values: listResourcesQuotaByLabels (where they are required) lists only the
     * ResourceQuotas that have all of them, and createResourceQuota and updateResourceQuota set them as the labels of
     * the ResourceQuota.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listResourcesQuotaByLabels (where they are "
                            + "required) lists only the ResourceQuotas that have all of them, and createResourceQuota and"
                            + " updateResourceQuota set them as the labels of the ResourceQuota.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_RESOURCES_QUOTA)
    public static final String KUBERNETES_RESOURCES_QUOTA_LABELS = "CamelKubernetesResourcesQuotaLabels";
    /**
     * The name of the ResourceQuota for getResourceQuota, createResourceQuota, updateResourceQuota and
     * deleteResourceQuota, where it is required.
     */
    @Metadata(label = "producer", description = "The name of the ResourceQuota for getResourceQuota, createResourceQuota, "
                                                + "updateResourceQuota and deleteResourceQuota, where it is required.",
              javaType = "String",
              applicableFor = SCHEME_RESOURCES_QUOTA)
    public static final String KUBERNETES_RESOURCES_QUOTA_NAME = "CamelKubernetesResourcesQuotaName";
    /**
     * The ResourceQuotaSpec of the ResourceQuota to create or update; required for createResourceQuota and
     * updateResourceQuota.
     */
    @Metadata(label = "producer", description = "The ResourceQuotaSpec of the ResourceQuota to create or update; required for "
                                                + "createResourceQuota and updateResourceQuota.",
              javaType = "io.fabric8.kubernetes.api.model.ResourceQuotaSpec", applicableFor = SCHEME_RESOURCES_QUOTA)
    public static final String KUBERNETES_RESOURCE_QUOTA_SPEC = "CamelKubernetesResourceQuotaSpec";
    /**
     * The labels, as a map of label keys to values: listServiceAccountsByLabels (where they are required) lists only
     * the ServiceAccounts that have all of them. createServiceAccount and updateServiceAccount do not use them: they
     * take the labels of the ServiceAccount in the CamelKubernetesServiceAccount header.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listServiceAccountsByLabels (where they are "
                            + "required) lists only the ServiceAccounts that have all of them. createServiceAccount and "
                            + "updateServiceAccount do not use them: they take the labels of the ServiceAccount in the "
                            + "CamelKubernetesServiceAccount header.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_SERVICE_ACCOUNTS)
    public static final String KUBERNETES_SERVICE_ACCOUNTS_LABELS = "CamelKubernetesServiceAccountsLabels";
    /**
     * The name of the ServiceAccount for getServiceAccount and deleteServiceAccount, where it is required.
     * createServiceAccount and updateServiceAccount take the name of the ServiceAccount in the
     * CamelKubernetesServiceAccount header.
     */
    @Metadata(label = "producer",
              description = "The name of the ServiceAccount for getServiceAccount and deleteServiceAccount, where it is"
                            + " required. createServiceAccount and updateServiceAccount take the name of the "
                            + "ServiceAccount in the CamelKubernetesServiceAccount header.",
              javaType = "String",
              applicableFor = SCHEME_SERVICE_ACCOUNTS)
    public static final String KUBERNETES_SERVICE_ACCOUNT_NAME = "CamelKubernetesServiceAccountName";
    /**
     * The ServiceAccount to create or update, with its name and labels; required for createServiceAccount and
     * updateServiceAccount.
     */
    @Metadata(label = "producer",
              description = "The ServiceAccount to create or update, with its name and labels; required for "
                            + "createServiceAccount and updateServiceAccount.",
              javaType = "io.fabric8.kubernetes.api.model.ServiceAccount", applicableFor = SCHEME_SERVICE_ACCOUNTS)
    public static final String KUBERNETES_SERVICE_ACCOUNT = "CamelKubernetesServiceAccount";
    /**
     * The labels, as a map of label keys to values: listNodesByLabels (where they are required) lists only the Nodes
     * that have all of them, and createNode and updateNode set them as the labels of the Node.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listNodesByLabels (where they are required) "
                            + "lists only the Nodes that have all of them, and createNode and updateNode set them as the "
                            + "labels of the Node.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_NODES)
    public static final String KUBERNETES_NODES_LABELS = "CamelKubernetesNodesLabels";
    /**
     * The name of the Node for getNode, createNode, updateNode and deleteNode, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the Node for getNode, createNode, updateNode and deleteNode, where it is "
                            + "required.",
              javaType = "String", applicableFor = SCHEME_NODES)
    public static final String KUBERNETES_NODE_NAME = "CamelKubernetesNodeName";
    /**
     * The NodeSpec of the Node to create or update; required for createNode and updateNode.
     */
    @Metadata(label = "producer",
              description = "The NodeSpec of the Node to create or update; required for createNode and updateNode.",
              javaType = "io.fabric8.kubernetes.api.model.NodeSpec",
              applicableFor = SCHEME_NODES)
    public static final String KUBERNETES_NODE_SPEC = "CamelKubernetesNodeSpec";
    /**
     * The labels, as a map of label keys to values: listDeploymentsByLabels and listDeploymentConfigsByLabels (where
     * they are required) list only the Deployments or DeploymentConfigs that have all of them, and the create and
     * update operations set them as the labels of the Deployment or DeploymentConfig.
     */
    @Metadata(label = "producer", description = "The labels, as a map of label keys to values: listDeploymentsByLabels and "
                                                + "listDeploymentConfigsByLabels (where they are required) list only the Deployments or "
                                                + "DeploymentConfigs that have all of them, and the create and update operations set them as "
                                                + "the labels of the Deployment or DeploymentConfig.",
              javaType = "Map<String, String>",
              applicableFor = { SCHEME_DEPLOYMENTS, SCHEME_DEPLOYMENT_CONFIGS })
    public static final String KUBERNETES_DEPLOYMENTS_LABELS = "CamelKubernetesDeploymentsLabels";
    /**
     * The annotations, as a map of keys to values, that createDeployment and updateDeployment set on the Deployment.
     * openshift-deploymentconfigs does not use them.
     */
    @Metadata(label = "producer",
              description = "The annotations, as a map of keys to values, that createDeployment and updateDeployment "
                            + "set on the Deployment. openshift-deploymentconfigs does not use them.",
              javaType = "Map<String, String>",
              applicableFor = { SCHEME_DEPLOYMENTS, SCHEME_DEPLOYMENT_CONFIGS })
    public static final String KUBERNETES_DEPLOYMENTS_ANNOTATIONS = "CamelKubernetesDeploymentsAnnotations";
    /**
     * The name of the Deployment or DeploymentConfig for the get, create, update, delete and scale operations, where it
     * is required.
     */
    @Metadata(label = "producer",
              description = "The name of the Deployment or DeploymentConfig for the get, create, update, delete and "
                            + "scale operations, where it is required.",
              javaType = "String",
              applicableFor = { SCHEME_DEPLOYMENTS, SCHEME_DEPLOYMENT_CONFIGS })
    public static final String KUBERNETES_DEPLOYMENT_NAME = "CamelKubernetesDeploymentName";
    /**
     * The DeploymentSpec of the Deployment to create or update; required for createDeployment and updateDeployment.
     */
    @Metadata(label = "producer",
              description = "The DeploymentSpec of the Deployment to create or update; required for createDeployment "
                            + "and updateDeployment.",
              javaType = "io.fabric8.kubernetes.api.model.apps.DeploymentSpec", applicableFor = SCHEME_DEPLOYMENTS)
    public static final String KUBERNETES_DEPLOYMENT_SPEC = "CamelKubernetesDeploymentSpec";
    /**
     * The labels, as a map of label keys to values: listConfigMapsByLabels (where they are required) lists only the
     * ConfigMaps that have all of them, and createConfigMap and updateConfigMap set them as the labels of the
     * ConfigMap.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listConfigMapsByLabels (where they are "
                            + "required) lists only the ConfigMaps that have all of them, and createConfigMap and "
                            + "updateConfigMap set them as the labels of the ConfigMap.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_CONFIG_MAPS)
    public static final String KUBERNETES_CONFIGMAPS_LABELS = "CamelKubernetesConfigMapsLabels";
    /**
     * The name of the ConfigMap for getConfigMap, createConfigMap, updateConfigMap and deleteConfigMap, where it is
     * required.
     */
    @Metadata(label = "producer",
              description = "The name of the ConfigMap for getConfigMap, createConfigMap, updateConfigMap and "
                            + "deleteConfigMap, where it is required.",
              javaType = "String", applicableFor = SCHEME_CONFIG_MAPS)
    public static final String KUBERNETES_CONFIGMAP_NAME = "CamelKubernetesConfigMapName";
    /**
     * The data of the ConfigMap, as a map of keys to values; required for createConfigMap and updateConfigMap.
     */
    @Metadata(label = "producer",
              description = "The data of the ConfigMap, as a map of keys to values; required for createConfigMap and "
                            + "updateConfigMap.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_CONFIG_MAPS)
    public static final String KUBERNETES_CONFIGMAP_DATA = "CamelKubernetesConfigData";
    /**
     * The annotations, as a map of keys to values, that createConfigMap and updateConfigMap set on the ConfigMap.
     */
    @Metadata(label = "producer",
              description = "The annotations, as a map of keys to values, that createConfigMap and updateConfigMap set "
                            + "on the ConfigMap.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_CONFIG_MAPS)
    public static final String KUBERNETES_CONFIGMAPS_ANNOTATIONS = "CamelKubernetesConfigMapsAnnotations";
    /**
     * The labels, as a map of label keys to values: listBuildsByLabels (where they are required) lists only the Builds
     * that have all of them.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listBuildsByLabels (where they are required)"
                            + " lists only the Builds that have all of them.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_BUILDS)
    public static final String KUBERNETES_BUILDS_LABELS = "CamelKubernetesBuildsLabels";
    /**
     * The name of the Build for getBuild, where it is required.
     */
    @Metadata(label = "producer", description = "The name of the Build for getBuild, where it is required.",
              javaType = "String", applicableFor = SCHEME_BUILDS)
    public static final String KUBERNETES_BUILD_NAME = "CamelKubernetesBuildName";
    /**
     * The labels, as a map of label keys to values: listBuildConfigsByLabels (where they are required) lists only the
     * BuildConfigs that have all of them.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listBuildConfigsByLabels (where they are "
                            + "required) lists only the BuildConfigs that have all of them.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_BUILD_CONFIG)
    public static final String KUBERNETES_BUILD_CONFIGS_LABELS = "CamelKubernetesBuildConfigsLabels";
    /**
     * The name of the BuildConfig for getBuildConfig, where it is required.
     */
    @Metadata(label = "producer", description = "The name of the BuildConfig for getBuildConfig, where it is required.",
              javaType = "String",
              applicableFor = SCHEME_BUILD_CONFIG)
    public static final String KUBERNETES_BUILD_CONFIG_NAME = "CamelKubernetesBuildConfigName";
    /**
     * The desired number of replicas (pods) for scaleDeployment and scaleDeploymentConfig, where it is required.
     */
    @Metadata(label = "producer",
              description = "The desired number of replicas (pods) for scaleDeployment and scaleDeploymentConfig, where"
                            + " it is required.",
              javaType = "Integer",
              applicableFor = { SCHEME_DEPLOYMENTS, SCHEME_DEPLOYMENT_CONFIGS })
    public static final String KUBERNETES_DEPLOYMENT_REPLICAS = "CamelKubernetesDeploymentReplicas";
    /**
     * The name of the HorizontalPodAutoscaler for getHPA, createHPA, updateHPA and deleteHPA, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the HorizontalPodAutoscaler for getHPA, createHPA, updateHPA and deleteHPA, "
                            + "where it is required.",
              javaType = "String", applicableFor = SCHEME_HPA)
    public static final String KUBERNETES_HPA_NAME = "CamelKubernetesHPAName";
    /**
     * The autoscaling/v1 HorizontalPodAutoscalerSpec of the HorizontalPodAutoscaler to create or update; required for
     * createHPA and updateHPA.
     */
    @Metadata(label = "producer",
              description = "The autoscaling/v1 HorizontalPodAutoscalerSpec of the HorizontalPodAutoscaler to create or"
                            + " update; required for createHPA and updateHPA.",
              javaType = "io.fabric8.kubernetes.api.model.autoscaling.v1.HorizontalPodAutoscalerSpec",
              applicableFor = SCHEME_HPA)
    public static final String KUBERNETES_HPA_SPEC = "CamelKubernetesHPASpec";
    /**
     * The labels, as a map of label keys to values: listHPAByLabels (where they are required) lists only the
     * HorizontalPodAutoscalers that have all of them, and createHPA and updateHPA set them as the labels of the
     * HorizontalPodAutoscaler.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listHPAByLabels (where they are required) "
                            + "lists only the HorizontalPodAutoscalers that have all of them, and createHPA and updateHPA"
                            + " set them as the labels of the HorizontalPodAutoscaler.",
              javaType = "Map<String, String>", applicableFor = SCHEME_HPA)
    public static final String KUBERNETES_HPA_LABELS = "CamelKubernetesHPALabels";
    /**
     * The name of the Job for getJob, createJob, updateJob and deleteJob, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the Job for getJob, createJob, updateJob and deleteJob, where it is required.",
              javaType = "String", applicableFor = SCHEME_JOB)
    public static final String KUBERNETES_JOB_NAME = "CamelKubernetesJobName";
    /**
     * The JobSpec of the Job to create or update; required for createJob and updateJob.
     */
    @Metadata(label = "producer",
              description = "The JobSpec of the Job to create or update; required for createJob and updateJob.",
              javaType = "io.fabric8.kubernetes.api.model.batch.v1.JobSpec", applicableFor = SCHEME_JOB)
    public static final String KUBERNETES_JOB_SPEC = "CamelKubernetesJobSpec";
    /**
     * The labels, as a map of label keys to values: listJobByLabels (where they are required) lists only the Jobs that
     * have all of them, and createJob and updateJob set them as the labels of the Job.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listJobByLabels (where they are required) "
                            + "lists only the Jobs that have all of them, and createJob and updateJob set them as the "
                            + "labels of the Job.",
              javaType = "Map<String, String>", applicableFor = SCHEME_JOB)
    public static final String KUBERNETES_JOB_LABELS = "CamelKubernetesJobLabels";
    /**
     * The annotations, as a map of keys to values, that createJob and updateJob set on the Job.
     */
    @Metadata(label = "producer",
              description = "The annotations, as a map of keys to values, that createJob and updateJob set on the Job.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_JOB)
    public static final String KUBERNETES_JOB_ANNOTATIONS = "CamelKubernetesJobAnnotations";
    /**
     * The name of the custom resource for getCustomResource and deleteCustomResource, where it is required.
     * createCustomResource and updateCustomResource take the name in the manifest of the CamelKubernetesCRDInstance
     * header.
     */
    @Metadata(label = "producer",
              description = "The name of the custom resource for getCustomResource and deleteCustomResource, where it "
                            + "is required. createCustomResource and updateCustomResource take the name in the manifest "
                            + "of the CamelKubernetesCRDInstance header.",
              javaType = "String",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_INSTANCE_NAME = "CamelKubernetesCRDInstanceName";
    /**
     * The time when the consumer received the watch event, in milliseconds since the Unix epoch (not the time of the
     * change in Kubernetes).
     */
    @Metadata(label = "consumer",
              description = "The time when the consumer received the watch event, in milliseconds since the Unix epoch "
                            + "(not the time of the change in Kubernetes).",
              javaType = "long",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_EVENT_TIMESTAMP = "CamelKubernetesCRDEventTimestamp";
    /**
     * The action of the watch event that the consumer received: ADDED, MODIFIED or DELETED. The message body is the
     * custom resource as a JSON string.
     */
    @Metadata(label = "consumer",
              description = "The action of the watch event that the consumer received: ADDED, MODIFIED or DELETED. The "
                            + "message body is the custom resource as a JSON string.",
              javaType = "io.fabric8.kubernetes.client.Watcher.Action", applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_EVENT_ACTION = "CamelKubernetesCRDEventAction";
    /**
     * The name of the custom resource definition (its plural name and group joined by a dot), such as
     * githubsources.sources.knative.dev. Used by the producer when the crdName option is not set (the option takes
     * precedence); every operation needs all five custom resource definition values (name, group, scope, version and
     * plural), from the options or the headers.
     */
    @Metadata(label = "producer",
              description = "The name of the custom resource definition (its plural name and group joined by a dot), "
                            + "such as githubsources.sources.knative.dev. Used by the producer when the crdName option is"
                            + " not set (the option takes precedence); every operation needs all five custom resource "
                            + "definition values (name, group, scope, version and plural), from the options or the "
                            + "headers.",
              javaType = "String",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_NAME = "CamelKubernetesCRDName";
    /**
     * The API group of the custom resources, such as sources.knative.dev. Used by the producer when the crdGroup option
     * is not set (the option takes precedence); every operation needs all five custom resource definition values (name,
     * group, scope, version and plural), from the options or the headers.
     */
    @Metadata(label = "producer",
              description = "The API group of the custom resources, such as sources.knative.dev. Used by the producer "
                            + "when the crdGroup option is not set (the option takes precedence); every operation needs "
                            + "all five custom resource definition values (name, group, scope, version and plural), from "
                            + "the options or the headers.",
              javaType = "String",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_GROUP = "CamelKubernetesCRDGroup";
    /**
     * The scope of the custom resources, Namespaced or Cluster. Used by the producer when the crdScope option is not
     * set (the option takes precedence); every operation needs all five custom resource definition values (name, group,
     * scope, version and plural), from the options or the headers.
     */
    @Metadata(label = "producer",
              description = "The scope of the custom resources, Namespaced or Cluster. Used by the producer when the "
                            + "crdScope option is not set (the option takes precedence); every operation needs all five "
                            + "custom resource definition values (name, group, scope, version and plural), from the "
                            + "options or the headers.",
              javaType = "String",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_SCOPE = "CamelKubernetesCRDScope";
    /**
     * The API version of the custom resources, such as v1alpha1. Used by the producer when the crdVersion option is not
     * set (the option takes precedence); every operation needs all five custom resource definition values (name, group,
     * scope, version and plural), from the options or the headers.
     */
    @Metadata(label = "producer",
              description = "The API version of the custom resources, such as v1alpha1. Used by the producer when the "
                            + "crdVersion option is not set (the option takes precedence); every operation needs all five"
                            + " custom resource definition values (name, group, scope, version and plural), from the "
                            + "options or the headers.",
              javaType = "String",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_VERSION = "CamelKubernetesCRDVersion";
    /**
     * The plural name of the custom resources, as in the URL path of the API, such as githubsources. Used by the
     * producer when the crdPlural option is not set (the option takes precedence); every operation needs all five
     * custom resource definition values (name, group, scope, version and plural), from the options or the headers.
     */
    @Metadata(label = "producer",
              description = "The plural name of the custom resources, as in the URL path of the API, such as "
                            + "githubsources. Used by the producer when the crdPlural option is not set (the option takes"
                            + " precedence); every operation needs all five custom resource definition values (name, "
                            + "group, scope, version and plural), from the options or the headers.",
              javaType = "String",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_PLURAL = "CamelKubernetesCRDPlural";
    /**
     * The labels, as a map of label keys to values: listCustomResourcesByLabels (where they are required) lists only
     * the custom resources that have all of them.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listCustomResourcesByLabels (where they are "
                            + "required) lists only the custom resources that have all of them.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_LABELS = "CamelKubernetesCRDLabels";
    /**
     * The manifest of the custom resource to create or update, as a JSON or YAML string (the Kubernetes client reads it
     * as YAML unless it starts with { or [); required for createCustomResource and updateCustomResource.
     */
    @Metadata(label = "producer",
              description = "The manifest of the custom resource to create or update, as a JSON or YAML string (the "
                            + "Kubernetes client reads it as YAML unless it starts with { or [); required for "
                            + "createCustomResource and updateCustomResource.",
              javaType = "String", applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_CRD_INSTANCE = "CamelKubernetesCRDInstance";
    /**
     * Set by deleteCustomResource: true when the custom resource was deleted, false when it did not exist. The message
     * body is not changed.
     */
    @Metadata(label = "producer",
              description = "Set by deleteCustomResource: true when the custom resource was deleted, false when it did "
                            + "not exist. The message body is not changed.",
              javaType = "boolean",
              applicableFor = SCHEME_CUSTOM_RESOURCES)
    public static final String KUBERNETES_DELETE_RESULT = "CamelKubernetesDeleteResult";
    /**
     * The DeploymentConfigSpec of the DeploymentConfig to create or update; required for createDeploymentConfig and
     * updateDeploymentConfig.
     */
    @Metadata(label = "producer",
              description = "The DeploymentConfigSpec of the DeploymentConfig to create or update; required for "
                            + "createDeploymentConfig and updateDeploymentConfig.",
              javaType = "io.fabric8.openshift.api.model.DeploymentConfigSpec", applicableFor = SCHEME_DEPLOYMENT_CONFIGS)
    public static final String KUBERNETES_DEPLOYMENT_CONFIG_SPEC = "CamelKubernetesDeploymentConfigSpec";

    // Consumer
    /**
     * The action of the watch event that the consumer received: ADDED, MODIFIED or DELETED. For kubernetes-events, the
     * createEvent and updateEvent operations of the producer read a header of the same name as the action of the Event.
     */
    @Metadata(label = "consumer",
              description = "The action of the watch event that the consumer received: ADDED, MODIFIED or DELETED. For "
                            + "kubernetes-events, the createEvent and updateEvent operations of the producer read a "
                            + "header of the same name as the action of the Event.",
              javaType = "io.fabric8.kubernetes.client.Watcher.Action",
              applicableFor = {
                      SCHEME_CONFIG_MAPS, SCHEME_DEPLOYMENTS, SCHEME_HPA, SCHEME_NAMESPACES, SCHEME_NODES, SCHEME_PODS,
                      SCHEME_REPLICATION_CONTROLLERS, SCHEME_SERVICES, SCHEME_DEPLOYMENT_CONFIGS, SCHEME_EVENTS })
    public static final String KUBERNETES_EVENT_ACTION = "CamelKubernetesEventAction";
    /**
     * The time when the consumer received the watch event, in milliseconds since the Unix epoch (not the time of the
     * change in Kubernetes).
     */
    @Metadata(label = "consumer",
              description = "The time when the consumer received the watch event, in milliseconds since the Unix epoch "
                            + "(not the time of the change in Kubernetes).",
              javaType = "long",
              applicableFor = {
                      SCHEME_CONFIG_MAPS, SCHEME_DEPLOYMENTS, SCHEME_HPA, SCHEME_NAMESPACES, SCHEME_NODES, SCHEME_PODS,
                      SCHEME_REPLICATION_CONTROLLERS, SCHEME_SERVICES, SCHEME_DEPLOYMENT_CONFIGS, SCHEME_EVENTS })
    public static final String KUBERNETES_EVENT_TIMESTAMP = "CamelKubernetesEventTimestamp";

    /**
     * The labels, as a map of label keys to values: listCronJobByLabels (where they are required) lists only the
     * CronJobs that have all of them, and createCronJob and updateCronJob set them as the labels of the CronJob.
     */
    @Metadata(label = "producer",
              description = "The labels, as a map of label keys to values: listCronJobByLabels (where they are "
                            + "required) lists only the CronJobs that have all of them, and createCronJob and "
                            + "updateCronJob set them as the labels of the CronJob.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_CRON_JOB)
    public static final String KUBERNETES_CRON_JOB_LABELS = "CamelKubernetesCronJobLabels";

    /**
     * The name of the CronJob for getCronJob, createCronJob, updateCronJob and deleteCronJob, where it is required.
     */
    @Metadata(label = "producer",
              description = "The name of the CronJob for getCronJob, createCronJob, updateCronJob and deleteCronJob, "
                            + "where it is required.",
              javaType = "String", applicableFor = SCHEME_CRON_JOB)
    public static final String KUBERNETES_CRON_JOB_NAME = "CamelKubernetesCronJobName";
    /**
     * The CronJobSpec of the CronJob to create or update; required for createCronJob and updateCronJob.
     */
    @Metadata(label = "producer",
              description = "The CronJobSpec of the CronJob to create or update; required for createCronJob and "
                            + "updateCronJob.",
              javaType = "io.fabric8.kubernetes.api.model.batch.v1.CronJobSpec", applicableFor = SCHEME_CRON_JOB)
    public static final String KUBERNETES_CRON_JOB_SPEC = "CamelKubernetesCronJobSpec";
    /**
     * The annotations, as a map of keys to values, that createCronJob and updateCronJob set on the CronJob.
     */
    @Metadata(label = "producer",
              description = "The annotations, as a map of keys to values, that createCronJob and updateCronJob set on "
                            + "the CronJob.",
              javaType = "Map<String, String>",
              applicableFor = SCHEME_CRON_JOB)
    public static final String KUBERNETES_CRON_JOB_ANNOTATIONS = "CamelKubernetesCronJobAnnotations";

    private KubernetesConstants() {

    }
}
