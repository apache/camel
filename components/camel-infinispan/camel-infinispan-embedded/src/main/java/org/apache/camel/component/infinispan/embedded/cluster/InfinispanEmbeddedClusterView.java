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
package org.apache.camel.component.infinispan.embedded.cluster;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.Collectors;

import org.apache.camel.cluster.CamelClusterMember;
import org.apache.camel.component.infinispan.InfinispanUtil;
import org.apache.camel.component.infinispan.cluster.InfinispanClusterService;
import org.apache.camel.component.infinispan.cluster.InfinispanClusterView;
import org.apache.camel.component.infinispan.embedded.InfinispanEmbeddedManager;
import org.apache.camel.support.service.ServiceHelper;
import org.apache.camel.support.service.ServiceSupport;
import org.infinispan.Cache;
import org.infinispan.notifications.Listener;
import org.infinispan.notifications.cachelistener.annotation.CacheEntryExpired;
import org.infinispan.notifications.cachelistener.annotation.CacheEntryRemoved;
import org.infinispan.notifications.cachelistener.event.CacheEntryEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.apache.camel.util.function.Predicates.negate;

public class InfinispanEmbeddedClusterView extends InfinispanClusterView {
    private static final Logger LOGGER = LoggerFactory.getLogger(InfinispanEmbeddedClusterView.class);

    private final InfinispanEmbeddedClusterConfiguration configuration;
    private final InfinispanEmbeddedManager manager;
    private final LocalMember localMember;
    private final LeadershipService leadership;

    private Cache<String, String> cache;

    protected InfinispanEmbeddedClusterView(
                                            InfinispanEmbeddedClusterService cluster,
                                            InfinispanEmbeddedClusterConfiguration configuration,
                                            String namespace) {
        super(cluster, namespace);

        this.configuration = configuration;
        this.manager = new InfinispanEmbeddedManager(this.configuration.getConfiguration());
        this.leadership = new LeadershipService();
        this.localMember = new LocalMember(cluster.getId());
    }

    @SuppressWarnings("unchecked")
    @Override
    public void doStart() throws Exception {
        super.doStart();

        manager.setCamelContext(getCamelContext());
        ServiceHelper.startService(manager);

        this.cache = manager.getCache(getNamespace(), Cache.class);

        ServiceHelper.startService(leadership);
    }

    @Override
    public void doStop() throws Exception {
        super.doStop();

        ServiceHelper.stopService(leadership);
        ServiceHelper.stopService(manager);

        this.cache = null;
    }

    @Override
    public CamelClusterMember getLocalMember() {
        return this.localMember;
    }

    @Override
    public List<CamelClusterMember> getMembers() {
        return this.cache != null
                ? cache.keySet().stream()
                        .filter(negate(InfinispanClusterService.LEADER_KEY::equals))
                        .map(ClusterMember::new)
                        .collect(Collectors.toList())
                : Collections.emptyList();
    }

    @Override
    public Optional<CamelClusterMember> getLeader() {
        if (this.cache == null) {
            return Optional.empty();
        }

        String id = cache.get(InfinispanClusterService.LEADER_KEY);
        if (id == null) {
            return Optional.empty();
        }

        return Optional.of(new ClusterMember(id));
    }

    @Override
    protected boolean isLeader(String id) {
        if (this.cache == null) {
            return false;
        }
        if (id == null) {
            return false;
        }

        final String key = InfinispanClusterService.LEADER_KEY;
        final String val = this.cache.get(key);

        return Objects.equals(id, val);
    }

    // *****************************************
    //
    // Service
    //
    // *****************************************

    @Listener(clustered = true, sync = false)
    private final class LeadershipService extends ServiceSupport {
        private final AtomicBoolean running;
        // held while running is set to false on stop and while a run takes the leadership, so that a run still in
        // progress when the service is stopped cannot make the local member the leader again
        private final Lock leadershipLock = new ReentrantLock();
        private ScheduledExecutorService executorService;

        LeadershipService() {
            this.running = new AtomicBoolean(false);
        }

        @Override
        protected void doStart() throws Exception {
            super.doStart();

            if (configuration.getLifespan() <= 0) {
                throw new IllegalArgumentException("lifespan must be greater than 0");
            }

            this.running.set(true);
            this.executorService = InfinispanUtil.newSingleThreadScheduledExecutor(
                    getCamelContext(),
                    this,
                    getLocalMember().getId());

            // register the local member to the inventory
            cache.put(
                    getLocalMember().getId(),
                    "false",
                    configuration.getLifespan(),
                    configuration.getLifespanTimeUnit());

            cache.addListener(this);

            long periodMillis = Math.max(1,
                    configuration.getLifespanTimeUnit().toMillis(configuration.getLifespan()) / 2);
            executorService.scheduleAtFixedRate(
                    this::run,
                    0,
                    periodMillis,
                    TimeUnit.MILLISECONDS);
        }

        @Override
        protected void doStop() throws Exception {
            super.doStop();

            leadershipLock.lock();
            try {
                this.running.set(false);
            } finally {
                leadershipLock.unlock();
            }

            try {
                // tell the listeners (such as clustered routes) that the local member is no longer the leader right
                // away, as it no longer refreshes the leader key, and before the leader key is removed and another
                // member can take over the leadership
                setLeader(false);
            } finally {
                if (cache != null) {
                    cache.removeListener(this);
                }

                // a run in progress does not wait for the lock of this service (held while stopping), so this waits
                // until that run ends (and interrupts it after the shutdown await termination)
                getCamelContext().getExecutorServiceManager().shutdownGraceful(executorService);

                if (cache != null) {
                    cache.remove(InfinispanClusterService.LEADER_KEY, getClusterService().getId());

                    LOGGER.info("Removing local member, key={}", getLocalMember().getId());
                    cache.remove(getLocalMember().getId());
                }
            }
        }

        private boolean isLeader() {
            return getLocalMember().isLeader();
        }

        /**
         * Makes the local member the leader, unless this service has been stopped meanwhile (stopping gives up the
         * leadership and then releases the leader key).
         */
        private void takeLeadership() {
            leadershipLock.lock();
            try {
                if (running.get()) {
                    setLeader(true);
                }
            } finally {
                leadershipLock.unlock();
            }
        }

        private void setLeader(boolean leader) {
            ((LocalMember) getLocalMember()).setLeader(leader);
        }

        private void run() {
            // without the lock of this service: stopping holds it while it waits for the run in progress to end
            if (!running.get()) {
                return;
            }

            refreshLeadership();
            if (running.get()) {
                refreshMembership();
            }
        }

        private void refreshLeadership() {
            try {
                final String leaderKey = InfinispanClusterService.LEADER_KEY;
                final String localId = getLocalMember().getId();

                if (isLeader()) {
                    LOGGER.debug("Lock refresh key={}, id{}", leaderKey, localId);

                    // I'm still the leader, so refresh the key so it does not expire.
                    if (!cache.replace(InfinispanClusterService.LEADER_KEY, getClusterService().getId(),
                            getClusterService().getId(), configuration.getLifespan(), configuration.getLifespanTimeUnit())) {

                        LOGGER.debug("Failed to refresh the lock key={}, id={}", leaderKey, localId);

                        // Looks like I've lost the leadership.
                        setLeader(false);
                    }
                }
                if (!isLeader() && running.get()) {
                    LOGGER.debug("Try to acquire lock key={}, id={}", leaderKey, localId);

                    Object result = cache.putIfAbsent(InfinispanClusterService.LEADER_KEY, getClusterService().getId(),
                            configuration.getLifespan(), configuration.getLifespanTimeUnit());
                    if (result == null) {
                        LOGGER.debug("Lock acquired key={}, id={}", leaderKey, localId);
                        // Acquired the key so I'm the leader.
                        takeLeadership();
                    } else if (Objects.equals(getClusterService().getId(), result) && !isLeader()) {
                        LOGGER.debug("Lock resumed key={}, id={}", leaderKey, localId);
                        // Hey, I may have recovered from failure (or reboot was really
                        // fast) and my key was still there so yeah, I'm the leader again!
                        takeLeadership();
                    } else {
                        LOGGER.debug("Failed to acquire the lock key={}, id={}", leaderKey, localId);
                        setLeader(false);
                    }
                }
            } catch (Exception e) {
                // an exception must not end the periodic refresh of the leadership (as it would with an exception
                // thrown out of this task), and as the leadership could not be refreshed, give it up until the next run
                if (running.get()) {
                    LOGGER.warn("Error while refreshing the leadership of id={} (will try again): {}",
                            getLocalMember().getId(), e.getMessage());
                    LOGGER.debug("Error while refreshing the leadership", e);
                } else {
                    // such as a call interrupted by stopping
                    LOGGER.debug("Error while refreshing the leadership of id={} while stopping",
                            getLocalMember().getId(), e);
                }
                try {
                    setLeader(false);
                } catch (Exception ex) {
                    LOGGER.debug("Error while giving up the leadership", ex);
                }
            }
        }

        private void refreshMembership() {
            try {
                cache.put(getLocalMember().getId(), isLeader() ? "true" : "false", configuration.getLifespan(),
                        configuration.getLifespanTimeUnit());
            } catch (Exception e) {
                // the membership entry does not hold the leadership, so keep it and try again on the next run
                LOGGER.warn("Error while refreshing the membership of id={} (will try again): {}",
                        getLocalMember().getId(), e.getMessage());
                LOGGER.debug("Error while refreshing the membership", e);
            }
        }

        @CacheEntryRemoved
        public void onCacheEntryRemoved(CacheEntryEvent<Object, Object> event) {
            if (!running.get()) {
                return;
            }

            LOGGER.debug("onCacheEntryRemoved id={}, lock-key={}, event-key={}",
                    getLocalMember().getId(),
                    InfinispanClusterService.LEADER_KEY,
                    event.getKey());

            if (Objects.equals(InfinispanClusterService.LEADER_KEY, event.getKey())) {
                executorService.execute(this::run);
            }
        }

        @CacheEntryExpired
        public void onCacheEntryExpired(CacheEntryEvent<Object, Object> event) {
            if (!running.get()) {
                return;
            }

            LOGGER.debug("onCacheEntryExpired id={}, lock-key={}, event-key={}",
                    getLocalMember().getId(),
                    InfinispanClusterService.LEADER_KEY,
                    event.getKey());

            if (Objects.equals(InfinispanClusterService.LEADER_KEY, event.getKey())) {
                executorService.execute(this::run);
            }
        }
    }
}
