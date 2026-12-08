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
package org.apache.camel.component.kubernetes.cluster;

import java.net.InetAddress;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.camel.CamelContext;
import org.apache.camel.DeferredContextBinding;
import org.apache.camel.RuntimeCamelException;
import org.apache.camel.cluster.CamelPreemptiveClusterService;
import org.apache.camel.component.kubernetes.KubernetesConfiguration;
import org.apache.camel.component.kubernetes.cluster.lock.KubernetesLockConfiguration;
import org.apache.camel.spi.Configurer;
import org.apache.camel.spi.Metadata;
import org.apache.camel.spi.annotations.JdkService;
import org.apache.camel.support.cluster.AbstractCamelClusterService;
import org.apache.camel.util.ObjectHelper;

/**
 * A Kubernetes based cluster service leveraging Kubernetes optimistic locks on resources (specifically ConfigMaps).
 */
@JdkService("cluster-service-kubernetes")
@Metadata(label = "bean",
          description = "Elects a leader among the pods of a Camel cluster with a Kubernetes Lease or ConfigMap resource",
          annotations = { "interfaceName=org.apache.camel.cluster.CamelClusterService" })
@Configurer(metadataOnly = true)
@DeferredContextBinding
public class KubernetesClusterService extends AbstractCamelClusterService<KubernetesClusterView>
        implements CamelPreemptiveClusterService {

    @Metadata(description = "The URL of the Kubernetes API server. When it is not set, or set to local or client, the"
                            + " Kubernetes client is created from the auto-detected configuration (kubeconfig file, in-cluster"
                            + " service account, system properties and environment variables), and namespace and"
                            + " connectionTimeout are not applied to it.")
    private String masterUrl;
    @Metadata(description = "The default namespace of the Kubernetes client, and so the namespace of the leases and of the"
                            + " cluster member pods when kubernetesResourcesNamespace is not set. Applied only when masterUrl"
                            + " is a URL.")
    private String namespace;
    @Metadata(label = "advanced",
              description = "The timeout in milliseconds to establish a connection to the API server. When it is not set, a"
                            + " third of renewDeadlineMillis, at least 3000 and at most 30000. Applied only when masterUrl is"
                            + " a URL.")
    private Integer connectionTimeout;
    @Metadata(description = "The type of the Kubernetes resource that holds the leases: Lease (one Lease per group,"
                            + " named kubernetesResourceName-group) or ConfigMap (one ConfigMap named kubernetesResourceName,"
                            + " with an entry per group).",
              defaultValue = "Lease",
              enums = "ConfigMap,Lease")
    private LeaseResourceType leaseResourceType = LeaseResourceType.Lease;
    @Metadata(description = "The namespace of the leases and of the cluster member pods. When it is not set, the namespace"
                            + " of the Kubernetes client.")
    private String kubernetesResourcesNamespace;
    @Metadata(description = "The name of the ConfigMap that holds the leases, or the prefix of the names of the Lease"
                            + " resources (see leaseResourceType).",
              defaultValue = "leaders")
    private String kubernetesResourceName = "leaders";
    @Metadata(description = "Not used: each view of the cluster service uses the namespace it is created for (for"
                            + " example the namespace of a master endpoint) as its lock group.")
    private String groupName;
    @Metadata(description = "The name of this pod, which identifies it as cluster member and leader. When it is not set,"
                            + " the HOSTNAME environment variable, or else the local host name.")
    private String podName;
    @Metadata(description = "The labels that select the pods of the cluster members in their namespace. Only running and"
                            + " ready pods are members, and only a member can be the leader. When it is not set, all the pods"
                            + " of the namespace.")
    private Map<String, String> clusterLabels;
    @Metadata(description = "The factor that randomizes the delay between two checks of the leadership, so that the pods"
                            + " do not call the API server at the same instant: the delay is retryPeriodMillis multiplied by a"
                            + " random value between 1 and this factor. Must be at least 1.",
              defaultValue = "1.2")
    private double jitterFactor = 1.2d;
    @Metadata(description = "The duration of the lease in milliseconds: a pod that acquired the lease waits this long"
                            + " before it acts as leader, and a leader that gives up waits this long before it releases the"
                            + " lease. Must be greater than renewDeadlineMillis.",
              defaultValue = "15000")
    private long leaseDurationMillis = 15000;
    @Metadata(description = "The time in milliseconds after which a leader that could not renew its lease stops its"
                            + " services, as it may have lost the leadership. Must be greater than jitterFactor multiplied by"
                            + " retryPeriodMillis.",
              defaultValue = "10000")
    private long renewDeadlineMillis = 10000;
    @Metadata(description = "The time in milliseconds between two checks of the leadership, to acquire or renew it,"
                            + " randomized with jitterFactor.",
              defaultValue = "2000")
    private long retryPeriodMillis = 2000;
    @Metadata(label = "advanced",
              description = "An existing configuration of the Kubernetes client (KubernetesConfiguration), such as"
                            + " credentials and certificates. masterUrl, namespace and connectionTimeout override its values"
                            + " when they are set.")
    private KubernetesConfiguration configuration;

    private KubernetesLockConfiguration lockConfiguration;

    // the time that the views which stopped while this service or the CamelContext stops have spent in their stop,
    // see KubernetesClusterView.doStop
    private final AtomicLong sharedStopTimeSpentNanos = new AtomicLong();

    public KubernetesClusterService() {
    }

    public KubernetesClusterService(KubernetesConfiguration configuration) {
        this.configuration = configuration.copy();
    }

    public KubernetesClusterService(CamelContext camelContext, KubernetesConfiguration configuration) {
        super(null, camelContext);
        this.configuration = configuration.copy();
    }

    @Override
    protected KubernetesClusterView createView(String namespace) throws Exception {
        KubernetesLockConfiguration lockConfig = lockConfigWithGroupNameAndDefaults(namespace);
        KubernetesConfiguration config = setConfigDefaults(this.configuration.copy(), lockConfig);
        return new KubernetesClusterView(getCamelContext(), this, config, lockConfig);
    }

    @Override
    public KubernetesClusterView getView(String namespace) throws Exception {
        return (KubernetesClusterView) super.getView(namespace);
    }

    @Override
    protected void doStart() throws Exception {
        sharedStopTimeSpentNanos.set(0);
        super.doStart();
    }

    @Override
    protected void doStop() throws Exception {
        try {
            super.doStop();
        } finally {
            sharedStopTimeSpentNanos.set(0);
        }
    }

    /**
     * The time that a view that stops now may spend waiting for the API server, when this service or the CamelContext
     * stops. The views then stop one after another (when the CamelContext stops, the routes release their views, which
     * stops a view once no other route uses it, and then this service stops the rest), so they share one renew
     * deadline: the time that the views have spent in their stop (see {@link #sharedStopTimeSpent(long)}) is taken from
     * it. The time between their stops (such as the graceful shutdown of the routes) is not.
     *
     * @return the time left in nanoseconds, or {@code null} if neither this service nor the CamelContext is stopping
     */
    Long sharedStopTimeLeftNanos() {
        CamelContext context = getCamelContext();
        if (!isStopping() && (context == null || !context.isStopping())) {
            return null;
        }
        long renewDeadline = lockConfiguration != null ? lockConfiguration.getRenewDeadlineMillis() : renewDeadlineMillis;
        return Math.max(0, TimeUnit.MILLISECONDS.toNanos(renewDeadline) - sharedStopTimeSpentNanos.get());
    }

    /**
     * Records the time that a view spent in its stop, see {@link #sharedStopTimeLeftNanos()}.
     */
    void sharedStopTimeSpent(long nanos) {
        sharedStopTimeSpentNanos.addAndGet(nanos);
    }

    protected KubernetesConfiguration setConfigDefaults(
            KubernetesConfiguration configuration, KubernetesLockConfiguration lockConfiguration) {
        if (configuration.getConnectionTimeout() == null) {
            // Set the connection timeout to be much lower than the renewal
            // deadline,
            // to avoid losing the leadership in case of stale connections
            int timeout = (int) (lockConfiguration.getRenewDeadlineMillis() / 3);
            timeout = Math.max(timeout, 3000);
            timeout = Math.min(timeout, 30000);
            configuration.setConnectionTimeout(timeout);
        }
        return configuration;
    }

    protected KubernetesLockConfiguration lockConfigWithGroupNameAndDefaults(String groupName) {
        KubernetesLockConfiguration config = this.lockConfiguration.copy();

        config.setGroupName(ObjectHelper.notNull(groupName, "groupName"));

        // Determine the pod name if not provided
        if (config.getPodName() == null) {
            config.setPodName(System.getenv("HOSTNAME"));
            if (config.getPodName() == null) {
                try {
                    config.setPodName(InetAddress.getLocalHost().getHostName());
                } catch (Exception e) {
                    throw new RuntimeCamelException("Unable to determine pod name", e);
                }
            }
        }

        ObjectHelper.notNull(config.getKubernetesResourceName(), "configMapName");
        ObjectHelper.notNull(config.getClusterLabels(), "clusterLabels");

        if (config.getJitterFactor() < 1) {
            throw new IllegalStateException("jitterFactor must be >= 1 (found: " + config.getJitterFactor() + ")");
        }
        if (config.getRetryPeriodMillis() <= 0) {
            throw new IllegalStateException("retryPeriodMillis must be > 0 (found: " + config.getRetryPeriodMillis() + ")");
        }
        if (config.getRenewDeadlineMillis() <= 0) {
            throw new IllegalStateException("renewDeadlineMillis must be > 0 (found: " + config.getRenewDeadlineMillis() + ")");
        }
        if (config.getLeaseDurationMillis() <= 0) {
            throw new IllegalStateException("leaseDurationMillis must be > 0 (found: " + config.getLeaseDurationMillis() + ")");
        }
        if (config.getLeaseDurationMillis() <= config.getRenewDeadlineMillis()) {
            throw new IllegalStateException(
                    "leaseDurationMillis must be greater than renewDeadlineMillis ("
                                            + config.getLeaseDurationMillis() + " is not greater than "
                                            + config.getRenewDeadlineMillis() + ")");
        }
        if (config.getRenewDeadlineMillis() <= config.getJitterFactor() * config.getRetryPeriodMillis()) {
            throw new IllegalStateException(
                    "renewDeadlineMillis must be greater than jitterFactor*retryPeriodMillis " + "("
                                            + config.getRenewDeadlineMillis()
                                            + " is not greater than " + config.getJitterFactor() + "*"
                                            + config.getRetryPeriodMillis() + ")");
        }

        return config;
    }

    @Override
    protected void doInit() throws Exception {
        super.doInit();

        if (configuration == null) {
            configuration = new KubernetesConfiguration();
        } else {
            configuration = configuration.copy();
        }
        if (masterUrl != null) {
            configuration.setMasterUrl(masterUrl);
        }
        if (namespace != null) {
            configuration.setNamespace(namespace);
        }
        if (connectionTimeout != null) {
            configuration.setConnectionTimeout(connectionTimeout);
        }
        if (lockConfiguration == null) {
            lockConfiguration = new KubernetesLockConfiguration();
            if (clusterLabels != null) {
                lockConfiguration.setClusterLabels(clusterLabels);
            } else {
                lockConfiguration.setClusterLabels(Collections.EMPTY_MAP);
            }
            lockConfiguration.setGroupName(groupName);
            lockConfiguration.setJitterFactor(jitterFactor);
            lockConfiguration.setKubernetesResourceName(kubernetesResourceName);
            lockConfiguration.setKubernetesResourcesNamespace(kubernetesResourcesNamespace);
            lockConfiguration.setLeaseDurationMillis(leaseDurationMillis);
            lockConfiguration.setLeaseResourceType(leaseResourceType);
            lockConfiguration.setPodName(podName);
            lockConfiguration.setRenewDeadlineMillis(renewDeadlineMillis);
            lockConfiguration.setRetryPeriodMillis(retryPeriodMillis);
        }
    }

    public String getMasterUrl() {
        return masterUrl;
    }

    public void setMasterUrl(String masterUrl) {
        this.masterUrl = masterUrl;
    }

    public String getNamespace() {
        return namespace;
    }

    public void setNamespace(String namespace) {
        this.namespace = namespace;
    }

    /**
     * @deprecated use setNamespace
     */
    @Deprecated
    public String getKubernetesNamespace() {
        return getNamespace();
    }

    /**
     * @deprecated use setNamespace
     */
    @Deprecated
    public void setKubernetesNamespace(String namespace) {
        setNamespace(namespace);
    }

    public Integer getConnectionTimeout() {
        return connectionTimeout;
    }

    public void setConnectionTimeout(Integer connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
    }

    public LeaseResourceType getLeaseResourceType() {
        return leaseResourceType;
    }

    public void setLeaseResourceType(LeaseResourceType leaseResourceType) {
        this.leaseResourceType = leaseResourceType;
    }

    public String getKubernetesResourcesNamespace() {
        return kubernetesResourcesNamespace;
    }

    public void setKubernetesResourcesNamespace(String kubernetesResourcesNamespace) {
        this.kubernetesResourcesNamespace = kubernetesResourcesNamespace;
    }

    public String getKubernetesResourceName() {
        return kubernetesResourceName;
    }

    public void setKubernetesResourceName(String kubernetesResourceName) {
        this.kubernetesResourceName = kubernetesResourceName;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getPodName() {
        return podName;
    }

    public void setPodName(String podName) {
        this.podName = podName;
    }

    public Map<String, String> getClusterLabels() {
        return clusterLabels;
    }

    public void setClusterLabels(Map<String, String> clusterLabels) {
        this.clusterLabels = clusterLabels;
    }

    public double getJitterFactor() {
        return jitterFactor;
    }

    public void setJitterFactor(double jitterFactor) {
        this.jitterFactor = jitterFactor;
    }

    public long getLeaseDurationMillis() {
        return leaseDurationMillis;
    }

    public void setLeaseDurationMillis(long leaseDurationMillis) {
        this.leaseDurationMillis = leaseDurationMillis;
    }

    public long getRenewDeadlineMillis() {
        return renewDeadlineMillis;
    }

    public void setRenewDeadlineMillis(long renewDeadlineMillis) {
        this.renewDeadlineMillis = renewDeadlineMillis;
    }

    public long getRetryPeriodMillis() {
        return retryPeriodMillis;
    }

    public void setRetryPeriodMillis(long retryPeriodMillis) {
        this.retryPeriodMillis = retryPeriodMillis;
    }

    /**
     * Returns the internal {@link KubernetesConfiguration} after {@link #doInit()} has run. Package-visible for
     * testing.
     */
    KubernetesConfiguration getConfiguration() {
        return configuration;
    }

}
